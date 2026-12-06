package com.example.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private const val TAG = "VideoMetadataExtractor"

data class ExtractedVideoData(
    val displayName: String,
    val mimeType: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val keyframes: List<Bitmap>,
    val inlineVideoBytes: ByteArray?,
    val thumbnailPath: String?
)

class VideoMetadataExtractor(private val context: Context) {
    suspend fun inspectVideo(uri: Uri): ExtractedVideoData = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var displayName = uri.lastPathSegment ?: "Uploaded Video.mp4"
        var sizeBytes = 0L

        resolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) {
                    displayName = cursor.getString(nameIdx) ?: displayName
                }
                if (sizeIdx >= 0) {
                    sizeBytes = cursor.getLong(sizeIdx)
                }
            }
        }

        val mimeType = resolver.getType(uri) ?: guessMimeFromName(displayName)
        val retriever = MediaMetadataRetriever()
        var durationMs = 16_000L
        val keyframes = mutableListOf<Bitmap>()
        var thumbnailPath: String? = null

        try {
            retriever.setDataSource(context, uri)
            val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            durationMs = durationStr?.toLongOrNull()?.coerceAtLeast(3_000L) ?: 16_000L

            val samplePoints = listOf(0.10, 0.35, 0.65, 0.88)
            samplePoints.forEachIndexed { idx, fraction ->
                val timeUs = (durationMs * 1000L * fraction).toLong()
                val rawBitmap = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (rawBitmap != null) {
                    val scaled = scaleBitmap(rawBitmap, maxDimension = 512)
                    keyframes.add(scaled)
                    if (idx == 0) {
                        thumbnailPath = saveThumbnailToDisk(scaled)
                    }
                    if (scaled !== rawBitmap) {
                        rawBitmap.recycle()
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "MediaMetadataRetriever failed for $uri", e)
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }

        // Keep inline video bytes strictly under 12 MB to stay safely within Gemini inline payload limits
        val maxInlineBytes = 12 * 1024 * 1024L
        val inlineBytes: ByteArray? = if (sizeBytes in 1..maxInlineBytes) {
            try {
                resolver.openInputStream(uri)?.use { input ->
                    val bytes = input.readBytes()
                    if (bytes.size <= maxInlineBytes) bytes else null
                }
            } catch (e: Exception) {
                Log.w(TAG, "Unable to read inline video bytes", e)
                null
            }
        } else {
            null
        }

        ExtractedVideoData(
            displayName = displayName,
            mimeType = mimeType,
            durationMs = durationMs,
            sizeBytes = sizeBytes,
            keyframes = keyframes,
            inlineVideoBytes = inlineBytes,
            thumbnailPath = thumbnailPath
        )
    }

    private fun scaleBitmap(source: Bitmap, maxDimension: Int): Bitmap {
        val width = source.width
        val height = source.height
        if (width <= maxDimension && height <= maxDimension) return source
        val ratio = width.toFloat() / height.toFloat()
        val targetW: Int
        val targetH: Int
        if (width >= height) {
            targetW = maxDimension
            targetH = (maxDimension / ratio).toInt().coerceAtLeast(1)
        } else {
            targetH = maxDimension
            targetW = (maxDimension * ratio).toInt().coerceAtLeast(1)
        }
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }

    private fun saveThumbnailToDisk(bitmap: Bitmap): String? {
        return try {
            val dir = File(context.filesDir, "thumbnails").apply { mkdirs() }
            val outFile = File(dir, "thumb_${UUID.randomUUID()}.jpg")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, fos)
            }
            outFile.absolutePath
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save video thumbnail", e)
            null
        }
    }

    private fun guessMimeFromName(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".mov") -> "video/quicktime"
            else -> "video/mp4"
        }
    }
}
