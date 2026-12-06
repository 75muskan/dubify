package com.example.data.remote

import android.graphics.Bitmap
import android.util.Log
import com.example.core.TargetLanguage
import com.example.data.model.SubtitleCue
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "GeminiTranslationSvc"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class GeminiTranslationResult(
    val title: String,
    val detectedSourceLanguage: String,
    val summary: String,
    val cues: List<SubtitleCue>
)

class GeminiTranslationService {
    private val translationSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Clean, concise title for the translated video or web content"),
            "detectedSourceLanguage" to Schema.string(description = "Detected original language name, e.g. English, Hindi, Japanese"),
            "summary" to Schema.string(description = "One concise sentence summarizing the translated content in the target language"),
            "cues" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "startMs" to Schema.integer(description = "Cue start timestamp in milliseconds"),
                        "endMs" to Schema.integer(description = "Cue end timestamp in milliseconds"),
                        "originalText" to Schema.string(description = "Original spoken line or source segment"),
                        "translatedText" to Schema.string(description = "Natural, context-preserving translation in the requested target language")
                    )
                ),
                description = "Sequential, non-overlapping time-coded subtitle and dubbing cues covering the timeline"
            )
        )
    )

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = translationSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over to flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing over to flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun translateVideo(
        displayName: String,
        durationMs: Long,
        targetLanguage: TargetLanguage,
        keyframes: List<Bitmap>,
        inlineVideoBytes: ByteArray?,
        mimeType: String,
        sampleScriptHint: String? = null
    ): GeminiTranslationResult {
        val safeDuration = durationMs.coerceAtLeast(12_000L)
        val promptContent: Content = content {
            if (inlineVideoBytes != null && inlineVideoBytes.isNotEmpty()) {
                inlineData(bytes = inlineVideoBytes, mimeType = mimeType)
            } else {
                keyframes.take(4).forEach { frame ->
                    image(frame)
                }
            }
            text(
                buildString {
                    appendLine("You are Dubify AI, an expert video dubbing and subtitle translator.")
                    appendLine("Video filename/title: $displayName")
                    appendLine("Total duration: $safeDuration ms.")
                    appendLine("Target output language: ${targetLanguage.geminiInstructionName}.")
                    if (!sampleScriptHint.isNullOrBlank()) {
                        appendLine("Spoken audio transcript of this video:")
                        appendLine(sampleScriptHint)
                    } else {
                        appendLine(
                            "Listen to the spoken audio and inspect the visual context in this video. " +
                                "Transcribe the spoken dialogue (or describe/narrate key visual scenes if silent) and translate every line accurately into ${targetLanguage.geminiInstructionName}, preserving natural spoken cadence, emotion, and tone for voice dubbing."
                        )
                    }
                    appendLine(
                        "Produce 4 to 8 sequential, non-overlapping cues whose startMs and endMs span from 0 ms up to $safeDuration ms. " +
                            "Keep each cue concise (1-2 natural spoken sentences) so live Text-to-Speech dubbing stays synchronized."
                    )
                }
            )
        }

        return executeStructuredTranslation(promptContent, fallbackTitle = displayName, durationMs = safeDuration)
    }

    suspend fun translateWebContent(
        sourceUrl: String,
        extractedTitle: String,
        extractedText: String,
        estimatedDurationMs: Long,
        targetLanguage: TargetLanguage
    ): GeminiTranslationResult {
        val safeDuration = estimatedDurationMs.coerceIn(16_000L, 60_000L)
        val promptContent: Content = content {
            text(
                buildString {
                    appendLine("You are Dubify AI, an expert web content and video script translator.")
                    appendLine("Source URL: $sourceUrl")
                    appendLine("Extracted Title: $extractedTitle")
                    appendLine("Target output language: ${targetLanguage.geminiInstructionName}.")
                    appendLine("Extracted webpage / video content:")
                    appendLine(extractedText.take(4000))
                    appendLine()
                    appendLine(
                        "Convert the core message and spoken narrative of this web content into 5 to 8 sequential, time-coded dubbing & subtitle cues spanning 0 ms to $safeDuration ms. " +
                            "Translate every cue accurately into ${targetLanguage.geminiInstructionName} while preserving context, nuance, and conversational tone."
                    )
                }
            )
        }

        return executeStructuredTranslation(promptContent, fallbackTitle = extractedTitle, durationMs = safeDuration)
    }

    private suspend fun executeStructuredTranslation(
        promptContent: Content,
        fallbackTitle: String,
        durationMs: Long
    ): GeminiTranslationResult {
        val jsonString = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Gemini returned an empty translation response.")
        }

        val json = JSONObject(jsonString)
        val title = json.optString("title", fallbackTitle).ifBlank { fallbackTitle }
        val detectedSource = json.optString("detectedSourceLanguage", "English").ifBlank { "English" }
        val summary = json.optString("summary", "")
        val cuesArray = json.optJSONArray("cues")
            ?: throw IllegalStateException("Translation output missing subtitle cues.")

        val parsedCues = mutableListOf<SubtitleCue>()
        val count = cuesArray.length()
        for (i in 0 until count) {
            val obj = cuesArray.getJSONObject(i)
            val defaultStart = (i * (durationMs / count.coerceAtLeast(1)))
            val defaultEnd = ((i + 1) * (durationMs / count.coerceAtLeast(1)))
            val startMs = obj.optLong("startMs", defaultStart).coerceAtLeast(0L)
            val endMs = obj.optLong("endMs", defaultEnd).coerceAtLeast(startMs + 1_500L)
            val originalText = obj.optString("originalText", "")
            val translatedText = obj.optString("translatedText", "").ifBlank { originalText }
            if (translatedText.isNotBlank()) {
                parsedCues.add(
                    SubtitleCue(
                        index = i + 1,
                        startMs = startMs,
                        endMs = endMs,
                        originalText = originalText,
                        translatedText = translatedText
                    )
                )
            }
        }

        if (parsedCues.isEmpty()) {
            throw IllegalStateException("No translated cues could be generated.")
        }

        return GeminiTranslationResult(
            title = title,
            detectedSourceLanguage = detectedSource,
            summary = summary,
            cues = parsedCues
        )
    }
}
