package me.eternal.purrfect.core.features.impl.messaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.Base64
import kotlinx.coroutines.withTimeoutOrNull
import me.eternal.purrfect.common.data.ContentType
import me.eternal.purrfect.core.ModContext
import me.eternal.purrfect.core.features.impl.downloader.decoder.AttachmentType
import me.eternal.purrfect.core.features.impl.downloader.decoder.MessageDecoder
import me.eternal.purrfect.core.wrapper.impl.Message
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.roundToInt

object AutoReplyMediaHelper {
    private const val MAX_DOWNLOAD_BYTES = 14 * 1024 * 1024
    private const val MAX_INLINE_VIDEO_BYTES = 5 * 1024 * 1024
    private const val MAX_INLINE_AUDIO_BYTES = 6 * 1024 * 1024
    private const val MAX_IMAGE_DIMENSION = 1024
    private const val JPEG_QUALITY = 82
    private const val DOWNLOAD_TIMEOUT_MS = 14_000L

    enum class MediaKind {
        IMAGE,
        VIDEO,
        AUDIO
    }

    data class InlineMediaData(
        val mimeType: String,
        val base64Data: String,
        val kind: MediaKind,
    )

    suspend fun extractInlineMedia(
        context: ModContext,
        message: Message,
        contentType: ContentType?,
    ): InlineMediaData? {
        val supported = when (contentType) {
            ContentType.SNAP,
            ContentType.TINY_SNAP,
            ContentType.EXTERNAL_MEDIA,
            ContentType.SHARE,
            ContentType.NOTE -> true
            else -> false
        }
        if (!supported) return null

        val msgContent = message.messageContent ?: return null
        if (msgContent.content == null) return null

        return withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
            runCatching {
                val attachments = MessageDecoder.decode(msgContent)
                if (attachments.isEmpty()) return@runCatching null

                val candidates = when (contentType) {
                    ContentType.NOTE -> attachments.filter { it.type == AttachmentType.NOTE }.ifEmpty { attachments }
                    else -> attachments.filter { att ->
                        att.type == AttachmentType.SNAP ||
                            att.type == AttachmentType.EXTERNAL_MEDIA ||
                            att.type == AttachmentType.ORIGINAL_STORY
                    }.ifEmpty { attachments }
                }

                for (attachment in candidates) {
                    var rawBytes: ByteArray? = null
                    attachment.openStream { stream, _ ->
                        if (stream != null) {
                            rawBytes = readBoundedBytes(stream, MAX_DOWNLOAD_BYTES)
                        }
                    }
                    val bytes = rawBytes ?: continue
                    if (bytes.size < 16) continue

                    if (contentType == ContentType.NOTE || attachment.type == AttachmentType.NOTE) {
                        val audioMedia = encodeAudioPayload(bytes)
                        if (audioMedia != null) return@runCatching audioMedia
                        continue
                    }

                    val extracted = extractVisualPayload(context, bytes)
                    if (extracted != null) {
                        return@runCatching extracted
                    }
                }
                null
            }.onFailure {
                context.log.warn("AutoReply media extract failed: ${it.message}")
            }.getOrNull()
        }
    }

    private fun readBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray? {
        return stream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) return null
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }

    private fun encodeAudioPayload(rawBytes: ByteArray): InlineMediaData? {
        val payload = if (isZipHeader(rawBytes)) {
            extractLargestNonOverlayEntry(rawBytes) ?: rawBytes
        } else {
            rawBytes
        }
        if (payload.size < 16 || payload.size > MAX_INLINE_AUDIO_BYTES) return null
        val mime = detectAudioMimeType(payload)
        val b64 = Base64.encodeToString(payload, Base64.NO_WRAP)
        return InlineMediaData(mimeType = mime, base64Data = b64, kind = MediaKind.AUDIO)
    }

    private fun extractVisualPayload(context: ModContext, bytes: ByteArray): InlineMediaData? {
        // Snapchat snaps with overlays are frequently ZIP archives containing media + overlay files
        if (isZipHeader(bytes)) {
            var bestImageBytes: ByteArray? = null
            var bestVideoBytes: ByteArray? = null
            var fallbackOverlayBytes: ByteArray? = null
            runCatching {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        if (entry.isDirectory) continue
                        val entryBytes = readBoundedBytes(zis, MAX_DOWNLOAD_BYTES) ?: continue
                        val lowerName = entry.name.lowercase()
                        when {
                            looksLikeImage(entryBytes) -> {
                                if (lowerName.contains("overlay")) {
                                    if (fallbackOverlayBytes == null || entryBytes.size > fallbackOverlayBytes!!.size) {
                                        fallbackOverlayBytes = entryBytes
                                    }
                                } else {
                                    if (bestImageBytes == null || entryBytes.size > bestImageBytes!!.size) {
                                        bestImageBytes = entryBytes
                                    }
                                }
                            }
                            isVideoHeader(entryBytes) -> {
                                if (bestVideoBytes == null || entryBytes.size > bestVideoBytes!!.size) {
                                    bestVideoBytes = entryBytes
                                }
                            }
                        }
                    }
                }
            }
            bestImageBytes?.let { img ->
                compressAndEncodeImage(img)?.let { return it }
            }
            bestVideoBytes?.let { vid ->
                encodeVideoOrKeyframe(context, vid)?.let { return it }
            }
            fallbackOverlayBytes?.let { ov ->
                compressAndEncodeImage(ov)?.let { return it }
            }
            return null
        }

        if (isVideoHeader(bytes)) {
            return encodeVideoOrKeyframe(context, bytes)
        }
        if (looksLikeImage(bytes)) {
            return compressAndEncodeImage(bytes)
        }
        return null
    }

    private fun extractLargestNonOverlayEntry(zipBytes: ByteArray): ByteArray? {
        var best: ByteArray? = null
        runCatching {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val entryBytes = readBoundedBytes(zis, MAX_INLINE_AUDIO_BYTES) ?: continue
                    if (entry.name.lowercase().contains("overlay")) continue
                    if (best == null || entryBytes.size > best!!.size) {
                        best = entryBytes
                    }
                }
            }
        }
        return best
    }

    private fun encodeVideoOrKeyframe(context: ModContext, videoBytes: ByteArray): InlineMediaData? {
        // Send compact MP4 clips directly to Gemini (understands both visuals & spoken audio in video snaps!)
        if (videoBytes.size <= MAX_INLINE_VIDEO_BYTES) {
            val b64 = Base64.encodeToString(videoBytes, Base64.NO_WRAP)
            return InlineMediaData(
                mimeType = "video/mp4",
                base64Data = b64,
                kind = MediaKind.VIDEO
            )
        }

        // Larger videos: extract a crisp keyframe via MediaMetadataRetriever
        val tempFile = runCatching {
            File.createTempFile("ar_vid_", ".mp4", context.androidContext.cacheDir).apply {
                writeBytes(videoBytes)
            }
        }.getOrNull() ?: return null

        return try {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(tempFile.absolutePath)
                val frame = retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.frameAtTime
                    ?: return null
                compressBitmap(frame)?.copy(kind = MediaKind.VIDEO)
            } finally {
                runCatching { retriever.release() }
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private fun detectAudioMimeType(bytes: ByteArray): String {
        if (bytes.size >= 12 &&
            bytes[4] == 'f'.code.toByte() &&
            bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() &&
            bytes[7] == 'p'.code.toByte()
        ) {
            return "audio/mp4"
        }
        if (bytes.size >= 4 &&
            bytes[0] == 'O'.code.toByte() &&
            bytes[1] == 'g'.code.toByte() &&
            bytes[2] == 'g'.code.toByte() &&
            bytes[3] == 'S'.code.toByte()
        ) {
            return "audio/ogg"
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()
        ) {
            return "audio/wav"
        }
        if ((bytes.size >= 3 && bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()) ||
            (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && (bytes[1].toInt() and 0xE0) == 0xE0 && (bytes[1].toInt() and 0x06) != 0)
        ) {
            return "audio/mpeg"
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && (bytes[1] == 0xF1.toByte() || bytes[1] == 0xF9.toByte())) {
            return "audio/aac"
        }
        return "audio/mp4"
    }

    private fun isZipHeader(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()

    private fun isVideoHeader(bytes: ByteArray): Boolean =
        bytes.size >= 12 &&
            bytes[4] == 'f'.code.toByte() &&
            bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() &&
            bytes[7] == 'p'.code.toByte()

    private fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        // JPEG
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) return true
        // PNG
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()) return true
        // WEBP (RIFF....WEBP)
        if (bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) return true
        return false
    }

    private fun compressAndEncodeImage(imageBytes: ByteArray): InlineMediaData? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var sampleSize = 1
        val maxDim = max(boundsOpts.outWidth, boundsOpts.outHeight)
        while (maxDim / sampleSize > MAX_IMAGE_DIMENSION * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, decodeOpts) ?: return null
        return compressBitmap(decoded)
    }

    private fun compressBitmap(decoded: Bitmap): InlineMediaData? {
        val scaled = try {
            val currentMax = max(decoded.width, decoded.height)
            if (currentMax > MAX_IMAGE_DIMENSION) {
                val ratio = MAX_IMAGE_DIMENSION.toFloat() / currentMax.toFloat()
                val newW = (decoded.width * ratio).roundToInt().coerceAtLeast(1)
                val newH = (decoded.height * ratio).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, newW, newH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }
        } catch (_: Throwable) {
            decoded.recycle()
            return null
        }

        return try {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            InlineMediaData(mimeType = "image/jpeg", base64Data = b64, kind = MediaKind.IMAGE)
        } finally {
            scaled.recycle()
        }
    }
}
