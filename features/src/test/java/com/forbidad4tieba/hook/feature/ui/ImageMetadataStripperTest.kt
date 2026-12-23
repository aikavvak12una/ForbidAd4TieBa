package com.forbidad4tieba.hook.feature.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

class ImageMetadataStripperTest {
    @Test
    fun removesGifCommentsAndXmpWithoutLosingFramesOrLoopControl() {
        val screen = byteArrayOf(1, 0, 1, 0, 0, 0, 0)
        val loop = byteArrayOf(0x21, 0xff.toByte(), 11) + "NETSCAPE2.0".toByteArray() + byteArrayOf(3, 1, 0, 0, 0)
        val frame = byteArrayOf(0x21, 0xf9.toByte(), 4, 0, 5, 0, 0, 0, 0x2c, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 2, 0x44, 1, 0)
        val comment = byteArrayOf(0x21, 0xfe.toByte(), 3) + "GPS".toByteArray() + byteArrayOf(0)
        val xmp = byteArrayOf(0x21, 0xff.toByte(), 11) + "XMP DataXMP".toByteArray() + byteArrayOf(2, 1, 2, 0)
        for (version in listOf("GIF87a", "GIF89a")) {
            val header = version.toByteArray() + screen
            val source = header + comment + loop + frame + xmp + frame + 0x3b.toByte()
            val result = ImageMetadataStripper.strip(source) as MetadataStripResult.Stripped
            assertArrayEquals(header + loop + frame + frame + 0x3b.toByte(), result.bytes)
            assertTrue(ImageMetadataStripper.strip(source.dropLast(1).toByteArray()) is MetadataStripResult.FallbackRequired)
        }
    }

    @Test
    fun detectsAnimatedContainersAcrossGifApngAndAnimatedWebp() {
        assertTrue(ImageMetadataStripper.isAnimatedContainer("GIF89a1234".toByteArray()))

        val pngSig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val staticPng = concat(pngSig, pngChunk("IHDR", ByteArray(13)), pngChunk("IDAT", byteArrayOf(1)), pngChunk("IEND", ByteArray(0)))
        val apng = concat(
            pngSig,
            pngChunk("IHDR", ByteArray(13)),
            pngChunk("acTL", byteArrayOf(0, 0, 0, 2, 0, 0, 0, 0)),
            pngChunk("IDAT", byteArrayOf(1)),
            pngChunk("IEND", ByteArray(0)),
        )
        assertFalse(ImageMetadataStripper.isAnimatedContainer(staticPng))
        assertTrue(ImageMetadataStripper.isAnimatedContainer(apng))

        val staticWebp = buildWebp(webpChunk("VP8 ", byteArrayOf(1, 2, 3, 4)))
        val animFlagWebp = buildWebp(
            webpChunk("VP8X", ByteArray(10).apply { this[0] = 0x02 }),
            webpChunk("ANMF", byteArrayOf(1, 2, 3, 4)),
        )
        assertFalse(ImageMetadataStripper.isAnimatedContainer(staticWebp))
        assertTrue(ImageMetadataStripper.isAnimatedContainer(animFlagWebp))
    }

