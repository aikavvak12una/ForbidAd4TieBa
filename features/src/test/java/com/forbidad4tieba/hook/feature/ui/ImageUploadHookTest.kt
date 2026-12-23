package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.InstallState
import com.forbidad4tieba.hook.config.ModuleDataFiles
import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.contracts.ModuleDataPaths
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.symbol.model.ImageUploadSymbols
import com.forbidad4tieba.hook.testing.setTestSettings
import com.forbidad4tieba.hook.testing.withHookRuntime
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImageUploadHookTest {
    @get:Rule
    val temp = TemporaryFolder()

    class FakeImageFileInfo(
        private val path: String?,
        private val type: Int,
        private val gif: Boolean = false,
    ) {
        fun getFilePath(): String? = path
        fun getImageType(): Int = type
        fun isGif(): Boolean = gif
    }

    @Test
    fun lateAnimationControlSurvivesLargeFileSanitizationWithoutBitmapDecoding() {
        val file = temp.newFile("large.png")
        FakeUploadEnv.cacheDirPath = temp.newFolder("large-cache").path
        val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val header = signature + pngChunk("IHDR", ByteArray(13))
        val pixels = pngChunk("acTL", byteArrayOf(0, 0, 0, 2, 0, 0, 0, 0)) +
            pngChunk("IDAT", ByteArray(65537) { 1 }) + pngChunk("fdAT", ByteArray(5)) + pngChunk("IEND", ByteArray(0))
        java.io.RandomAccessFile(file, "rw").use { out ->
            out.write(header)
            val size = 65 * 1024 * 1024
            out.writeInt(size)
            out.writeBytes("tEXt")
            out.seek(out.filePointer + size + 4)
            out.write(pixels)
        }
        val clean = SafeUploadSanitizer.sanitizeForUpload(file.path, false, buildSymbols(), isOriginal = true)
        assertTrue((header + pixels).contentEquals(File(requireNotNull(clean)).readBytes()))
        assertTrue(file.length() > 64L * 1024 * 1024)
    }

    class FakeUploadResult(
        @JvmField var error_code: Int = 0,
        @JvmField var picInfo: Any? = null,
    )

    object FakeUploadEnv {
        fun process(data: Any?, image: FakeImageFileInfo, original: Boolean) = image.getFilePath()
        fun serial(image: FakeImageFileInfo, original: Boolean, resize: Boolean) = FakeUploadResult()
        fun upload(path: String?, bytes: ByteArray?, original: Boolean, resize: Boolean, index: Int, count: Int) = FakeUploadResult()

        @JvmStatic
        var maxOriginSizeBytes: Long = 1024L

        @JvmStatic
        var cacheDirPath: String? = null

        @JvmStatic
        fun maxOriginSize(): Long = maxOriginSizeBytes

        @JvmStatic
        fun getCacheDir(): String? = cacheDirPath

        @JvmStatic
        fun readPictureDegree(path: String): Int = if (path.isNotEmpty()) 90 else 0
    }

    @Test
    fun shouldForceOriginalRejectsEmotionMissingAndOversizedGifWebpWhileAllowingCompressiblePhotos() {
        FakeUploadEnv.maxOriginSizeBytes = 100L
        val smallJpeg = temp.newFile("photo.jpg").apply { writeBytes(ByteArray(500) { 1 }) }
        val smallWebp = temp.newFile("small.webp").apply { writeBytes(ByteArray(80) { 2 }) }
        val hugeWebp = temp.newFile("huge.webp").apply { writeBytes(ByteArray(250) { 3 }) }
        val hugeGif = temp.newFile("huge.gif").apply { writeBytes("GIF89a".toByteArray() + ByteArray(250)) }
        val emptyFile = temp.newFile("empty.jpg")
        val targets = buildSymbols()

        assertTrue(ImageUploadHook.shouldForceOriginal(FakeImageFileInfo(smallJpeg.absolutePath, type = 0), targets))
        assertFalse(ImageUploadHook.shouldForceOriginal(FakeImageFileInfo(smallJpeg.absolutePath, type = 1), targets))
        assertFalse(ImageUploadHook.shouldForceOriginal(FakeImageFileInfo(emptyFile.absolutePath, type = 0), targets))
        assertFalse(ImageUploadHook.shouldForceOriginal(FakeImageFileInfo(File(temp.root, "missing.jpg").absolutePath, type = 0), targets))
        assertTrue(ImageUploadHook.shouldForceOriginal(FakeImageFileInfo(smallWebp.absolutePath, type = 0), targets))
        assertFalse(ImageUploadHook.shouldForceOriginal(FakeImageFileInfo(hugeWebp.absolutePath, type = 0), targets))
        assertFalse(ImageUploadHook.shouldForceOriginal(FakeImageFileInfo(hugeGif.absolutePath, type = 0, gif = true), targets))
    }

    @Test
    fun proceedWithForcedOriginalFallsBackOnlyOnLocalFileErrorWithoutPicInfo() {
        val targets = buildSymbols()
        var defaultCalls = 0
        val defaultSuccess = FakeUploadResult(error_code = 0, picInfo = Any())

        val fallbackResult = ImageUploadHook.proceedWithForcedOriginalAndFallback(
            source = "unit",
            targets = targets,
            proceedForced = { FakeUploadResult(error_code = -1, picInfo = null) },
            proceedDefault = {
                defaultCalls++
                defaultSuccess
            },
        )
        assertSame(defaultSuccess, fallbackResult)
        assertEquals(1, defaultCalls)

        val networkFailure = FakeUploadResult(error_code = -2, picInfo = null)
        val nonLocalResult = ImageUploadHook.proceedWithForcedOriginalAndFallback(
            source = "unit",
            targets = targets,
            proceedForced = { networkFailure },
            proceedDefault = {
                defaultCalls++
                defaultSuccess
            },
        )
        assertSame(networkFailure, nonLocalResult)
        assertEquals(1, defaultCalls)

        val withPicInfo = FakeUploadResult(error_code = -1, picInfo = Any())
        val uploadedResult = ImageUploadHook.proceedWithForcedOriginalAndFallback(
            source = "unit",
            targets = targets,
            proceedForced = { withPicInfo },
            proceedDefault = {
                defaultCalls++
                defaultSuccess
            },
        )
        assertFalse(ImageUploadHook.isLocalOriginalFileError(withPicInfo, targets.copy(uploadResultPicInfoField = null)))
        assertFalse(ImageUploadHook.isLocalOriginalFileError(withPicInfo, targets.copy(
            uploadResultPicInfoField = java.awt.Point::class.java.getField("x"),
        )))
        assertSame(withPicInfo, uploadedResult)
        assertEquals(1, defaultCalls)
    }

    @Test
    fun safeUploadSanitizerStripsRotatedCameraPhotoLosslesslyAndProtectsAnimatedContainerFallback() {
        val cacheDir = temp.newFolder("host_cache")
        FakeUploadEnv.cacheDirPath = cacheDir.absolutePath
        FakeUploadEnv.maxOriginSizeBytes = 10L * 1024L * 1024L
        val targets = buildSymbols()

        val rotatedJpeg = temp.newFile("camera_rotated.jpg").apply {
            writeBytes(buildRotatedJpegWithSecretExif())
        }
        val sanitizedPath = SafeUploadSanitizer.sanitizeForUpload(
            sourcePath = rotatedJpeg.absolutePath,
            isGifHint = false,
            targets = targets,
            isOriginal = true,
        )
        assertNotEquals(rotatedJpeg.absolutePath, sanitizedPath)
        val sanitizedBytes = File(requireNotNull(sanitizedPath)).readBytes()
        assertFalse(String(sanitizedBytes, Charsets.ISO_8859_1).contains("SECRET_GPS_COORD"))
        val secondStrip = ImageMetadataStripper.strip(sanitizedBytes) as MetadataStripResult.Stripped
        assertFalse(secondStrip.modified)

        val truncatedApng = temp.newFile("anim.png").apply {
            val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            val ihdr = pngChunk("IHDR", ByteArray(13))
            val actl = pngChunk("acTL", byteArrayOf(0, 0, 0, 3, 0, 0, 0, 0))
            writeBytes(sig + ihdr + actl)
        }
        val animResult = SafeUploadSanitizer.sanitizeForUpload(
            sourcePath = truncatedApng.absolutePath,
            isGifHint = false,
            targets = targets,
            isOriginal = true,
        )
        assertEquals(null, animResult)

        FakeUploadEnv.cacheDirPath = null
        assertEquals(
            null,
            SafeUploadSanitizer.sanitizeForUpload(rotatedJpeg.absolutePath, false, targets, isOriginal = true),
        )
    }

    @Test
    fun moduleResetDeletesStagedUploadsInBothCacheLocationsAndKeepsTheSource() {
        val source = temp.newFile("camera.jpg").apply { writeBytes(buildRotatedJpegWithSecretExif()) }
        val roots = ModuleDataPaths.Area.entries.associateWith { temp.newFolder(it.name) }
        val external = roots.getValue(ModuleDataPaths.Area.EXTERNAL_FILES)
        val staged = listOf(roots.getValue(ModuleDataPaths.Area.CACHE), File(external, "tieba")).map { cache ->
            FakeUploadEnv.cacheDirPath = cache.path
            File(checkNotNull(SafeUploadSanitizer.sanitizeForUpload(source.path, false, buildSymbols())))
        }
        FakeUploadEnv.cacheDirPath = null
        val other = File(external, "tieba/keep.jpg").apply { writeText("host") }
        assertTrue(staged.all { it.isFile && it != source })
        val expired = staged.map { it.copyTo(File(it.parentFile, "safe_previous.jpg")) }
        expired.forEach { assertTrue(it.setLastModified(System.currentTimeMillis() - 660_000L)) }
        SafeUploadSanitizer.pruneExpired(roots.getValue(ModuleDataPaths.Area.CACHE), external)
        assertTrue(expired.none { it.exists() })
        assertTrue(staged.all { it.exists() })
        for (entry in ModuleDataPaths.files) ModuleDataFiles.delete(roots.getValue(entry.area), entry.relativePath)
        assertTrue(staged.none { it.exists() })
        assertTrue(source.readBytes().contentEquals(buildRotatedJpegWithSecretExif()))
        assertEquals("host", other.readText())
    }

    @Test
    fun sameSizeReplacementWithSameTimestampStillNeedsPrivacyCheck() {
        FakeUploadEnv.cacheDirPath = temp.newFolder("replacement-cache").absolutePath
        val targets = buildSymbols()
        val source = temp.newFile("replacement.jpg")
        val photo = buildRotatedJpegWithSecretExif()
        val clean = (ImageMetadataStripper.strip(photo) as MetadataStripResult.Stripped).bytes
        // Pad the scan with harmless pixel bytes before EOI to keep the exact file size.
        source.writeBytes(clean.copyOf(clean.size - 2) + ByteArray(photo.size - clean.size) + clean.takeLast(2).toByteArray())
        val timestamp = source.lastModified()
        val path = source.absolutePath
        assertEquals(path, SafeUploadSanitizer.sanitizeForUpload(path, false, targets))
        source.writeBytes(photo)
        assertTrue(source.setLastModified(timestamp))
        val staged = SafeUploadSanitizer.sanitizeForUpload(path, false, targets)
        assertNotEquals(path, staged)
        assertFalse(File(requireNotNull(staged)).readText(Charsets.ISO_8859_1).contains("SECRET_GPS_COORD"))
    }

    @Test
    fun finalPayloadIsRecheckedAfterStorageRecoversAndByteUploadsAreProtected() {
        val photo = buildRotatedJpegWithSecretExif()
        val file = temp.newFile("camera.jpg").apply { writeBytes(photo) }
        val targets = buildSymbols()
        val args = arrayOf<Any?>(file.path, null, true, false, 0, 0)
        FakeUploadEnv.cacheDirPath = null
        assertFalse(ImageUploadHook.prepareSafePayload(args, targets))
        FakeUploadEnv.cacheDirPath = temp.newFolder("recovered").path
        assertTrue(ImageUploadHook.prepareSafePayload(args, targets))
        val staged = File(args[0] as String).readBytes()
        assertFalse(String(staged, Charsets.ISO_8859_1).contains("SECRET_GPS_COORD"))
        assertTrue(file.readBytes().contentEquals(photo))
        args[0] = null
        args[1] = photo
        assertTrue(ImageUploadHook.prepareSafePayload(args, targets))
        assertTrue(staged.contentEquals(args[1] as ByteArray))
        args[1] = "GIF89a".toByteArray()
        assertFalse(ImageUploadHook.prepareSafePayload(args, targets))
    }

    private fun uploadTargets() = buildSymbols().copy(
        processorProcessMethod = FakeUploadEnv::class.java.declaredMethods.single { it.name == "process" },
        uploaderUploadFileOrByteMethod = FakeUploadEnv::class.java.declaredMethods.single { it.name == "upload" },
        uploaderUploadInBackground3Method = FakeUploadEnv::class.java.declaredMethods.single { it.name == "serial" },
    )

    @Test fun safetyInstallationFailureNeverLeavesOriginalForcingBehind() = withHookRuntime { api ->
        val targets = uploadTargets()
        val settings = SettingsSnapshot.bootstrap().copy(
            isImageMediaEnabled = true,
            isSafeUploadStripMetadataEnabled = true,
            isPreferOriginalUploadEnabled = true,
        )
        setTestSettings(settings)
        fun install() = RuntimeHooks.measure("ImageUploadHook") { ImageUploadHook.hook(targets) }
        val upload = checkNotNull(targets.uploaderUploadFileOrByteMethod)
        val process = checkNotNull(targets.processorProcessMethod)
        for (entry in listOf(upload, process)) {
            api.failInstall.add(entry)
            val outcome = install()
            assertEquals(if (entry == upload) InstallState.FAILED else InstallState.ROLLED_BACK, outcome.state)
            assertEquals(0, outcome.installedCount)
            assertTrue(api.callbacks.isEmpty())
            api.failInstall.clear()
        }
        assertEquals(InstallState.INSTALLED, install().state)
        assertTrue(checkNotNull(targets.uploaderUploadInBackground3Method) in api.callbacks)
        assertEquals(InstallState.ALREADY_INSTALLED, install().state)
    }

    @Test fun failedProtectionRollbackIsInertAndRetriedBeforeForcingOriginals() = withHookRuntime { api ->
        val targets = uploadTargets()
        val guard = checkNotNull(targets.uploaderUploadFileOrByteMethod)
        val processor = checkNotNull(targets.processorProcessMethod)
        setTestSettings(SettingsSnapshot.bootstrap().copy(
            isImageMediaEnabled = true, isSafeUploadStripMetadataEnabled = true, isPreferOriginalUploadEnabled = true,
        ))
        fun install() = RuntimeHooks.measure("ImageUploadHook") { ImageUploadHook.hook(targets) }
        api.failInstall.add(processor)
        api.failUnhook.add(guard)
        try {
            assertEquals(InstallState.ROLLBACK_FAILED, install().state)
            assertEquals(setOf(guard), api.callbacks.keys)
            val chain = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java)) { _, call, _ ->
                check(call.name == "proceed" && call.parameterCount == 0)
                "host"
            } as XposedInterface.Chain
            assertEquals("host", api.callbacks.getValue(guard).intercept(chain))
        } finally {
            api.failUnhook.clear()
            api.failInstall.clear()
        }
        assertEquals(InstallState.INSTALLED, install().state)
        assertTrue(api.callbacks.keys.containsAll(listOf(guard, processor, targets.uploaderUploadInBackground3Method!!)))
    }

    @Test fun onlyAnExplicitOriginalOnlyChoiceCanInstallWithoutProtectionTargets() = withHookRuntime { api ->
        val targets = uploadTargets().copy(processorProcessMethod = null)
        val settings = SettingsSnapshot.bootstrap().copy(isImageMediaEnabled = true, isPreferOriginalUploadEnabled = true)
        fun install() = RuntimeHooks.measure("ImageUploadHook") { ImageUploadHook.hook(targets) }
        setTestSettings(settings.copy(isSafeUploadStripMetadataEnabled = true))
        assertEquals(InstallState.FAILED, install().state)
        assertTrue(api.callbacks.isEmpty())
        setTestSettings(settings)
        assertEquals(InstallState.INSTALLED, install().state)
        assertEquals(listOf("serial"), api.callbacks.keys.map { it.name })
    }

    @Test
    fun installedHooksProtectParallelAndSerialUploadsIndependentlyOfForceOriginal() = withHookRuntime { api ->
        val file = temp.newFile("camera-private.jpg").apply { writeBytes(buildRotatedJpegWithSecretExif()) }
        val cache = temp.newFolder("worker-cache").path
        val targets = uploadTargets()
        val process = checkNotNull(targets.processorProcessMethod)
        val upload = checkNotNull(targets.uploaderUploadFileOrByteMethod)
        val serial = checkNotNull(targets.uploaderUploadInBackground3Method)
        fun invoke(method: Method, args: List<Any?>, proceed: (List<*>) -> Any?): Any? {
            val chain = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java)) { _, call, parameters ->
                when (call.name) {
                    "getArgs" -> args
                    "proceed" -> proceed((parameters?.firstOrNull() as? Array<*>)?.toList() ?: args)
                    else -> error(call.name)
                }
            } as XposedInterface.Chain
            return requireNotNull(api.callbacks[method]).intercept(chain)
        }
        val image = FakeImageFileInfo(file.path, 0)
        fun processed() = invoke(process, listOf(null, image, true)) { file.path } as String
        fun send(path: String) = invoke(upload, listOf(path, null, true, false, 0, 0)) { it.take(2) }
        try {
            setTestSettings(SettingsSnapshot.bootstrap().copy(
                isImageMediaEnabled = true,
                isSafeUploadStripMetadataEnabled = true,
                isPreferOriginalUploadEnabled = false,
            ))
            val outcome = RuntimeHooks.measure("ImageUploadHook") { ImageUploadHook.hook(targets) }
            assertEquals(InstallState.INSTALLED, outcome.state)
            FakeUploadEnv.cacheDirPath = null
            assertEquals("", processed())
            assertEquals(listOf(null, null), send(file.path))
            val payload = invoke(serial, listOf(image, false, false)) {
                val result = processed()
                FakeUploadEnv.cacheDirPath = cache
                send(result)
            } as List<*>
            val serialFile = File(payload[0] as String)
            assertFalse(serialFile.readText(Charsets.ISO_8859_1).contains("SECRET_GPS_COORD"))
            assertTrue(serialFile.readBytes().contentEquals(File(processed()).readBytes()))
            setTestSettings(SettingsSnapshot.bootstrap())
            assertEquals(file.path, processed())
            assertEquals(listOf(file.path, null), send(file.path))
        } finally {
            FakeUploadEnv.cacheDirPath = null
        }
    }

    private fun buildSymbols(): ImageUploadSymbols {
        return ImageUploadSymbols(
            uploaderUploadInBackgroundMethod = null,
            uploaderUploadFileOrByteMethod = null,
            imageFileInfoGetFilePathMethod = FakeImageFileInfo::class.java.getMethod("getFilePath"),
            imageFileInfoGetImageTypeMethod = FakeImageFileInfo::class.java.getMethod("getImageType"),
            imageFileInfoIsGifMethod = FakeImageFileInfo::class.java.getMethod("isGif"),
            fileHelperGetCacheDirMethod = FakeUploadEnv::class.java.getMethod("getCacheDir"),
            coreAppGetInstMethod = null,
            bitmapHelperReadPictureDegreeMethod = FakeUploadEnv::class.java.getMethod("readPictureDegree", String::class.java),
            processorProcessMethod = null,
            processorMaxOriginSizeMethod = FakeUploadEnv::class.java.getMethod("maxOriginSize"),
            parallelWorkerUploadMethod = null,
            uploadResultErrorCodeField = FakeUploadResult::class.java.getField("error_code"),
            uploadResultPicInfoField = FakeUploadResult::class.java.getField("picInfo"),
            interErrorFileErrorCode = -1,
        )
    }

    private fun buildRotatedJpegWithSecretExif(): ByteArray {
        val secret = "SECRET_GPS_COORD\u0000".toByteArray(Charsets.US_ASCII)
        val ifdSize = 2 + 2 * 12 + 4
        val valOffset = 8 + ifdSize
        val tiff = ByteBuffer.allocate(valOffset + secret.size).order(ByteOrder.BIG_ENDIAN).apply {
            put('M'.code.toByte()); put('M'.code.toByte()); putShort(0x002A)
            putInt(8)
            putShort(2)
            putShort(0x010E.toShort()); putShort(2); putInt(secret.size); putInt(valOffset)
            putShort(0x0112.toShort()); putShort(3); putInt(1); putShort(6); putShort(0)
            putInt(0)
            put(secret)
        }.array()
        val app1Payload = "Exif\u0000\u0000".toByteArray(Charsets.US_ASCII) + tiff
        val sosPayload = byteArrayOf(1, 1, 0, 0, 63, 0)
        return ByteArrayOutputStream().apply {
            write(0xFF); write(0xD8)
            write(0xFF); write(0xE1)
            write(((app1Payload.size + 2) shr 8) and 0xFF); write((app1Payload.size + 2) and 0xFF)
            write(app1Payload)
            write(0xFF); write(0xDA)
            write(((sosPayload.size + 2) shr 8) and 0xFF); write((sosPayload.size + 2) and 0xFF)
            write(sosPayload)
            write(byteArrayOf(0x2A, 0x3B))
            write(0xFF); write(0xD9)
        }.toByteArray()
    }

    private fun pngChunk(type: String, payload: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(payload.size)
            put(type.toByteArray(Charsets.US_ASCII))
        }.array()
        return header + payload + ByteArray(4)
    }
}
