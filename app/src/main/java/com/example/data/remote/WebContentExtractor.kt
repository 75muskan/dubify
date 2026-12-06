package com.example.data.remote

import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val TAG = "WebContentExtractor"

data class ExtractedWebContent(
    val normalizedUrl: String,
    val title: String,
    val extractedText: String,
    val directVideoUrl: String?,
    val posterImageUrl: String?,
    val estimatedDurationMs: Long
)

class WebContentExtractor {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun extract(rawUrl: String): ExtractedWebContent = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        val normalized = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }

        val lower = normalized.lowercase()
        val looksLikeDirectVideo = lower.contains(".mp4") ||
            lower.contains(".webm") ||
            lower.contains(".mov") ||
            lower.contains(".m3u8")

        if (looksLikeDirectVideo) {
            val fileTitle = Uri.parse(normalized).lastPathSegment
                ?.substringBefore("?")
                ?.ifBlank { null }
                ?: "Web Video Stream"
            return@withContext ExtractedWebContent(
                normalizedUrl = normalized,
                title = fileTitle,
                extractedText = "Direct video URL imported from $normalized. Title: $fileTitle.",
                directVideoUrl = normalized,
                posterImageUrl = null,
                estimatedDurationMs = 24_000L
            )
        }

        // Check YouTube URLs via oEmbed for clean title & thumbnail metadata
        val isYouTube = lower.contains("youtube.com/") || lower.contains("youtu.be/")
        if (isYouTube) {
            val ytMeta = fetchYouTubeOEmbed(normalized)
            if (ytMeta != null) {
                return@withContext ytMeta
            }
        }

        val request = Request.Builder()
            .url(normalized)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
            )
            .build()

        client.newCall(request).execute().use { response ->
            val contentType = response.header("Content-Type").orEmpty().lowercase()
            if (contentType.startsWith("video/")) {
                val fileTitle = Uri.parse(normalized).lastPathSegment ?: "Imported Web Video"
                return@withContext ExtractedWebContent(
                    normalizedUrl = normalized,
                    title = fileTitle,
                    extractedText = "Video stream from $normalized ($contentType).",
                    directVideoUrl = normalized,
                    posterImageUrl = null,
                    estimatedDurationMs = 24_000L
                )
            }

            if (!response.isSuccessful) {
                throw IllegalStateException("Could not load URL (HTTP ${response.code}). Verify the link is public.")
            }

            val html = response.body?.string().orEmpty()
            if (html.isBlank()) {
                throw IllegalStateException("The webpage returned empty content.")
            }

            val ogTitle = extractMeta(html, "og:title")
                ?: extractMeta(html, "twitter:title")
                ?: extractTagText(html, "title")
                ?: Uri.parse(normalized).host
                ?: "Web Content"

            val ogDesc = extractMeta(html, "og:description")
                ?: extractMeta(html, "description")
                ?: ""

            val ogImage = extractMeta(html, "og:image")
                ?: extractMeta(html, "twitter:image")

            val ogVideo = extractMeta(html, "og:video:secure_url")
                ?: extractMeta(html, "og:video:url")
                ?: extractMeta(html, "og:video")
                ?: extractHtml5VideoSrc(html, normalized)

            val cleanBody = extractReadableText(html)
            val combinedText = buildString {
                append("Title: ").append(ogTitle.trim()).append('\n')
                if (ogDesc.isNotBlank()) {
                    append("Summary: ").append(ogDesc.trim()).append('\n')
                }
                if (cleanBody.isNotBlank()) {
                    append("Content:\n").append(cleanBody.take(4500))
                }
            }.trim()

            if (combinedText.length < 20) {
                throw IllegalStateException("No readable transcript or article text found at this URL.")
            }

            val wordCount = combinedText.split(Regex("\\s+")).size
            val estimatedMs = (wordCount * 420L).coerceIn(16_000L, 90_000L)

            ExtractedWebContent(
                normalizedUrl = normalized,
                title = decodeHtmlEntities(ogTitle).trim(),
                extractedText = decodeHtmlEntities(combinedText),
                directVideoUrl = ogVideo?.takeIf {
                    val v = it.lowercase()
                    v.endsWith(".mp4") || v.endsWith(".webm") || v.endsWith(".mov") || v.contains(".mp4?")
                },
                posterImageUrl = resolveUrl(normalized, ogImage),
                estimatedDurationMs = estimatedMs
            )
        }
    }

    private fun fetchYouTubeOEmbed(videoUrl: String): ExtractedWebContent? {
        return try {
            val encoded = URLEncoder.encode(videoUrl, "UTF-8")
            val oembedUrl = "https://www.youtube.com/oembed?url=$encoded&format=json"
            val req = Request.Builder().url(oembedUrl).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val json = JSONObject(body)
                val title = json.optString("title", "YouTube Video")
                val author = json.optString("author_name", "")
                val thumb = json.optString("thumbnail_url", "").ifBlank { null }
                val desc = buildString {
                    append("Video Title: ").append(title).append('\n')
                    if (author.isNotBlank()) append("Creator: ").append(author).append('\n')
                    append("Source URL: ").append(videoUrl).append('\n')
                    append("Generate a realistic, helpful 4-to-6 cue spoken explainer transcript and translation matching the video title and creator context.")
                }
                ExtractedWebContent(
                    normalizedUrl = videoUrl,
                    title = title,
                    extractedText = desc,
                    directVideoUrl = null,
                    posterImageUrl = thumb,
                    estimatedDurationMs = 28_000L
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "YouTube oEmbed lookup failed", e)
            null
        }
    }

    private fun extractMeta(html: String, key: String): String? {
        val pattern = Regex(
            """<meta[^>]+(?:property|name)=["']${Regex.escape(key)}["'][^>]+content=["']([^"']+)["']""",
            setOf(RegexOption.IGNORE_CASE)
        )
        val reversedPattern = Regex(
            """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["']${Regex.escape(key)}["']""",
            setOf(RegexOption.IGNORE_CASE)
        )
        return pattern.find(html)?.groupValues?.getOrNull(1)
            ?: reversedPattern.find(html)?.groupValues?.getOrNull(1)
    }

    private fun extractTagText(html: String, tag: String): String? {
        val pattern = Regex("""<$tag[^>]*>(.*?)</$tag>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        return pattern.find(html)?.groupValues?.getOrNull(1)?.replace(Regex("<[^>]+>"), "")?.trim()
    }

    private fun extractHtml5VideoSrc(html: String, baseUrl: String): String? {
        val pattern = Regex("""<(?:video|source)[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val raw = pattern.find(html)?.groupValues?.getOrNull(1) ?: return null
        return resolveUrl(baseUrl, raw)
    }

    private fun resolveUrl(baseUrl: String, relative: String?): String? {
        if (relative.isNullOrBlank()) return null
        if (relative.startsWith("http://") || relative.startsWith("https://")) return relative
        return try {
            val base = Uri.parse(baseUrl)
            if (relative.startsWith("//")) "${base.scheme ?: "https"}:$relative"
            else if (relative.startsWith("/")) "${base.scheme}://${base.host}$relative"
            else null
        } catch (_: Exception) {
            null
        }
    }

    private fun extractReadableText(html: String): String {
        val stripped = html
            .replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<noscript[\s\S]*?</noscript>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<svg[\s\S]*?</svg>""", RegexOption.IGNORE_CASE), " ")
        val blocks = Regex("""<(?:p|h1|h2|h3|li|blockquote)[^>]*>(.*?)</(?:p|h1|h2|h3|li|blockquote)>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .findAll(stripped)
            .map { it.groupValues[1].replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim() }
            .filter { it.length > 25 }
            .take(25)
            .toList()
        return if (blocks.isNotEmpty()) {
            blocks.joinToString("\n")
        } else {
            stripped.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
        }
    }

    private fun decodeHtmlEntities(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
    }
}