    @Test
    fun preservesOnlyCleanOrientationTagAcrossJpegLittleAndBigEndianPngAndWebp() {
        for (littleEndian in listOf(true, false)) {
            val tiffWithGpsAndCamera = buildTiffWithPrivacyTags(orientation = 6, littleEndian = littleEndian)
            val exifSegment = jpegSegment(0xE1, concat("Exif\u0000\u0000".toByteArray(Charsets.US_ASCII), tiffWithGpsAndCamera))
            val sosSegment = jpegSegment(0xDA, byteArrayOf(1, 1, 0, 0, 63, 0))
            val jpegInput = concat(
                byteArrayOf(0xFF.toByte(), 0xD8.toByte()),
                jpegSegment(0xFE, ByteArray(0)),
                exifSegment,
                jpegSegment(0xFE, ByteArray(0)),
                sosSegment,
                byteArrayOf(0x11, 0x22),
                byteArrayOf(0xFF.toByte(), 0xD9.toByte()),
            )
            val strippedJpeg = ImageMetadataStripper.strip(jpegInput) as MetadataStripResult.Stripped
            assertTrue(strippedJpeg.modified)
            val outText = String(strippedJpeg.bytes, Charsets.ISO_8859_1)
            assertFalse(outText.contains("SECRET_CAMERA_SERIAL"))
            val expectedCleanExif = jpegSegment(
                0xE1,
                concat(
                    "Exif\u0000\u0000".toByteArray(Charsets.US_ASCII),
                    ImageMetadataStripper.buildOrientationOnlyTiff(6),
                ),
            )
            val expectedJpeg = concat(
                byteArrayOf(0xFF.toByte(), 0xD8.toByte()),
                expectedCleanExif,
                sosSegment,
                byteArrayOf(0x11, 0x22),
                byteArrayOf(0xFF.toByte(), 0xD9.toByte()),
            )
            assertArrayEquals(expectedJpeg, strippedJpeg.bytes)
            val secondPassJpeg = ImageMetadataStripper.strip(strippedJpeg.bytes) as MetadataStripResult.Stripped
            assertFalse(secondPassJpeg.modified)
            assertSame(strippedJpeg.bytes, secondPassJpeg.bytes)
        }

        val normalOrientationJpeg = concat(
            byteArrayOf(0xFF.toByte(), 0xD8.toByte()),
            jpegSegment(
                0xE1,
                concat(
                    "Exif\u0000\u0000".toByteArray(Charsets.US_ASCII),
                    buildTiffWithPrivacyTags(orientation = 1, littleEndian = true),
                ),
            ),
            jpegSegment(0xDA, byteArrayOf(1, 1, 0, 0, 63, 0)),
            byteArrayOf(0x33),
            byteArrayOf(0xFF.toByte(), 0xD9.toByte()),
        )
        val strippedNormal = ImageMetadataStripper.strip(normalOrientationJpeg) as MetadataStripResult.Stripped
        assertFalse(String(strippedNormal.bytes, Charsets.ISO_8859_1).contains("Exif"))

        val pngSig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val pngInput = concat(
            pngSig,
            pngChunk("IHDR", ByteArray(13)),
            pngChunk("eXIf", buildTiffWithPrivacyTags(orientation = 8, littleEndian = true)),
            pngChunk("IDAT", byteArrayOf(10, 20)),
            pngChunk("IEND", ByteArray(0)),
        )
        val strippedPng = ImageMetadataStripper.strip(pngInput) as MetadataStripResult.Stripped
        assertTrue(strippedPng.modified)
        assertFalse(String(strippedPng.bytes, Charsets.ISO_8859_1).contains("SECRET_CAMERA_SERIAL"))
        val exifOffset = pngSig.size + 25
        val exifLen = ByteBuffer.wrap(strippedPng.bytes, exifOffset, 4).order(ByteOrder.BIG_ENDIAN).int
        assertEquals(26, exifLen)
        assertEquals("eXIf", String(strippedPng.bytes, exifOffset + 4, 4, Charsets.US_ASCII))
        val expectedCrc = CRC32().apply {
            update(strippedPng.bytes, exifOffset + 4, 4 + exifLen)
        }.value.toInt()
        val actualCrc = ByteBuffer.wrap(strippedPng.bytes, exifOffset + 8 + exifLen, 4).order(ByteOrder.BIG_ENDIAN).int
        assertEquals(expectedCrc, actualCrc)
        assertEquals(8, ImageMetadataStripper.readTiffOrientation(strippedPng.bytes, exifOffset + 8, exifLen))
        val secondPassPng = ImageMetadataStripper.strip(strippedPng.bytes) as MetadataStripResult.Stripped
        assertFalse(secondPassPng.modified)
        assertSame(strippedPng.bytes, secondPassPng.bytes)

        val webpInput = buildWebp(
            webpChunk("VP8X", ByteArray(10).apply { this[0] = 0x0C }),
            webpChunk("VP8 ", byteArrayOf(9, 8, 7, 6)),
            webpChunk("EXIF", buildTiffWithPrivacyTags(orientation = 3, littleEndian = false)),
            webpChunk("XMP ", "<xmp>gps</xmp>".toByteArray()),
        )
        val strippedWebp = ImageMetadataStripper.strip(webpInput) as MetadataStripResult.Stripped
        assertTrue(strippedWebp.modified)
        assertFalse(String(strippedWebp.bytes, Charsets.ISO_8859_1).contains("SECRET_CAMERA_SERIAL"))
        assertEquals(0x08, strippedWebp.bytes[20].toInt() and 0xFF)
        val secondPassWebp = ImageMetadataStripper.strip(strippedWebp.bytes) as MetadataStripResult.Stripped
        assertFalse(secondPassWebp.modified)
        assertSame(strippedWebp.bytes, secondPassWebp.bytes)
    }

