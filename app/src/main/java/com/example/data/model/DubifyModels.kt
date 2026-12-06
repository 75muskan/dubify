package com.example.data.model

import com.example.core.OutputMode
import com.example.core.TargetLanguage
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class SourceType(val code: String) {
    UPLOAD("upload"),
    SAMPLE("sample"),
    WEB_URL("web_url");

    companion object {
        fun fromCode(code: String?): SourceType =
            entries.firstOrNull { it.code == code } ?: SAMPLE
    }
}

data class SubtitleCue(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val originalText: String,
    val translatedText: String
)

data class TimestampBookmark(
    val id: String,
    val positionMs: Long,
    val label: String
)

data class DubbedMediaItem(
    val id: String,
    val title: String,
    val sourceType: SourceType,
    val sourceUriOrUrl: String,
    val playableMediaUri: String?,
    val posterUrl: String?,
    val detectedSourceLanguage: String,
    val targetLanguage: TargetLanguage,
    val outputMode: OutputMode,
    val summary: String,
    val durationMs: Long,
    val lastPositionMs: Long,
    val cues: List<SubtitleCue>,
    val bookmarks: List<TimestampBookmark>,
    val createdAtMs: Long
) {
    fun toSrtContent(): String {
        val sb = StringBuilder()
        cues.forEachIndexed { idx, cue ->
            sb.append(idx + 1).append('\n')
            sb.append(formatSrtTimestamp(cue.startMs))
                .append(" --> ")
                .append(formatSrtTimestamp(cue.endMs))
                .append('\n')
            sb.append(cue.translatedText.trim()).append("\n\n")
        }
        return sb.toString()
    }

    fun toExportPackageText(): String {
        val sb = StringBuilder()
        sb.append("DUBIFY AI TRANSLATION PACKAGE\n")
        sb.append("Title: ").append(title).append('\n')
        sb.append("Source Language: ").append(detectedSourceLanguage).append('\n')
        sb.append("Target Language: ").append(targetLanguage.displayName).append(" (").append(targetLanguage.nativeLabel).append(")\n")
        sb.append("Output Mode: ").append(outputMode.name).append('\n')
        sb.append("Summary: ").append(summary).append("\n\n")
        sb.append("--- SRT SUBTITLES ---\n\n")
        sb.append(toSrtContent())
        return sb.toString()
    }
}

enum class PipelineStage {
    IDLE,
    EXTRACTING_AUDIO,
    TRANSLATING_GEMINI,
    GENERATING_SYNC,
    COMPLETED,
    ERROR
}

sealed interface TranslationUiState {
    data object Idle : TranslationUiState
    data class Processing(
        val stage: PipelineStage,
        val progress: Float,
        val statusDetail: String
    ) : TranslationUiState

    data class Success(val item: DubbedMediaItem) : TranslationUiState
    data class Error(val message: String) : TranslationUiState
}

fun formatDurationClock(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

fun formatSrtTimestamp(ms: Long): String {
    val clamped = ms.coerceAtLeast(0L)
    val hours = clamped / 3_600_000L
    val minutes = (clamped % 3_600_000L) / 60_000L
    val seconds = (clamped % 60_000L) / 1_000L
    val millis = clamped % 1_000L
    return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
}

fun cuesToJson(cues: List<SubtitleCue>): String {
    val arr = JSONArray()
    cues.forEach { cue ->
        val obj = JSONObject()
        obj.put("index", cue.index)
        obj.put("startMs", cue.startMs)
        obj.put("endMs", cue.endMs)
        obj.put("originalText", cue.originalText)
        obj.put("translatedText", cue.translatedText)
        arr.put(obj)
    }
    return arr.toString()
}

fun cuesFromJson(raw: String): List<SubtitleCue> {
    return try {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            SubtitleCue(
                index = obj.optInt("index", i + 1),
                startMs = obj.optLong("startMs", i * 4000L),
                endMs = obj.optLong("endMs", (i + 1) * 4000L),
                originalText = obj.optString("originalText", ""),
                translatedText = obj.optString("translatedText", "")
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}

fun bookmarksToJson(bookmarks: List<TimestampBookmark>): String {
    val arr = JSONArray()
    bookmarks.forEach { b ->
        val obj = JSONObject()
        obj.put("id", b.id)
        obj.put("positionMs", b.positionMs)
        obj.put("label", b.label)
        arr.put(obj)
    }
    return arr.toString()
}

fun bookmarksFromJson(raw: String): List<TimestampBookmark> {
    return try {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            TimestampBookmark(
                id = obj.optString("id", "bm_$i"),
                positionMs = obj.optLong("positionMs", 0L),
                label = obj.optString("label", "")
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}
