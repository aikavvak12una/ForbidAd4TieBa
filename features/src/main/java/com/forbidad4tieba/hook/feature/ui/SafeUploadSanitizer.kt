package com.forbidad4tieba.hook.feature.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.os.Build
import com.forbidad4tieba.hook.config.ModuleDataFiles
import com.forbidad4tieba.hook.contracts.ModuleDataPaths
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.ImageUploadSymbols
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

internal object SafeUploadSanitizer {
    private const val TAG = "SafeUploadSanitizer"
    private const val DEFAULT_MAX_ORIGIN_SIZE_BYTES = 20L * 1024L * 1024L
    private const val STAGED_FILE_TTL_MS = 10L * 60L * 1000L
    private val reencodeLock = Any()
    private val REENCODE_QUALITIES = intArrayOf(95, 90, 85, 80)
    private val SAMPLE_SIZES = intArrayOf(1, 2, 4, 8)
    private val SINGLE_SAMPLE_SIZE = intArrayOf(1)

    private val sequence = AtomicLong(0L)

    private fun resolveHostCacheDir(targets: ImageUploadSymbols): File? {
        val rawPath = runCatching { targets.fileHelperGetCacheDirMethod?.invoke(null) as? String }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (rawPath != null) {
            return File(rawPath)
        }
        val coreApp = runCatching { targets.coreAppGetInstMethod?.invoke(null) as? Context }.getOrNull()
        return coreApp?.cacheDir
    }

    fun resolveMaxOriginSize(targets: ImageUploadSymbols): Long {
        val hostLimit = runCatching {
            targets.processorMaxOriginSizeMethod?.invoke(null) as? Long
        }.getOrNull()
        return if (hostLimit != null && hostLimit > 0L) hostLimit else DEFAULT_MAX_ORIGIN_SIZE_BYTES
    }

    /** The input path means verified clean, a different path is a sanitized copy,
     * and null means no safe payload could be produced. */
    fun sanitizeForUpload(
        sourcePath: String,
        isGifHint: Boolean,
        targets: ImageUploadSymbols,
        isOriginal: Boolean = false,
    ): String? = try {
        sanitizeFile(File(sourcePath), isGifHint, targets, isOriginal)
    } catch (failure: Throwable) {
        XposedCompat.logW("[$TAG] sanitize failed: ${failure.javaClass.simpleName}")
        null
    }

    private fun sanitizeFile(
        source: File,
        isGifHint: Boolean,
        targets: ImageUploadSymbols,
        isOriginal: Boolean,
    ): String? {
        if (!source.isFile || source.length() <= 0L) return null
        val format = ImageMetadataStripper.detectFormat(readFileHeader(source, 16))
        val stagingDir = ModuleDataFiles.resolve(resolveHostCacheDir(targets) ?: return null, ModuleDataPaths.SAFE_UPLOAD_DIRECTORY)
        if (!stagingDir.mkdirs() && !stagingDir.isDirectory) return null
        val maxOriginSize = resolveMaxOriginSize(targets)
        val enforceMaxSize = isOriginal && source.length() <= maxOriginSize
        val output = nextStagedFile(stagingDir, format.fileExtension)
        var published = false
        try {
            when (ImageMetadataStripper.stripFile(source, output, format)) {
                ImageMetadataStripper.FileResult.CLEAN -> return source.path
                ImageMetadataStripper.FileResult.STAGED -> {
                    if (output.length() <= 0L || enforceMaxSize && output.length() > maxOriginSize) return null
                    pruneStagingDir(stagingDir, output)
                    published = true
                    return output.absolutePath
                }
                ImageMetadataStripper.FileResult.INVALID -> Unit
            }
        } finally {
            if (!published && output.exists()) output.delete()
        }
        // A broken container may conceal animation control records beyond any fixed header.
        if (isGifHint || (format != DetectedImageFormat.JPEG && format != DetectedImageFormat.UNKNOWN)) return null
        val reencoded = synchronized(reencodeLock) {
            reencodeCleanImage(
                sourcePath = source.path,
                detectedFormat = format,
                stagingDir = stagingDir,
                rotationDegree = if (format == DetectedImageFormat.JPEG) readOrientationDegree(source.path, targets) else 0,
                maxOriginSize = maxOriginSize,
                enforceMaxSize = enforceMaxSize,
                allowDownsample = !isOriginal,
            )
        } ?: return null
        pruneStagingDir(stagingDir, reencoded)
        return reencoded.absolutePath
    }