    @Test
    fun stripsJpegExifXmpIptcComWhilePreservingIccAdobeAndProgressiveScans() {
        val jfifSegment = jpegSegment(0xE0, byteArrayOf('J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0))
        val exifSegment = jpegSegment(0xE1, "Exif\u0000\u0000GPS_LAT_39_9042".toByteArray())
        val xmpSegment = jpegSegment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<xmp/>".toByteArray())
        val iccSegment = jpegSegment(0xE2, "ICC_PROFILE\u0000\u0001\u0001profiledata".toByteArray())
        val nonIccApp2 = jpegSegment(0xE2, "MPF\u0000thumbnail".toByteArray())
        val iptcSegment = jpegSegment(0xED, "Photoshop 3.0\u0000iptc".toByteArray())
        val adobeSegment = jpegSegment(0xEE, "Adobe\u0000\u0064\u0000\u0000\u0000\u0000\u0001".toByteArray())
        val commentSegment = jpegSegment(0xFE, "camera_serial=12345".toByteArray())
        val dqtSegment = jpegSegment(0xDB, byteArrayOf(0, 1, 2, 3))
        val sosSegment1 = jpegSegment(0xDA, byteArrayOf(1, 1, 0, 0, 63, 0))
        val scan1Entropy = byteArrayOf(0x12, 0xFF.toByte(), 0x00, 0x34, 0xFF.toByte(), 0xD0.toByte(), 0x56)
        val sosSegment2 = jpegSegment(0xDA, byteArrayOf(1, 2, 0, 0, 63, 0))
        val scan2Entropy = byteArrayOf(0x78, 0x9A.toByte())

        val input = concat(
            byteArrayOf(0xFF.toByte(), 0xD8.toByte()),
            jfifSegment,
            exifSegment,
            xmpSegment,
            iccSegment,
            nonIccApp2,
            iptcSegment,
            adobeSegment,
            commentSegment,
            dqtSegment,
            sosSegment1,
            scan1Entropy,
            sosSegment2,
            scan2Entropy,
            byteArrayOf(0xFF.toByte(), 0xD9.toByte()),
            "trailing_motion_photo".toByteArray(),
        )
        val expected = concat(
            byteArrayOf(0xFF.toByte(), 0xD8.toByte()),
            jfifSegment,
            iccSegment,
            adobeSegment,
            dqtSegment,
            sosSegment1,
            scan1Entropy,
            sosSegment2,
            scan2Entropy,
            byteArrayOf(0xFF.toByte(), 0xD9.toByte()),
        )

        val result = ImageMetadataStripper.strip(input) as MetadataStripResult.Stripped
        assertEquals(DetectedImageFormat.JPEG, result.format)
        assertTrue(result.modified)
        assertArrayEquals(expected, result.bytes)

        val secondPass = ImageMetadataStripper.strip(result.bytes) as MetadataStripResult.Stripped
        assertFalse(secondPass.modified)
        assertArrayEquals(expected, secondPass.bytes)
    }

    @Test
    fun stripsPngMetadataChunksWhilePreservingColorAndAnimationChunks() {
        val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val ihdr = pngChunk("IHDR", ByteArray(13))
        val iccp = pngChunk("iCCP", byteArrayOf(1, 2, 3))
        val phys = pngChunk("pHYs", byteArrayOf(0, 0, 0, 1, 0, 0, 0, 1, 1))
        val actl = pngChunk("acTL", byteArrayOf(0, 0, 0, 2, 0, 0, 0, 0))
        val exif = pngChunk("eXIf", "GPS_DATA".toByteArray())
        val text = pngChunk("tEXt", "Author\u0000Secret".toByteArray())
        val ztxt = pngChunk("zTXt", "Comment\u0000\u0000zipped".toByteArray())
        val itxt = pngChunk("iTXt", "XML:com.adobe.xmp\u0000".toByteArray())
        val time = pngChunk("tIME", byteArrayOf(7, 0xEA.toByte(), 1, 1, 0, 0, 0))
        val idat = pngChunk("IDAT", byteArrayOf(10, 20, 30, 40))
        val iend = pngChunk("IEND", ByteArray(0))

        val input = concat(signature, ihdr, iccp, phys, actl, exif, text, ztxt, itxt, time, idat, iend)
        val expected = concat(signature, ihdr, iccp, phys, actl, idat, iend)

        val result = ImageMetadataStripper.strip(input) as MetadataStripResult.Stripped
        assertEquals(DetectedImageFormat.PNG, result.format)
        assertTrue(result.modified)
        assertArrayEquals(expected, result.bytes)

        val secondPass = ImageMetadataStripper.strip(result.bytes) as MetadataStripResult.Stripped
        assertFalse(secondPass.modified)
        assertArrayEquals(expected, secondPass.bytes)
    }

    @Test
    fun stripsWebpExifAndXmpAndClearsVp8xFlagsAndUpdatesRiffSize() {
        val vp8xPayload = ByteArray(10).apply {
            // ICCP (0x20) | ALPH (0x10) | EXIF (0x08) | XMP (0x04) = 0x3C
            this[0] = 0x3C.toByte()
        }
        val vp8x = webpChunk("VP8X", vp8xPayload)
        val iccp = webpChunk("ICCP", byteArrayOf(1, 2, 3))
        val vp8 = webpChunk("VP8 ", byteArrayOf(9, 8, 7, 6))
        val exif = webpChunk("EXIF", "ExifGPS".toByteArray())
        val xmp = webpChunk("XMP ", "<xmp>secret</xmp>".toByteArray())

        val input = buildWebp(vp8x, iccp, vp8, exif, xmp)
        val result = ImageMetadataStripper.strip(input) as MetadataStripResult.Stripped
        assertEquals(DetectedImageFormat.WEBP, result.format)
        assertTrue(result.modified)

        val expectedVp8xPayload = ByteArray(10).apply {
            // Only ICCP (0x20) | ALPH (0x10) = 0x30 remain
            this[0] = 0x30.toByte()
        }
        val expected = buildWebp(webpChunk("VP8X", expectedVp8xPayload), iccp, vp8)
        assertArrayEquals(expected, result.bytes)

        val secondPass = ImageMetadataStripper.strip(result.bytes) as MetadataStripResult.Stripped
        assertFalse(secondPass.modified)
        assertArrayEquals(expected, secondPass.bytes)
    }

    @Test
    fun webpRepairsFlagsAfterDiscardedChunksWithoutMutatingTheSource() {
        val vp8x = webpChunk("VP8X", ByteArray(10).apply { this[0] = 0x0C })
        val pixels = webpChunk("VP8L", byteArrayOf(1, 2, 3))
        val expected = buildWebp(webpChunk("VP8X", ByteArray(10)), pixels)
        for (prefix in listOf(ByteArray(0), webpChunk("XMP ", byteArrayOf(7)))) {
            val input = buildWebp(prefix, vp8x, pixels)
            val original = input.copyOf()
            val result = ImageMetadataStripper.strip(input) as MetadataStripResult.Stripped
            assertTrue(result.modified)
            assertArrayEquals(expected, result.bytes)
            assertArrayEquals(original, input)
        }
    }

    @Test
    fun failsClosedOnMalformedOrUnknownInputs() {
        assertTrue(ImageMetadataStripper.strip(ByteArray(0)) is MetadataStripResult.FallbackRequired)
        assertTrue(ImageMetadataStripper.strip("not an image".toByteArray()) is MetadataStripResult.FallbackRequired)
        assertTrue(ImageMetadataStripper.strip(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0x00, 0x50)) is MetadataStripResult.FallbackRequired)
    }

    private fun jpegSegment(marker: Int, payload: ByteArray): ByteArray {
        val length = payload.size + 2
        return ByteArrayOutputStream().apply {
            write(0xFF)
            write(marker)
            write((length shr 8) and 0xFF)
            write(length and 0xFF)
            write(payload)
        }.toByteArray()
    }

    private fun pngChunk(type: String, payload: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(payload.size)
            put(type.toByteArray(Charsets.US_ASCII))
        }.array()
        return concat(header, payload, ByteArray(4))
    }

