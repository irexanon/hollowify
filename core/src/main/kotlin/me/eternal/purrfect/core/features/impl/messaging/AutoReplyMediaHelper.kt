package me.eternal.purrfect.core.features.impl.messaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.withTimeoutOrNull
import me.eternal.purrfect.common.data.ContentType
import me.eternal.purrfect.core.ModContext
import me.eternal.purrfect.core.features.impl.downloader.decoder.AttachmentType
import me.eternal.purrfect.core.features.impl.downloader.decoder.MessageDecoder
import me.eternal.purrfect.core.wrapper.impl.Message
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.roundToInt

object AutoReplyMediaHelper {
    private const val MAX_DOWNLOAD_BYTES = 12 * 1024 * 1024
    private const val MAX_IMAGE_DIMENSION = 1024
    private const val JPEG_QUALITY = 82
    private const val DOWNLOAD_TIMEOUT_MS = 12_000L

    data class InlineImageData(
        val mimeType: String,
        val base64Data: String,
    )

    suspend fun extractInlinePhoto(
        context: ModContext,
        message: Message,
        contentType: ContentType?,
    ): InlineImageData? {
        if (contentType != ContentType.SNAP && contentType != ContentType.EXTERNAL_MEDIA) {
            return null
        }
        val msgContent = message.messageContent ?: return null
        if (msgContent.content == null) return null

        return withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
            runCatching {
                val attachments = MessageDecoder.decode(msgContent)
                if (attachments.isEmpty()) return@runCatching null

                val candidates = attachments.filter { att ->
                    att.type == AttachmentType.SNAP ||
                        att.type == AttachmentType.EXTERNAL_MEDIA ||
                        att.type == AttachmentType.ORIGINAL_STORY
                }.ifEmpty { attachments }

                for (attachment in candidates) {
                    var rawBytes: ByteArray? = null
                    attachment.openStream { stream, _ ->
                        if (stream != null) {
                            rawBytes = readBoundedBytes(stream, MAX_DOWNLOAD_BYTES)
                        }
                    }
                    val bytes = rawBytes ?: continue
                    if (bytes.size < 16) continue

                    val imageBytes = extractImagePayload(bytes) ?: continue
                    val encoded = compressAndEncodeImage(imageBytes)
                    if (encoded != null) {
                        return@runCatching encoded
                    }
                }
                null
            }.onFailure {
                context.log.warn("AutoReply photo vision extract failed: ${it.message}")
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

    private fun extractImagePayload(bytes: ByteArray): ByteArray? {
        // Snapchat snaps with overlays are frequently ZIP archives containing media + overlay files
        if (isZipHeader(bytes)) {
            var bestMediaBytes: ByteArray? = null
            var fallbackOverlayBytes: ByteArray? = null
            runCatching {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        if (entry.isDirectory) continue
                        val entryBytes = readBoundedBytes(zis, MAX_DOWNLOAD_BYTES) ?: continue
                        if (!looksLikeImage(entryBytes)) continue
                        val lowerName = entry.name.lowercase()
                        if (lowerName.contains("overlay")) {
                            if (fallbackOverlayBytes == null || entryBytes.size > fallbackOverlayBytes!!.size) {
                                fallbackOverlayBytes = entryBytes
                            }
                        } else {
                            if (bestMediaBytes == null || entryBytes.size > bestMediaBytes!!.size) {
                                bestMediaBytes = entryBytes
                            }
                        }
                    }
                }
            }
            return bestMediaBytes ?: fallbackOverlayBytes
        }

        // Skip obvious MP4/video streams quickly
        if (isVideoHeader(bytes)) return null
        return if (looksLikeImage(bytes)) bytes else null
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

    private fun compressAndEncodeImage(imageBytes: ByteArray): InlineImageData? {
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
        } catch (e: Throwable) {
            decoded.recycle()
            return null
        }

        return try {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            InlineImageData(mimeType = "image/jpeg", base64Data = b64)
        } finally {
            scaled.recycle()
        }
    }
}
