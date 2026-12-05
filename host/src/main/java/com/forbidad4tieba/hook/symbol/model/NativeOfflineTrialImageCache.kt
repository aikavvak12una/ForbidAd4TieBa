package com.forbidad4tieba.hook.symbol.model

import android.net.Uri
import java.io.File
import java.io.InputStream
import java.lang.reflect.Method
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Modifier
import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException

class NativeOfflineTrialImageCache private constructor(
    private val original: OriginalPictureCache?,
    private val fresco: FrescoDiskCache?,
    private val large: LargeImageCache?,
    private val legacyAvatar: LegacyAvatarCache?,
) {
    internal data class SourceStatus(
        val name: String,
        val available: Boolean,
        val failure: String? = null,
    )

    internal data class RestoreResult(
        val cache: NativeOfflineTrialImageCache?,
        val sources: List<SourceStatus>,
    )

    fun openPreview(url: String, limit: Long): InputStream? =
        runCatching { fresco?.open(url, limit) }.getOrNull()
            ?: runCatching { large?.open(url, limit) }.getOrNull()

    fun openLegacyAvatar(cacheDir: File, source: String, resourceType: Int, limit: Long): InputStream? =
        runCatching { legacyAvatar?.open(cacheDir, source, resourceType, limit) }.getOrNull()

    fun openLegacyImage(cacheDir: File, source: String, resourceType: Int, limit: Long): InputStream? =
        runCatching { legacyAvatar?.openDisk(cacheDir, source, resourceType, limit) }.getOrNull()

    fun openDownloadedOriginal(
        cacheDir: File,
        url: String,
        displayAliases: List<String>,
        limit: Long,
    ): InputStream? = runCatching { original?.open(cacheDir, url, displayAliases, limit) }.getOrNull()

    fun openOriginalEntry(
        cacheDir: File,
        directory: String,
        md5: String,
        limit: Long,
        expectedSize: Long? = null,
    ): InputStream? {
        val candidate = originalPictureFile(cacheDir, directory, md5) ?: return null
        return candidate.takeIf { isEligibleCachedFile(it, limit) }
            ?.takeIf { expectedSize == null || expectedSize <= 0L || it.length() == expectedSize }
            ?.inputStream()
    }

    private class OriginalPictureCache(loader: ClassLoader) {
        private val md5 = loader.loadClass("com.baidu.tbadk.core.util.TbMd5")
            .checkedMethod("getNameMd5FromUrl", String::class.java, String::class.java, isStatic = true)
        private val storage = loader.loadClass("com.baidu.tbadk.core.util.StorageFile")
        private val instance = storage.checkedMethod("getInstance", storage, isStatic = true)
        private val relativeDirectory = storage.checkedMethod("getDirectoryName", String::class.java, String::class.java)
        fun open(root: File, url: String, displayAliases: List<String>, limit: Long): InputStream? {
            val key = (md5.invoke(null, url) as? String)?.takeIf(originalCacheKey::matches) ?: return null
            if (displayAliases.any { it != url && md5.invoke(null, it) == key }) return null
            val directory = relativeDirectory.invoke(instance.invoke(null), key) as? String ?: return null
            val candidate = originalPictureFile(root, directory, key) ?: return null
            return candidate.takeIf { isEligibleCachedFile(it, limit) }?.inputStream()
        }
    }

    private class FrescoDiskCache(loader: ClassLoader) {
        private val factory = loader.loadClass("com.facebook.imagepipeline.core.ImagePipelineFactory")
        private val pipeline = loader.loadClass("com.facebook.imagepipeline.core.ImagePipeline")
        private val request = loader.loadClass("com.facebook.imagepipeline.request.ImageRequest")
        private val cacheKey = loader.loadClass("com.facebook.cache.common.CacheKey")
        private val keyFactory = loader.loadClass("com.facebook.imagepipeline.cache.CacheKeyFactory")
        private val fileCache = loader.loadClass("com.facebook.cache.disk.FileCache")
        private val resource = loader.loadClass("com.facebook.binaryresource.BinaryResource")
        private val instance = factory.checkedMethod("getInstance", factory, isStatic = true)
        private val imagePipeline = factory.checkedMethod("getImagePipeline", pipeline)
        private val mainCache = factory.checkedMethod("getMainFileCache", fileCache)
        private val smallCache = factory.checkedMethod("getSmallImageFileCache", fileCache)
        private val cacheKeyFactory = pipeline.checkedMethod("getCacheKeyFactory", keyFactory)
        private val fromUri = request.checkedMethod("fromUri", request, Uri::class.java, isStatic = true)
        private val encodedCacheKey = keyFactory.checkedMethod("getEncodedCacheKey", cacheKey, request, Any::class.java)
        private val getResource = fileCache.checkedMethod("getResource", resource, cacheKey)
        private val readSize = resource.checkedMethod("size", Long::class.javaPrimitiveType!!)
        private val openStream = resource.checkedMethod("openStream", InputStream::class.java)
        fun open(url: String, limit: Long): InputStream? {
            val owner = instance.invoke(null) ?: return null
            val cacheKeys = cacheKeyFactory.invoke(imagePipeline.invoke(owner)) ?: return null
            val requested = encodedCacheKey.invoke(cacheKeys, fromUri.invoke(null, Uri.parse(url)), null) ?: return null
            for (cache in listOf(mainCache, smallCache)) {
                val file = try {
                    getResource.invoke(cache.invoke(owner), requested)
                } catch (failure: InvocationTargetException) {
                    val cause = failure.cause
                    if (cause is NullPointerException && cause.message ==
                        "delegate.getResource(resourceId, debugInfo) must not be null") null else throw failure
                } ?: continue
                val size = readSize.invoke(file) as? Long ?: continue
                if (size in 1..limit) return openStream.invoke(file) as? InputStream
            }
            return null
        }
    }

    private class LargeImageCache(loader: ClassLoader) {
        private val owner = loader.loadClass("com.baidu.tbadk.core.util.resourceLoaderProc.BigImageLoaderProc")
        private val file = owner.checkedMethod("getFileInfo", File::class.java, String::class.java, isStatic = true)

        fun open(url: String, limit: Long): InputStream? {
            val cached = file.invoke(null, url) as? File ?: return null
            return cached.takeIf { isEligibleCachedFile(it, limit) }?.inputStream()
        }
    }

    private class LegacyAvatarCache(loader: ClassLoader) {
        private val resourceLoader = loader.loadClass("com.baidu.adp.lib.resourceLoader.BdResourceLoader")
        private val diskOperation = loader.loadClass("com.baidu.adp.lib.Disk.ops.DiskFileOperate")
        private val action = loader.loadClass("${diskOperation.name}\$Action")
        private val info = requireNotNull(action.enumConstants).single { (it as Enum<*>).name == "INFO" }
        private val operationType = loader.loadClass("${diskOperation.name}\$OperateType")
        private val trySuccess = requireNotNull(operationType.enumConstants).single { (it as Enum<*>).name == "TRY_SUCCESS" }
        private val instance = resourceLoader.checkedMethod("getInstance", resourceLoader, isStatic = true)
        private val cacheKey = resourceLoader.checkedMethod("genCacheKey", String::class.java, String::class.java, Int::class.javaPrimitiveType!!)
        private val md5 = loader.loadClass("com.baidu.tbadk.core.util.TbMd5")
            .checkedMethod("getNameMd5FromUrl", String::class.java, String::class.java, isStatic = true)
        private val newOperation = diskOperation.getConstructor(String::class.java, String::class.java, action)
        private val setType = diskOperation.checkedMethod("setOperateType", Void.TYPE, operationType)
        private val subFolder = diskOperation.checkedMethod("setSubFolder", Void.TYPE, Boolean::class.javaPrimitiveType!!)
        private val savedCache = diskOperation.checkedMethod("setSavedCache", Void.TYPE, Boolean::class.javaPrimitiveType!!)
        private val sdCard = diskOperation.checkedMethod("setSdCard", Void.TYPE, Boolean::class.javaPrimitiveType!!)
        private val formatData = diskOperation.checkedMethod("setIsFormatData", Void.TYPE, Boolean::class.javaPrimitiveType!!)
        private val call = diskOperation.checkedMethod("call", Boolean::class.javaPrimitiveType!!)
        private val fileInfo = diskOperation.checkedMethod("getFileInfo", File::class.java)
        private val memory = resourceLoader.checkedMethod("loadResourceFromMemery", Any::class.java,
            String::class.java, Int::class.javaPrimitiveType!!, Array<Any>::class.java)
        private val bdImage = loader.loadClass("com.baidu.adp.widget.ImageView.BdImage")
        private val bitmap = bdImage.getField("image").apply {
            require(type == Bitmap::class.java && !Modifier.isStatic(modifiers))
        }

        fun open(cacheDir: File, source: String, resourceType: Int, limit: Long): InputStream? =
            openDisk(cacheDir, source, resourceType, limit) ?: openMemory(source, resourceType, limit)

        fun openDisk(cacheDir: File, source: String, resourceType: Int, limit: Long): InputStream? {
            val key = cacheKey.invoke(instance.invoke(null), source, resourceType) as? String ?: return null
            val name = (md5.invoke(null, key) as? String)?.takeIf(CACHE_NAME::matches) ?: return null
            val lookup = newOperation.newInstance("images", name, info)
            setType.invoke(lookup, trySuccess)
            subFolder.invoke(lookup, true)
            savedCache.invoke(lookup, true)
            sdCard.invoke(lookup, false)
            formatData.invoke(lookup, false)
            if (call.invoke(lookup) != true) return null
            val result = (fileInfo.invoke(lookup) as? File)?.canonicalFile ?: return null
            val directory = File(cacheDir.canonicalFile, "images")
            if (result.name != name || result.parentFile?.parentFile != directory) return null
            return openLegacyAvatarPayload(result, limit, System.currentTimeMillis())
        }

        private fun openMemory(source: String, resourceType: Int, limit: Long): InputStream? {
            val cached = memory.invoke(instance.invoke(null), source, resourceType, emptyArray<Any>())
                ?.takeIf(bdImage::isInstance) ?: return null
            val image = bitmap.get(cached) as? Bitmap ?: return null
            if (image.isRecycled || image.width !in 1..256 || image.height !in 1..256 || limit <= 0) return null
            val bytes = ByteArrayOutputStream()
            val format = if (image.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            if (!image.compress(format, 88, bytes) || bytes.size().toLong() !in 1..limit) return null
            return bytes.toByteArray().inputStream()
        }

        private companion object {
            val CACHE_NAME = Regex("[a-fA-F0-9]{32}")
        }
    }

    internal companion object {
        fun restore(loader: ClassLoader): RestoreResult {
            val (original, originalStatus) = restoreSource("original") { OriginalPictureCache(loader) }
            val (fresco, frescoStatus) = restoreSource("fresco") { FrescoDiskCache(loader) }
            val (large, largeStatus) = restoreSource("large") { LargeImageCache(loader) }
            val (legacyAvatar, legacyAvatarStatus) = restoreSource("legacy avatar") { LegacyAvatarCache(loader) }
            val cache = if (original == null && fresco == null && large == null && legacyAvatar == null) null
            else NativeOfflineTrialImageCache(original, fresco, large, legacyAvatar)
            return RestoreResult(cache, listOf(originalStatus, frescoStatus, largeStatus, legacyAvatarStatus))
        }

        private inline fun <T : Any> restoreSource(
            name: String,
            create: () -> T,
        ): Pair<T?, SourceStatus> = try {
            create() to SourceStatus(name, available = true)
        } catch (failure: Throwable) {
            val detail = failure.message?.take(160)
            null to SourceStatus(
                name = name,
                available = false,
                failure = buildString {
                    append(failure.javaClass.simpleName)
                    if (!detail.isNullOrBlank()) append(": ").append(detail)
                },
            )
        }

        private fun Class<*>.checkedMethod(
            member: String,
            result: Class<*>,
            vararg parameters: Class<*>,
            isStatic: Boolean = false,
        ): Method = getMethod(member, *parameters).apply {
            require(returnType == result && Modifier.isStatic(modifiers) == isStatic)
        }
    }
}

private val originalCacheKey = Regex("[a-fA-F0-9]{32}")
private val originalCacheDirectory = Regex("image/(?:[0-9]|1[0-9])")

private fun isEligibleCachedFile(file: File, limit: Long): Boolean = file.isFile && file.length() in 1..limit

fun hasOriginalPictureCacheEntry(cacheDir: File, directory: String, md5: String, limit: Long): Boolean {
    val candidate = originalPictureFile(cacheDir, directory, md5) ?: return false
    return isEligibleCachedFile(candidate, limit)
}

internal fun originalPictureFile(cacheDir: File, directory: String, key: String): File? {
    if (!originalCacheKey.matches(key) || !originalCacheDirectory.matches(directory)) return null
    val cacheRoot = cacheDir.absoluteFile
    val appRoot = cacheRoot.parentFile?.canonicalFile ?: return null
    val expected = File(File(appRoot, cacheRoot.name + directory), key)
    return File(cacheRoot.path + directory, key).canonicalFile.takeIf { it == expected }
}

// The host image disk cache prefixes the encoded image with flags and an expiry time.
private const val LEGACY_IMAGE_HEADER_BYTES = 14L
private const val LEGACY_IMAGE_MAGIC = 0x6A7D5C3F

internal fun openLegacyAvatarPayload(file: File, limit: Long, now: Long): InputStream? {
    if (!file.isFile || file.length() - LEGACY_IMAGE_HEADER_BYTES !in 1..limit) return null
    val stream = DataInputStream(file.inputStream().buffered())
    var accepted = false
    try {
        if (stream.readInt() != LEGACY_IMAGE_MAGIC || (stream.readUnsignedByte() and 0x7f) != 0) return null
        val expiry = stream.readLong()
        if ((expiry != 0L && expiry < now) || (stream.readUnsignedByte() and 0x7f) != 0) return null
        accepted = true
        return stream
    } catch (_: IOException) {
        return null
    } finally {
        if (!accepted) stream.close()
    }
}