    private fun webpChunk(fourcc: String, payload: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(fourcc.toByteArray(Charsets.US_ASCII))
            putInt(payload.size)
        }.array()
        val pad = if (payload.size % 2 == 1) byteArrayOf(0) else ByteArray(0)
        return concat(header, payload, pad)
    }

    private fun buildWebp(vararg chunks: ByteArray): ByteArray {
        val body = concat(*chunks)
        val riffHeader = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(4 + body.size)
            put("WEBP".toByteArray(Charsets.US_ASCII))
        }.array()
        return concat(riffHeader, body)
    }

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (array in arrays) {
            out.write(array)
        }
        return out.toByteArray()
    }

    private fun buildTiffWithPrivacyTags(orientation: Int, littleEndian: Boolean): ByteArray {
        val secretBytes = "SECRET_CAMERA_SERIAL\u0000".toByteArray(Charsets.US_ASCII)
        val order = if (littleEndian) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val ifdSize = 2 + 3 * 12 + 4
        val valueOffset = 8 + ifdSize
        return ByteBuffer.allocate(valueOffset + secretBytes.size).order(order).apply {
            if (littleEndian) {
                put('I'.code.toByte()); put('I'.code.toByte()); putShort(0x002A)
            } else {
                put('M'.code.toByte()); put('M'.code.toByte()); putShort(0x002A)
            }
            putInt(8)
            putShort(3)
            putShort(0x010F.toShort())
            putShort(2)
            putInt(secretBytes.size)
            putInt(valueOffset)
            putShort(0x0112.toShort())
            putShort(3)
            putInt(1)
            putShort(orientation.toShort())
            putShort(0)
            putShort(0x8825.toShort())
            putShort(4)
            putInt(1)
            putInt(0)
            putInt(0)
            put(secretBytes)
        }.array()
    }
}
