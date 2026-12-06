package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.core.OutputMode
import com.example.core.TargetLanguage
import com.example.data.model.DubbedMediaItem
import com.example.data.model.SourceType
import com.example.data.model.bookmarksFromJson
import com.example.data.model.bookmarksToJson
import com.example.data.model.cuesFromJson
import com.example.data.model.cuesToJson

@Entity(tableName = "dubbed_items")
data class DubbedItemEntity(
    @PrimaryKey val id: String,
    val title: String,
    val sourceType: String,
    val sourceUriOrUrl: String,
    val playableMediaUri: String?,
    val posterUrl: String?,
    val detectedSourceLanguage: String,
    val targetLanguageCode: String,
    val outputModeCode: String,
    val summary: String,
    val durationMs: Long,
    val lastPositionMs: Long,
    val cuesJson: String,
    val bookmarksJson: String,
    val createdAtMs: Long
) {
    fun toDomain(): DubbedMediaItem = DubbedMediaItem(
        id = id,
        title = title,
        sourceType = SourceType.fromCode(sourceType),
        sourceUriOrUrl = sourceUriOrUrl,
        playableMediaUri = playableMediaUri,
        posterUrl = posterUrl,
        detectedSourceLanguage = detectedSourceLanguage,
        targetLanguage = TargetLanguage.fromCode(targetLanguageCode),
        outputMode = OutputMode.fromCode(outputModeCode),
        summary = summary,
        durationMs = durationMs,
        lastPositionMs = lastPositionMs,
        cues = cuesFromJson(cuesJson),
        bookmarks = bookmarksFromJson(bookmarksJson),
        createdAtMs = createdAtMs
    )

    companion object {
        fun fromDomain(item: DubbedMediaItem): DubbedItemEntity = DubbedItemEntity(
            id = item.id,
            title = item.title,
            sourceType = item.sourceType.code,
            sourceUriOrUrl = item.sourceUriOrUrl,
            playableMediaUri = item.playableMediaUri,
            posterUrl = item.posterUrl,
            detectedSourceLanguage = item.detectedSourceLanguage,
            targetLanguageCode = item.targetLanguage.code,
            outputModeCode = item.outputMode.code,
            summary = item.summary,
            durationMs = item.durationMs,
            lastPositionMs = item.lastPositionMs,
            cuesJson = cuesToJson(item.cues),
            bookmarksJson = bookmarksToJson(item.bookmarks),
            createdAtMs = item.createdAtMs
        )
    }
}
