package com.forbidad4tieba.hook.feature.ui

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.CRC32

internal enum class DetectedImageFormat(val fileExtension: String) {
    JPEG(".jpg"),
    PNG(".png"),
    WEBP(".webp"),
    GIF(".gif"),
    UNKNOWN(".jpg"),
}

internal sealed class MetadataStripResult {
    data class Stripped(
        val format: DetectedImageFormat,
        val bytes: ByteArray,
        val modified: Boolean,
    ) : MetadataStripResult()

    data class FallbackRequired(val reason: String) : MetadataStripResult()
}

/**
 * Pure lossless container-level privacy metadata stripper for JPEG, PNG, WebP, and GIF.
 * Preserves pixel streams, animations, and ICC color profiles while dropping EXIF/GPS/XMP/IPTC/text chunks.
 * When EXIF Orientation is in 2..8, synthesizes a minimal 26-byte Orientation-only TIFF tag with zero other fields.
 */
internal object ImageMetadataStripper {
    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )
    private val JPEG_JFIF_PREFIX = "JFIF\u0000".toByteArray(Charsets.US_ASCII)
    private val JPEG_EXIF_PREFIX = "Exif\u0000\u0000".toByteArray(Charsets.US_ASCII)
    private val JPEG_ICC_PROFILE_PREFIX = "ICC_PROFILE\u0000".toByteArray(Charsets.US_ASCII)
    private val JPEG_ADOBE_PREFIX = "Adobe".toByteArray(Charsets.US_ASCII)

    private val PNG_SAFE_ANCILLARY_CHUNKS = setOf(
        "iCCP", "sRGB", "gAMA", "cHRM", "cICP", "mDCV", "cLLI",
        "pHYs", "tRNS", "bKGD", "sBIT", "sPLT", "hIST",
        "acTL", "fcTL", "fdAT",
    )
    private const val WEBP_VP8X_ANIMATION_FLAG = 0x02
    private const val WEBP_VP8X_EXIF_FLAG = 0x08
    private const val WEBP_VP8X_XMP_FLAG = 0x04
    private const val TIFF_TAG_ORIENTATION = 0x0112

    fun detectFormat(bytes: ByteArray): DetectedImageFormat {
        if (bytes.size >= 6 &&
            bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == '8'.code.toByte() &&
            (bytes[4] == '7'.code.toByte() || bytes[4] == '9'.code.toByte()) &&
            bytes[5] == 'a'.code.toByte()
        ) {
            return DetectedImageFormat.GIF
        }
        if (bytes.size >= 2 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte()
        ) {
            return DetectedImageFormat.JPEG
        }
        if (bytes.size >= PNG_SIGNATURE.size && matchesPrefix(bytes, 0, PNG_SIGNATURE)) {
            return DetectedImageFormat.PNG
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return DetectedImageFormat.WEBP
        }
        return DetectedImageFormat.UNKNOWN
    }

    fun isAnimatedContainer(bytes: ByteArray): Boolean {
        val input = ImageContainer(bytes)
        return when (detectFormat(bytes)) {
            DetectedImageFormat.GIF -> true
            DetectedImageFormat.PNG -> {
                var offset = PNG_SIGNATURE.size
                while (offset + 12 <= bytes.size) {
                    val chunkLength = readU32BE(input, offset)
                    val chunkType = String(bytes, offset + 4, 4, Charsets.US_ASCII)
                    if (chunkType == "acTL") return true
                    if (chunkType == "IDAT" || chunkType == "IEND") return false
                    if (chunkLength > Int.MAX_VALUE - 12L || offset + 12L + chunkLength > bytes.size) {
                        return false
                    }
                    offset += 12 + chunkLength.toInt()
                }
                false
            }
            DetectedImageFormat.WEBP -> {
                var offset = 12
                val limit = bytes.size
                while (offset + 8 <= limit) {
                    val fourcc = String(bytes, offset, 4, Charsets.US_ASCII)
                    val chunkSize = readU32LE(input, offset + 4)
                    if (fourcc == "ANIM") return true
                    if (fourcc == "VP8X" && chunkSize >= 10L && offset + 9 <= limit) {
                        val flags = bytes[offset + 8].toInt() and 0xFF
                        if ((flags and WEBP_VP8X_ANIMATION_FLAG) != 0) return true
                    }
                    val padded = chunkSize + (chunkSize and 1L)
                    if (padded < 0L || offset + 8L + padded > limit) break
                    offset += (8L + padded).toInt()
                }
                false
            }
            DetectedImageFormat.JPEG,
            DetectedImageFormat.UNKNOWN,
            -> false
        }
    }

    enum class FileResult { CLEAN, STAGED, INVALID }

    fun stripFile(file: File, destination: File, format: DetectedImageFormat): FileResult =
        RandomAccessFile(file, "r").use { source ->
            ImageContainer(source, destination).use { input ->
                val header = ByteArray(minOf(12, input.size)) { input[it] }
                if (detectFormat(header) != format) return FileResult.INVALID
                if (strip(input, format) != null) return FileResult.INVALID
                input.finish()
                if (input.modified) FileResult.STAGED else FileResult.CLEAN
            }
        }

    fun strip(input: ByteArray): MetadataStripResult = ImageContainer(input).use { container ->
        val format = detectFormat(input)
        val error = strip(container, format)
        if (error != null) return MetadataStripResult.FallbackRequired(error)
        MetadataStripResult.Stripped(format, requireNotNull(container.finish()), container.modified)
    }

    private fun strip(input: ImageContainer, format: DetectedImageFormat): String? = when (format) {
        DetectedImageFormat.GIF -> stripGif(input)
        DetectedImageFormat.JPEG -> stripJpeg(input)
        DetectedImageFormat.PNG -> stripPng(input)
        DetectedImageFormat.WEBP -> stripWebp(input)
        DetectedImageFormat.UNKNOWN -> "unknown_format"
    }

    private val EMPTY = ByteArray(0)

    private fun stripJpeg(input: ImageContainer): String? {
        var offset = 2
        var seenSos = false
        var seenEoi = false
        var emittedOrientationSegment = false

        while (offset < input.size) {
            if (input[offset] != 0xFF.toByte()) {
                return "jpeg_expected_marker"
            }
            val markerStart = offset
            while (offset < input.size && input[offset] == 0xFF.toByte()) {
                offset++
            }
            if (offset >= input.size) {
                return "jpeg_truncated_marker"
            }
            val marker = input[offset].toInt() and 0xFF
            offset++

            if (marker == 0xD9) {
                seenEoi = true
                input.replace(offset, input.size)
                break
            }

            if (marker == 0x01 || marker in 0xD0..0xD8) {
                continue
            }

            if (input.size - offset < 2) {
                return "jpeg_truncated_segment_length"
            }
            val segmentLength = readU16BE(input, offset)
            if (segmentLength < 2 || segmentLength > input.size - offset) {
                return "jpeg_invalid_segment_length"
            }

            if (marker == 0xDA) {
                seenSos = true
                offset += segmentLength

                var foundNextMarker = false
                while (offset < input.size) {
                    if (input[offset] != 0xFF.toByte()) {
                        offset++
                        continue
                    }
                    var probe = offset + 1
                    while (probe < input.size && input[probe] == 0xFF.toByte()) {
                        probe++
                    }
                    if (probe >= input.size) {
                        return "jpeg_truncated_scan_marker"
                    }
                    val code = input[probe].toInt() and 0xFF
                    if (code == 0x00 || code in 0xD0..0xD7) {
                        offset = probe + 1
                        continue
                    }
                    foundNextMarker = true
                    break
                }
                if (!foundNextMarker) {
                    return "jpeg_missing_eoi_after_scan"
                }
                continue
            }

            val payloadOffset = offset + 2
            val payloadLength = segmentLength - 2
            if (marker == 0xE1 &&
                payloadLength >= JPEG_EXIF_PREFIX.size &&
                input.matches(payloadOffset, JPEG_EXIF_PREFIX)
            ) {
                val orientation = readTiffOrientation(
                    data = input,
                    tiffOffset = payloadOffset + JPEG_EXIF_PREFIX.size,
                    tiffLength = payloadLength - JPEG_EXIF_PREFIX.size,
                )
                if (!emittedOrientationSegment && orientation != null && orientation in 2..8) {
                    val payload = JPEG_EXIF_PREFIX + buildOrientationOnlyTiff(orientation)
                    val length = payload.size + 2
                    val header = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte())
                    input.replace(markerStart, offset + segmentLength, header + payload)
                    emittedOrientationSegment = true
                } else {
                    input.replace(markerStart, offset + segmentLength)
                }
            } else if (!shouldKeepJpegSegment(marker, input, payloadOffset, payloadLength)) {
                input.replace(markerStart, offset + segmentLength)
            }
            offset += segmentLength
        }

        if (!seenSos || !seenEoi) {
            return "jpeg_incomplete"
        }
        return null
    }

    private fun shouldKeepJpegSegment(
        marker: Int,
        input: ImageContainer,
        payloadOffset: Int,
        payloadLength: Int,
    ): Boolean {
        return when (marker) {
            0xE0 -> payloadLength >= 5 && input.matches(payloadOffset, JPEG_JFIF_PREFIX)
            0xE2 -> payloadLength >= JPEG_ICC_PROFILE_PREFIX.size &&
                input.matches(payloadOffset, JPEG_ICC_PROFILE_PREFIX)
            0xEE -> payloadLength >= JPEG_ADOBE_PREFIX.size &&
                input.matches(payloadOffset, JPEG_ADOBE_PREFIX)
            in 0xE1..0xEF, 0xFE -> false
            else -> true
        }
    }

    private fun stripPng(input: ImageContainer): String? {
        var offset = PNG_SIGNATURE.size
        var seenIhdr = false
        var seenIdat = false
        var seenIend = false
        var emittedExifChunk = false

        while (offset < input.size) {
            if (input.size - offset < 12) {
                return "png_truncated_chunk"
            }
            val chunkLength = readU32BE(input, offset)
            if (chunkLength > Int.MAX_VALUE - 12L || offset + 12L + chunkLength > input.size) {
                return "png_invalid_chunk_length"
            }
            val totalChunkBytes = 12 + chunkLength.toInt()
            val chunkType = input.fourcc(offset + 4)
            val isCritical = (input[offset + 4].toInt() and 0x20) == 0

            if (chunkType == "IHDR") seenIhdr = true
            if (chunkType == "IDAT") seenIdat = true
            if (chunkType == "IEND") seenIend = true

            if (chunkType == "eXIf" && !seenIdat) {
                val orientation = readTiffOrientation(input, offset + 8, chunkLength.toInt())
                if (!emittedExifChunk && orientation != null && orientation in 2..8) {
                    val cleanChunk = buildPngChunk("eXIf", buildOrientationOnlyTiff(orientation))
                    input.replace(offset, offset + totalChunkBytes, cleanChunk)
                    emittedExifChunk = true
                } else {
                    input.replace(offset, offset + totalChunkBytes)
                }
            } else if (!isCritical && chunkType !in PNG_SAFE_ANCILLARY_CHUNKS) {
                input.replace(offset, offset + totalChunkBytes)
            }
            offset += totalChunkBytes
            if (seenIend) {
                input.replace(offset, input.size)
                break
            }
        }

        if (!seenIhdr || !seenIdat || !seenIend) {
            return "png_incomplete"
        }
        return null
    }

    private fun stripWebp(input: ImageContainer): String? {
        val riffSize = readU32LE(input, 4)
        if (riffSize < 4L || 8L + riffSize > input.size) {
            return "webp_invalid_riff_size"
        }
        val riffEnd = (8L + riffSize).toInt()
        var offset = 12
        var seenImagePayload = false
        var flagOffset = -1
        var originalFlags = 0
        var preservedOrientation: Int? = null
        var tailStart = riffEnd
        while (offset < riffEnd) {
            if (riffEnd - offset < 8) {
                return "webp_truncated_chunk_header"
            }
            val fourcc = input.fourcc(offset)
            val chunkSize = readU32LE(input, offset + 4)
            val paddedSize = chunkSize + (chunkSize and 1L)
            if (offset + 8L + paddedSize > riffEnd) {
                return "webp_truncated_chunk_payload"
            }
            val totalBytes = (8L + paddedSize).toInt()

            when (fourcc) {
                "EXIF" -> {
                    if (preservedOrientation == null) {
                        preservedOrientation = readWebpExifOrientation(input, offset + 8, chunkSize.toInt())
                    }
                    // Only a canonical orientation chunk at the end can stay in place.
                    if (offset + totalBytes == riffEnd) tailStart = offset
                    else input.replace(offset, offset + totalBytes)
                }
                "VP8X" -> {
                    if (chunkSize < 10L) {
                        return "webp_invalid_vp8x"
                    }
                    if (flagOffset < 0) {
                        flagOffset = input.outputOffset(offset + 8)
                        originalFlags = input[offset + 8].toInt() and 0xFF
                    }
                }
                "VP8 ", "VP8L", "ANMF" -> seenImagePayload = true
                "ALPH", "ICCP", "ANIM" -> Unit
                else -> input.replace(offset, offset + totalBytes)
            }
            offset += totalBytes
        }
        if (!seenImagePayload) {
            return "webp_missing_image_payload"
        }

        val exif = if (flagOffset >= 0 && preservedOrientation != null && preservedOrientation in 2..8) {
            buildWebpChunk("EXIF", buildOrientationOnlyTiff(preservedOrientation))
        } else {
            EMPTY
        }
        input.replace(tailStart, input.size, exif)
        val clearedFlags = originalFlags and (WEBP_VP8X_EXIF_FLAG or WEBP_VP8X_XMP_FLAG).inv()
        val flags = if (exif.isEmpty()) clearedFlags else clearedFlags or WEBP_VP8X_EXIF_FLAG
        input.updateWebpHeader(flagOffset, originalFlags, flags)
        return null
    }

    private fun stripGif(input: ImageContainer): String? {
        if (input.size < 13) return "gif_missing_screen"
        fun paletteSize(packed: Int): Int = if (packed and 0x80 == 0) 0 else 6 shl (packed and 7)
        var offset = 13 + paletteSize(input[10].toInt())
        var seenFrame = false
        while (offset < input.size) {
            val start = offset
            var keep = true
            when (input[offset++].toInt() and 0xff) {
                0x3b -> {
                    if (!seenFrame) return "gif_missing_frame"
                    input.replace(offset, input.size)
                    return null
                }
                0x2c -> {
                    if (input.size - offset < 10) return "gif_missing_descriptor"
                    val header = 10 + paletteSize(input[offset + 8].toInt()) // descriptor, palette, LZW code size
                    if (header > input.size - offset) return "gif_truncated_palette"
                    offset += header
                    seenFrame = true
                }
                0x21 -> {
                    if (input.size - offset < 2) return "gif_missing_extension"
                    val label = input[offset++].toInt() and 0xff
                    val length = input[offset].toInt() and 0xff
                    keep = when (label) {
                        0xf9 -> length == 4 // graphic control (delay, disposal, transparency)
                        0x01 -> length == 12 // rendered plain text
                        0xff -> length == 11 && GIF_APPLICATIONS.any { input.matches(offset + 1, it) }
                        else -> false // comments, XMP and private application blocks
                    }
                }
                else -> return "gif_invalid_block"
            }
            while (true) {
                if (offset >= input.size) return "gif_truncated_block"
                val length = input[offset++].toInt() and 0xff
                if (length == 0) break
                if (length > input.size - offset) return "gif_truncated_payload"
                offset += length
            }
            if (!keep) input.replace(start, offset)
        }
        return "gif_missing_trailer"
    }

    private val GIF_APPLICATIONS = listOf("NETSCAPE2.0", "ANIMEXTS1.0", "ICCRGBG1012").map { it.toByteArray(Charsets.US_ASCII) }

    internal fun readTiffOrientation(data: ByteArray, tiffOffset: Int, tiffLength: Int): Int? =
        readTiffOrientation(ImageContainer(data), tiffOffset, tiffLength)

    private fun readTiffOrientation(data: ImageContainer, tiffOffset: Int, tiffLength: Int): Int? {
        if (tiffOffset < 0 || tiffLength < 8 || tiffLength > data.size - tiffOffset) return null
        val littleEndian = when {
            data[tiffOffset] == 'I'.code.toByte() &&
                data[tiffOffset + 1] == 'I'.code.toByte() &&
                data[tiffOffset + 2] == 0x2A.toByte() &&
                data[tiffOffset + 3] == 0x00.toByte() -> true
            data[tiffOffset] == 'M'.code.toByte() &&
                data[tiffOffset + 1] == 'M'.code.toByte() &&
                data[tiffOffset + 2] == 0x00.toByte() &&
                data[tiffOffset + 3] == 0x2A.toByte() -> false
            else -> return null
        }
        val ifdOffset = if (littleEndian) {
            readU32LE(data, tiffOffset + 4)
        } else {
            readU32BE(data, tiffOffset + 4)
        }
        if (ifdOffset < 8L || ifdOffset + 2L > tiffLength) return null
        val dirStart = tiffOffset + ifdOffset.toInt()
        val entryCount = readU16(data, dirStart, littleEndian)
        if (entryCount <= 0 || entryCount > 512) return null
        if (ifdOffset + 2L + entryCount * 12L > tiffLength) return null

        for (index in 0 until entryCount) {
            val entryOffset = dirStart + 2 + index * 12
            val tag = readU16(data, entryOffset, littleEndian)
            if (tag != TIFF_TAG_ORIENTATION) continue
            val fieldType = readU16(data, entryOffset + 2, littleEndian)
            val count = readU32(data, entryOffset + 4, littleEndian)
            if (count != 1L) return null
            val value = when (fieldType) {
                3 -> readU16(data, entryOffset + 8, littleEndian)
                4 -> readU32(data, entryOffset + 8, littleEndian).toInt()
                else -> return null
            }
            return value.takeIf { it in 1..8 }
        }
        return null
    }

    private fun readWebpExifOrientation(data: ImageContainer, offset: Int, length: Int): Int? {
        if (length >= JPEG_EXIF_PREFIX.size + 8 && data.matches(offset, JPEG_EXIF_PREFIX)) {
            return readTiffOrientation(data, offset + JPEG_EXIF_PREFIX.size, length - JPEG_EXIF_PREFIX.size)
        }
        return readTiffOrientation(data, offset, length)
    }

    internal fun buildOrientationOnlyTiff(orientation: Int): ByteArray {
        return byteArrayOf(
            'M'.code.toByte(), 'M'.code.toByte(),
            0x00, 0x2A,
            0x00, 0x00, 0x00, 0x08,
            0x00, 0x01,
            0x01, 0x12,
            0x00, 0x03,
            0x00, 0x00, 0x00, 0x01,
            0x00, (orientation and 0xFF).toByte(), 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
        )
    }

    private fun buildPngChunk(type: String, payload: ByteArray): ByteArray {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        val crc = CRC32().apply {
            update(typeBytes)
            update(payload)
        }.value
        return ByteArrayOutputStream(12 + payload.size).apply {
            writeU32BE(this, payload.size.toLong())
            write(typeBytes)
            write(payload)
            writeU32BE(this, crc)
        }.toByteArray()
    }

    private fun buildWebpChunk(fourcc: String, payload: ByteArray): ByteArray {
        val pad = payload.size and 1
        return ByteArrayOutputStream(8 + payload.size + pad).apply {
            write(fourcc.toByteArray(Charsets.US_ASCII))
            writeU32LE(this, payload.size.toLong())
            write(payload)
            if (pad == 1) write(0)
        }.toByteArray()
    }

    private fun matchesPrefix(data: ByteArray, offset: Int, prefix: ByteArray): Boolean {
        if (offset < 0 || offset + prefix.size > data.size) return false
        for (index in prefix.indices) {
            if (data[offset + index] != prefix[index]) return false
        }
        return true
    }

    private fun readU16BE(data: ImageContainer, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    }

    private fun readU16LE(data: ImageContainer, offset: Int): Int {
        return (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readU16(data: ImageContainer, offset: Int, littleEndian: Boolean): Int =
        if (littleEndian) readU16LE(data, offset) else readU16BE(data, offset)

    private fun readU32(data: ImageContainer, offset: Int, littleEndian: Boolean): Long =
        if (littleEndian) readU32LE(data, offset) else readU32BE(data, offset)

    private fun readU32BE(data: ImageContainer, offset: Int): Long {
        return ((data[offset].toLong() and 0xFFL) shl 24) or
            ((data[offset + 1].toLong() and 0xFFL) shl 16) or
            ((data[offset + 2].toLong() and 0xFFL) shl 8) or
            (data[offset + 3].toLong() and 0xFFL)
    }

    private fun readU32LE(data: ImageContainer, offset: Int): Long {
        return (data[offset].toLong() and 0xFFL) or
            ((data[offset + 1].toLong() and 0xFFL) shl 8) or
            ((data[offset + 2].toLong() and 0xFFL) shl 16) or
            ((data[offset + 3].toLong() and 0xFFL) shl 24)
    }

    private fun writeU32BE(output: ByteArrayOutputStream, value: Long) {
        output.write(((value shr 24) and 0xFFL).toInt())
        output.write(((value shr 16) and 0xFFL).toInt())
        output.write(((value shr 8) and 0xFFL).toInt())
        output.write((value and 0xFFL).toInt())
    }

    private fun writeU32LE(output: ByteArrayOutputStream, value: Long) {
        output.write((value and 0xFFL).toInt())
        output.write(((value shr 8) and 0xFFL).toInt())
        output.write(((value shr 16) and 0xFFL).toInt())
        output.write(((value shr 24) and 0xFFL).toInt())
    }
}