    private fun readOrientationDegree(sourcePath: String, targets: ImageUploadSymbols): Int {
        val raw = runCatching {
            targets.bitmapHelperReadPictureDegreeMethod?.invoke(null, sourcePath) as? Int
        }.getOrNull() ?: 0
        val normalized = ((raw % 360) + 360) % 360
        return if (normalized == 90 || normalized == 180 || normalized == 270) normalized else 0
    }

    private fun decodeStaticImage(path: String): Bitmap? {
        if (Build.VERSION.SDK_INT < 28) return null
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(path))) { decoder, info, _ ->
            // ImageDecoder applies orientation. Decline unknown or animated formats.
            require(!info.isAnimated && info.mimeType in setOf("image/heif", "image/avif", "image/bmp"))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun reencodeCleanImage(
        sourcePath: String,
        detectedFormat: DetectedImageFormat,
        stagingDir: File,
        rotationDegree: Int,
        maxOriginSize: Long,
        enforceMaxSize: Boolean,
        allowDownsample: Boolean,
    ): File? {
        val initialBitmap = if (detectedFormat == DetectedImageFormat.UNKNOWN) {
            decodeStaticImage(sourcePath) ?: return null
        } else {
            decodeWithOomRetry(sourcePath, allowDownsample) ?: return null
        }
        var decodedBitmap: Bitmap = initialBitmap
        var workingBitmap: Bitmap = initialBitmap
        try {
            if (rotationDegree != 0) {
                val matrix = Matrix().apply { postRotate(rotationDegree.toFloat()) }
                val rotated = try {
                    Bitmap.createBitmap(
                        workingBitmap,
                        0,
                        0,
                        workingBitmap.width,
                        workingBitmap.height,
                        matrix,
                        true,
                    )
                } catch (oom: OutOfMemoryError) {
                    XposedCompat.logW("[$TAG] OOM during rotation: ${oom.message}")
                    null
                }
                if (rotated == null) {
                    return null
                }
                if (rotated !== workingBitmap) {
                    workingBitmap.recycle()
                    workingBitmap = rotated
                    decodedBitmap = rotated
                }
            }

            val lowerPath = sourcePath.lowercase(Locale.ROOT)
            val sourceIsPng = detectedFormat == DetectedImageFormat.PNG || lowerPath.endsWith(".png")
            val sourceIsWebp = detectedFormat == DetectedImageFormat.WEBP || lowerPath.endsWith(".webp")
            val preserveAlpha = workingBitmap.hasAlpha() || sourceIsPng || sourceIsWebp

            if (preserveAlpha) {
                if (sourceIsPng || (!sourceIsWebp && workingBitmap.hasAlpha())) {
                    val pngFile = nextStagedFile(stagingDir, ".png")
                    val pngOk = compressBitmapToFile(workingBitmap, Bitmap.CompressFormat.PNG, 100, pngFile)
                    if (pngOk && (!enforceMaxSize || pngFile.length() <= maxOriginSize)) {
                        return pngFile
                    }
                    runCatching { pngFile.delete() }
                } else if (sourceIsWebp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val losslessWebp = nextStagedFile(stagingDir, ".webp")
                    val losslessOk = compressBitmapToFile(workingBitmap, Bitmap.CompressFormat.WEBP_LOSSLESS, 100, losslessWebp)
                    if (losslessOk && (!enforceMaxSize || losslessWebp.length() <= maxOriginSize)) {
                        return losslessWebp
                    }
                    runCatching { losslessWebp.delete() }
                }

                val webpFormat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                return compressAcrossQualities(
                    bitmap = workingBitmap,
                    format = webpFormat,
                    extension = ".webp",
                    stagingDir = stagingDir,
                    maxOriginSize = maxOriginSize,
                    enforceMaxSize = enforceMaxSize,
                )
            }

            return compressAcrossQualities(
                bitmap = workingBitmap,
                format = Bitmap.CompressFormat.JPEG,
                extension = ".jpg",
                stagingDir = stagingDir,
                maxOriginSize = maxOriginSize,
                enforceMaxSize = enforceMaxSize,
            )
        } catch (failure: Throwable) {
            XposedCompat.logW("[$TAG] fail-closed re-encode failed: ${failure.message}")
            return null
        } finally {
            runCatching { decodedBitmap.recycle() }
        }
    }

    private fun compressAcrossQualities(
        bitmap: Bitmap,
        format: Bitmap.CompressFormat,
        extension: String,
        stagingDir: File,
        maxOriginSize: Long,
        enforceMaxSize: Boolean,
    ): File? {
        val targetFile = nextStagedFile(stagingDir, extension)
        var lastValid = false
        for (quality in REENCODE_QUALITIES) {
            val compressed = compressBitmapToFile(bitmap, format, quality, targetFile)
            if (!compressed) {
                runCatching { targetFile.delete() }
                return null
            }
            lastValid = true
            if (targetFile.length() <= maxOriginSize) {
                return targetFile
            }
        }
        if (enforceMaxSize) {
            runCatching { targetFile.delete() }
            return null
        }
        return if (lastValid && targetFile.length() > 0L) targetFile else null
    }

    private fun compressBitmapToFile(
        bitmap: Bitmap,
        format: Bitmap.CompressFormat,
        quality: Int,
        targetFile: File,
    ): Boolean {
        val ok = runCatching {
            FileOutputStream(targetFile).use { output ->
                val encoded = bitmap.compress(format, quality, output)
                output.fd.sync()
                encoded
            }
        }.getOrDefault(false)
        return ok && targetFile.length() > 0L
    }

    private fun decodeWithOomRetry(sourcePath: String, allowDownsample: Boolean): Bitmap? {
        val sampleSizes = if (allowDownsample) SAMPLE_SIZES else SINGLE_SAMPLE_SIZE
        for (sampleSize in sampleSizes) {
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
            }
            try {
                val bitmap = BitmapFactory.decodeFile(sourcePath, options)
                if (bitmap != null) return bitmap
                return null
            } catch (_: OutOfMemoryError) {
                continue
            }
        }
        return null
    }

    internal fun readFileHeader(file: File, maxBytes: Int): ByteArray {
        if (!file.isFile || maxBytes <= 0) return ByteArray(0)
        return runCatching {
            FileInputStream(file).use { input ->
                val buffer = ByteArray(minOf(file.length().coerceAtMost(maxBytes.toLong()).toInt(), maxBytes))
                var total = 0
                while (total < buffer.size) {
                    val read = input.read(buffer, total, buffer.size - total)
                    if (read <= 0) break
                    total += read
                }
                if (total == buffer.size) buffer else buffer.copyOf(total)
            }
        }.getOrDefault(ByteArray(0))
    }

    private fun nextStagedFile(stagingDir: File, extension: String): File {
        val id = sequence.incrementAndGet()
        return File(stagingDir, "safe_${System.currentTimeMillis()}_${id}$extension")
    }

    internal fun pruneExpired(cacheDir: File, externalFilesDir: File?) {
        pruneStagingDir(cacheDir, relative = ModuleDataPaths.SAFE_UPLOAD_DIRECTORY)
        if (externalFilesDir != null) pruneStagingDir(externalFilesDir, relative = ModuleDataPaths.HOST_UPLOAD_DIRECTORY)
    }

    private fun pruneStagingDir(root: File, keepFile: File? = null, relative: String? = null) {
        runCatching {
            val stagingDir = if (relative == null) root else ModuleDataFiles.resolve(root, relative)
            val files = stagingDir.listFiles() ?: return
            val now = System.currentTimeMillis()
            for (file in files) {
                if (file != keepFile && file.name.startsWith("safe_") && file.isFile &&
                    now - file.lastModified() > STAGED_FILE_TTL_MS
                ) file.delete()
            }
        }.onFailure { XposedCompat.logW("[$TAG] staging cleanup failed: ${it.javaClass.simpleName}") }
    }
}
