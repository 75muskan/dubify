package com.example.data.repository

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.R
import com.example.core.AppUiLanguage
import com.example.core.OutputMode
import com.example.core.TargetLanguage
import com.example.data.local.DubbedItemDao
import com.example.data.local.DubbedItemEntity
import com.example.data.local.LanguagePreferences
import com.example.data.model.DubbedMediaItem
import com.example.data.model.SourceType
import com.example.data.model.TimestampBookmark
import com.example.data.model.bookmarksToJson
import com.example.data.remote.ExtractedVideoData
import com.example.data.remote.ExtractedWebContent
import com.example.data.remote.GeminiTranslationService
import com.example.data.remote.VideoMetadataExtractor
import com.example.data.remote.WebContentExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private const val TAG = "DubifyRepository"

data class ExportResult(
    val srtFile: File,
    val savedToPublicDownloads: Boolean,
    val displayLocation: String
)

class DubifyRepository(
    private val context: Context,
    private val dao: DubbedItemDao,
    private val preferences: LanguagePreferences,
    private val webExtractor: WebContentExtractor = WebContentExtractor(),
    private val videoExtractor: VideoMetadataExtractor = VideoMetadataExtractor(context),
    private val geminiService: GeminiTranslationService = GeminiTranslationService()
) {
    val uiLanguageFlow: Flow<AppUiLanguage> = preferences.uiLanguageFlow
    val targetLanguageFlow: Flow<TargetLanguage> = preferences.targetLanguageFlow
    val outputModeFlow: Flow<OutputMode> = preferences.outputModeFlow

    val libraryItemsFlow: Flow<List<DubbedMediaItem>> = dao.getAllItems().map { list ->
        list.map { it.toDomain() }
    }

    fun observeItem(id: String): Flow<DubbedMediaItem?> = dao.observeItemById(id).map { it?.toDomain() }

    suspend fun getItem(id: String): DubbedMediaItem? = dao.getItemById(id)?.toDomain()

    suspend fun setUiLanguage(language: AppUiLanguage) = preferences.setUiLanguage(language)

    suspend fun setTargetLanguage(language: TargetLanguage) = preferences.setTargetLanguage(language)

    suspend fun setOutputMode(mode: OutputMode) = preferences.setOutputMode(mode)

    suspend fun inspectLocalVideo(uri: Uri): ExtractedVideoData = videoExtractor.inspectVideo(uri)

    suspend fun extractWebContent(url: String): ExtractedWebContent = webExtractor.extract(url)

    suspend fun translateUploadedVideo(
        uri: Uri,
        extracted: ExtractedVideoData,
        targetLanguage: TargetLanguage,
        outputMode: OutputMode
    ): DubbedMediaItem {
        val result = geminiService.translateVideo(
            displayName = extracted.displayName,
            durationMs = extracted.durationMs,
            targetLanguage = targetLanguage,
            keyframes = extracted.keyframes,
            inlineVideoBytes = extracted.inlineVideoBytes,
            mimeType = extracted.mimeType
        )
        val item = DubbedMediaItem(
            id = UUID.randomUUID().toString(),
            title = result.title,
            sourceType = SourceType.UPLOAD,
            sourceUriOrUrl = uri.toString(),
            playableMediaUri = uri.toString(),
            posterUrl = extracted.thumbnailPath,
            detectedSourceLanguage = result.detectedSourceLanguage,
            targetLanguage = targetLanguage,
            outputMode = outputMode,
            summary = result.summary,
            durationMs = extracted.durationMs.coerceAtLeast(result.cues.last().endMs),
            lastPositionMs = 0L,
            cues = result.cues,
            bookmarks = emptyList(),
            createdAtMs = System.currentTimeMillis()
        )
        dao.insertItem(DubbedItemEntity.fromDomain(item))
        return item
    }

    suspend fun translateSampleVideo(
        targetLanguage: TargetLanguage,
        outputMode: OutputMode
    ): DubbedMediaItem {
        val sampleUri = "android.resource://${context.packageName}/${R.raw.sample_dubify_clip}"
        val sampleScript = """
            [00:00 - 00:04] Welcome to Dubify AI Studio, where every story speaks your language.
            [00:04 - 00:08] Drop in any video clip or paste a web link from anywhere around the world.
            [00:08 - 00:12] Gemini translates dialogue with natural emotion, tone, and pinpoint timing.
            [00:12 - 00:16] Listen with live dubbed voiceover, read synced subtitles, and save offline for later.
        """.trimIndent()

        val result = geminiService.translateVideo(
            displayName = "Dubify AI Studio Demo.mp4",
            durationMs = 16_000L,
            targetLanguage = targetLanguage,
            keyframes = emptyList(),
            inlineVideoBytes = null,
            mimeType = "video/mp4",
            sampleScriptHint = sampleScript
        )
        val item = DubbedMediaItem(
            id = UUID.randomUUID().toString(),
            title = result.title,
            sourceType = SourceType.SAMPLE,
            sourceUriOrUrl = sampleUri,
            playableMediaUri = sampleUri,
            posterUrl = null,
            detectedSourceLanguage = result.detectedSourceLanguage,
            targetLanguage = targetLanguage,
            outputMode = outputMode,
            summary = result.summary,
            durationMs = 16_000L.coerceAtLeast(result.cues.last().endMs),
            lastPositionMs = 0L,
            cues = result.cues,
            bookmarks = emptyList(),
            createdAtMs = System.currentTimeMillis()
        )
        dao.insertItem(DubbedItemEntity.fromDomain(item))
        return item
    }

    suspend fun translateWebContent(
        extracted: ExtractedWebContent,
        targetLanguage: TargetLanguage,
        outputMode: OutputMode
    ): DubbedMediaItem {
        val result = geminiService.translateWebContent(
            sourceUrl = extracted.normalizedUrl,
            extractedTitle = extracted.title,
            extractedText = extracted.extractedText,
            estimatedDurationMs = extracted.estimatedDurationMs,
            targetLanguage = targetLanguage
        )
        val duration = result.cues.lastOrNull()?.endMs?.coerceAtLeast(extracted.estimatedDurationMs)
            ?: extracted.estimatedDurationMs

        val item = DubbedMediaItem(
            id = UUID.randomUUID().toString(),
            title = result.title,
            sourceType = SourceType.WEB_URL,
            sourceUriOrUrl = extracted.normalizedUrl,
            playableMediaUri = extracted.directVideoUrl,
            posterUrl = extracted.posterImageUrl,
            detectedSourceLanguage = result.detectedSourceLanguage,
            targetLanguage = targetLanguage,
            outputMode = outputMode,
            summary = result.summary,
            durationMs = duration,
            lastPositionMs = 0L,
            cues = result.cues,
            bookmarks = emptyList(),
            createdAtMs = System.currentTimeMillis()
        )
        dao.insertItem(DubbedItemEntity.fromDomain(item))
        return item
    }

    suspend fun updatePlaybackPosition(id: String, positionMs: Long) {
        dao.updateLastPosition(id, positionMs)
    }

    suspend fun addBookmark(id: String, positionMs: Long, label: String) {
        val current = dao.getItemById(id)?.toDomain() ?: return
        val newBookmark = TimestampBookmark(
            id = UUID.randomUUID().toString(),
            positionMs = positionMs,
            label = label.ifBlank { "Bookmark" }
        )
        val updated = (current.bookmarks + newBookmark).sortedBy { it.positionMs }
        dao.updateBookmarks(id, bookmarksToJson(updated))
    }

    suspend fun removeBookmark(itemId: String, bookmarkId: String) {
        val current = dao.getItemById(itemId)?.toDomain() ?: return
        val updated = current.bookmarks.filterNot { it.id == bookmarkId }
        dao.updateBookmarks(itemId, bookmarksToJson(updated))
    }

    suspend fun deleteItem(id: String) {
        dao.deleteById(id)
    }

    suspend fun exportTranslationPackage(item: DubbedMediaItem): ExportResult = withContext(Dispatchers.IO) {
        val safeBase = item.title
            .replace(Regex("[^a-zA-Z0-9_-]+"), "_")
            .trim('_')
            .take(36)
            .ifBlank { "dubify_translation" }
        val langSlug = item.targetLanguage.code
        val srtFileName = "${safeBase}_${langSlug}.srt"
        val packageFileName = "${safeBase}_${langSlug}_package.txt"

        val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
        val internalSrtFile = File(exportDir, srtFileName).apply {
            writeText(item.toSrtContent(), Charsets.UTF_8)
        }
        val internalPkgFile = File(exportDir, packageFileName).apply {
            writeText(item.toExportPackageText(), Charsets.UTF_8)
        }

        var savedPublic = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                writeToPublicDownloads(srtFileName, "application/x-subrip", item.toSrtContent().toByteArray())
                writeToPublicDownloads(packageFileName, "text/plain", item.toExportPackageText().toByteArray())

                // If playable video is our sample raw resource or local content URI, also export .mp4 copy
                if (item.sourceType == SourceType.SAMPLE) {
                    context.resources.openRawResource(R.raw.sample_dubify_clip).use { input ->
                        writeStreamToPublicDownloads("${safeBase}_${langSlug}.mp4", "video/mp4", input.readBytes())
                    }
                } else if (item.sourceType == SourceType.UPLOAD && !item.playableMediaUri.isNullOrBlank()) {
                    try {
                        context.contentResolver.openInputStream(Uri.parse(item.playableMediaUri))?.use { input ->
                            writeStreamToPublicDownloads("${safeBase}_${langSlug}.mp4", "video/mp4", input.readBytes())
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Optional video copy to Downloads skipped", e)
                    }
                }
                savedPublic = true
            } catch (e: Exception) {
                Log.w(TAG, "MediaStore Downloads export failed, kept internal file", e)
            }
        }

        ExportResult(
            srtFile = internalSrtFile.also { internalPkgFile.exists() },
            savedToPublicDownloads = savedPublic,
            displayLocation = if (savedPublic) "Downloads/DubifyAI/$srtFileName" else internalSrtFile.name
        )
    }

    private fun writeToPublicDownloads(fileName: String, mimeType: String, bytes: ByteArray) {
        writeStreamToPublicDownloads(fileName, mimeType, bytes)
    }

    private fun writeStreamToPublicDownloads(fileName: String, mimeType: String, bytes: ByteArray) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/DubifyAI")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        resolver.openOutputStream(uri)?.use { out ->
            out.write(bytes)
        }
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }
}
