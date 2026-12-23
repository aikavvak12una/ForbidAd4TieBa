package com.forbidad4tieba.hook.feature.share

import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.contracts.ModuleDataPaths
import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.Toast
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.feature.shared.ImageOriginalUrlPolicy
import com.forbidad4tieba.hook.symbol.model.ImageViewerNativeShareSymbols
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.ui.UiText
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.HashMap
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * 图片查看器分享弹窗里的系统原生图片分享入口。
 *
 * 平台官方要求：
 * - ACTION_SEND 加 EXTRA_STREAM，也就是 content://
 * - FLAG_GRANT_READ_URI_PERMISSION
 * - ClipData 使用同一个 stream uri
 */
object ImageViewerNativeShareHook {

    private const val CUSTOM_LABEL_MARKER_RES_ID = -19042601
    private const val REQUEST_MARK_KEY = "tbhook_image_viewer_native_share_added"
    private const val IMAGE_FETCH_CONNECT_TIMEOUT_MS = 10000
    private const val IMAGE_FETCH_READ_TIMEOUT_MS = 15000
    private const val SHARE_STAGING_DIR = ModuleDataPaths.SHARE_DIRECTORY
    private const val SHARE_STAGING_MAX_AGE_MS = 10L * 60L * 1000L
    private const val SHARE_STAGING_MAX_RETAINED_FILES = 3
    private const val PB_SHARE_ICON_INSET_RATIO = 0.14f

    private val entryInstalled = AtomicBoolean(false)
    private val itemNameHookInstalled = AtomicBoolean(false)
    private val injectedConfigCache = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())

    internal fun hook(targets: ImageViewerNativeShareSymbols) {
        if (!entryInstalled.compareAndSet(false, true)) return
        try {
            val mod = XposedCompat.module ?: run {
                entryInstalled.set(false)
                XposedCompat.log("[ImageViewerNativeShareHook] skipped: module unavailable")
                return
            }
            val runtime = targets

            RuntimeHooks.builder(mod, runtime.sendMessageMethod, "ImageViewerNativeShareHook", "hook:runtime.sendMessageMethod").intercept { chain ->
                tryInjectNativeShareItem(chain.args.firstOrNull(), runtime)
                chain.proceed()
            }
            ensureItemNameHookInstalled(runtime)

            XposedCompat.log(
                "[ImageViewerNativeShareHook] hook INSTALLED: " +
                    "${runtime.sendMessageMethod.declaringClass.name}.${runtime.sendMessageMethod.name}(Message)",
            )
        } catch (t: Throwable) {
            entryInstalled.set(false)
            XposedCompat.log("[ImageViewerNativeShareHook] FAILED: ${t.message}")
            XposedCompat.log(t)
        }
    }

    private data class SharePayload(
        val title: String,
        val shareText: String?,
        val imageUri: Uri?,
        val localFile: String,
        val remoteImageUrl: String?,
        val highQualityCandidates: List<String> = emptyList(),
    )

    private fun ensureItemNameHookInstalled(runtime: ImageViewerNativeShareSymbols) {
        if (!itemNameHookInstalled.compareAndSet(false, true)) return
        val mod = XposedCompat.module ?: run {
            itemNameHookInstalled.set(false)
            return
        }
        runCatching {
            RuntimeHooks.builder(mod, runtime.itemNameByResMethod, "ImageViewerNativeShareHook", "ensureItemNameHookInstalled:runtime.itemNameByResMethod").intercept { chain ->
                val resId = chain.args.firstOrNull() as? Int ?: return@intercept chain.proceed()
                if (resId != CUSTOM_LABEL_MARKER_RES_ID) return@intercept chain.proceed()
                runCatching {
                    runtime.itemNameByTextMethod.invoke(
                        chain.thisObject,
                        UiText.ImageViewerNativeShare.BUTTON_LABEL,
                    )
                    applyPbShareIconInset(chain.thisObject)
                }.getOrElse { t ->
                    XposedCompat.logW("[ImageViewerNativeShareHook] setItemName override failed: ${t.message}")
                    chain.proceed()
                }
                null
            }
        }.onFailure { t ->
            itemNameHookInstalled.set(false)
            XposedCompat.logW("[ImageViewerNativeShareHook] install label override hook failed: ${t.message}")
        }
    }

    private fun applyPbShareIconInset(itemViewObj: Any?) {
        val root = itemViewObj as? ViewGroup ?: return
        root.post {
            val icon = root.getChildAt(0) as? ImageView ?: return@post
            val iconSize = icon.layoutParams?.width?.takeIf { it > 0 } ?: return@post
            val inset = (iconSize * PB_SHARE_ICON_INSET_RATIO).toInt()
            icon.setPadding(inset, inset, inset, inset)
        }
    }

    private fun tryInjectNativeShareItem(messageObj: Any?, runtime: ImageViewerNativeShareSymbols) {
        if (messageObj == null || !runtime.customMessageClass.isInstance(messageObj)) return

        val configObj = runCatching { runtime.customMessageGetDataMethod.invoke(messageObj) }.getOrNull() ?: return
        if (!runtime.shareDialogConfigClass.isInstance(configObj)) return
        val isImageViewerDialog = runCatching { runtime.isImageViewerDialogField.getBoolean(configObj) }
            .getOrDefault(false)
        if (!isImageViewerDialog) return
        if (isAlreadyInjected(configObj, runtime)) return

        val listener = View.OnClickListener { view ->
            startNativeShare(configObj, view, runtime)
        }
        runCatching {
            runtime.addOutsideTextViewMethod.invoke(configObj, CUSTOM_LABEL_MARKER_RES_ID, runtime.shareIconResId, listener)
            markInjected(configObj, runtime)
        }.onFailure { t ->
            XposedCompat.logW("[ImageViewerNativeShareHook] inject outside item failed: ${t.message}")
        }
    }

    private fun isAlreadyInjected(configObj: Any, runtime: ImageViewerNativeShareSymbols): Boolean {
        if (injectedConfigCache.containsKey(configObj)) return true
        val requestMap = runCatching {
            @Suppress("UNCHECKED_CAST")
            runtime.getRequestDataMethod.invoke(configObj) as? Map<String, Any?>
        }.getOrNull()
        return requestMap?.get(REQUEST_MARK_KEY) == true
    }

    private fun markInjected(configObj: Any, runtime: ImageViewerNativeShareSymbols) {
        injectedConfigCache[configObj] = true
        val existing = runCatching {
            @Suppress("UNCHECKED_CAST")
            runtime.getRequestDataMethod.invoke(configObj) as? Map<String, Any?>
        }.getOrNull()
        val updated = HashMap<String, Any?>()
        if (existing != null) updated.putAll(existing)
        updated[REQUEST_MARK_KEY] = true
        runCatching { runtime.setRequestDataMethod.invoke(configObj, updated) }
            .onFailure { t ->
                XposedCompat.logW("[ImageViewerNativeShareHook] mark injected failed: ${t.message}")
            }
    }

    private fun getConfigContext(configObj: Any, runtime: ImageViewerNativeShareSymbols): Context? {
        return runCatching { runtime.getContextMethod.invoke(configObj) as? Context }.getOrNull()
    }

    private fun startNativeShare(configObj: Any, clickView: View?, runtime: ImageViewerNativeShareSymbols) {
        val context = clickView?.context ?: getConfigContext(configObj, runtime)
        if (context == null) {
            XposedCompat.logW("[ImageViewerNativeShareHook] share skipped: context unavailable")
            return
        }
        val payload = buildSharePayload(configObj, runtime) ?: run {
            XposedCompat.logW("[ImageViewerNativeShareHook] share aborted: no image uri available in payload")
            showShareFailedToast(context)
            return
        }
        val appContext = context.applicationContext ?: context
        thread(name = "tbhook-native-share-fetch", isDaemon = true) {
            val shareIntent = runCatching {
                val uri = resolveHighQualityUri(appContext, payload, runtime)
                    ?: resolveLocalContentUri(appContext, payload.imageUri, payload.localFile, runtime)
                    ?: payload.remoteImageUrl?.let { downloadRemoteImageToContentUri(appContext, it, runtime) }
                uri?.let { buildNativeShareIntent(appContext, payload.title, payload.shareText, it) }
            }.onFailure { failure ->
                XposedCompat.logW("[ImageViewerNativeShareHook] prepare share failed: ${failure.message}")
            }.getOrNull()
            Handler(Looper.getMainLooper()).post {
                if (isContextInvalidForUi(context)) return@post
                if (shareIntent != null) launchNativeShare(context, shareIntent)
                else showShareFailedToast(context)
            }
        }
    }

    private fun launchNativeShare(context: Context, shareIntent: Intent) {
        val chooser = Intent.createChooser(shareIntent, UiText.ImageViewerNativeShare.CHOOSER_TITLE)
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(chooser) }
            .onFailure { t ->
                XposedCompat.logW("[ImageViewerNativeShareHook] startActivity failed: ${t.message}")
                showShareFailedToast(context)
            }
    }

    private fun buildSharePayload(configObj: Any, runtime: ImageViewerNativeShareSymbols): SharePayload? {
        val shareItem = runCatching { runtime.shareItemField.get(configObj) }.getOrNull() ?: return null
        val title = runCatching { runtime.shareItemTitleField?.get(shareItem) as? String }.getOrNull().orEmpty().trim()
        val content = runCatching { runtime.shareItemContentField?.get(shareItem) as? String }.getOrNull().orEmpty().trim()
        val linkUrl = runCatching { runtime.shareItemLinkUrlField?.get(shareItem) as? String }.getOrNull().orEmpty().trim()
        val imageUri = runCatching { runtime.shareItemImageUriField?.get(shareItem) as? Uri }.getOrNull()
        val imageUrl = runCatching { runtime.shareItemImageUrlField?.get(shareItem) as? String }
            .getOrNull()
            .orEmpty()
            .trim()
        val localFile = runCatching { runtime.shareItemLocalFileField?.get(shareItem) as? String }
            .getOrNull()
            .orEmpty()
            .trim()
        val imageUrlData = runtime.shareDialogConfigImageUrlDataField?.let { field ->
            runCatching { field.get(configObj) }.getOrNull()
        }
        val dataOriginalUrl = imageUrlData?.let { data ->
            runtime.imageUrlDataOriginalUrlField?.let { field -> runCatching { field.get(data) as? String }.getOrNull() }
        }
        val dataImageUrl = imageUrlData?.let { data ->
            runtime.imageUrlDataImageUrlField?.let { field -> runCatching { field.get(data) as? String }.getOrNull() }
        }
        val remoteImageUrl = imageUri?.toString()?.takeIf { it.isHttpUrl() }
            ?: imageUrl.takeIf { it.isHttpUrl() }
            ?: dataImageUrl?.trim()?.takeIf { it.isHttpUrl() }
        val highQualityCandidates = if (ConfigManager.snapshot().isPreferHighQualityImageEnabled) {
            ImageOriginalUrlPolicy.buildHighQualityCandidates(
                originalUrl = dataOriginalUrl,
                imageUrl = dataImageUrl?.takeIf { it.isNotBlank() } ?: imageUrl.takeIf { it.isNotBlank() } ?: remoteImageUrl,
            )
        } else {
            emptyList()
        }
        if (localFile.isBlank() && imageUri == null && remoteImageUrl == null && highQualityCandidates.isEmpty()) return null

        return SharePayload(
            title = title,
            shareText = composeShareText(linkUrl, content),
            imageUri = imageUri,
            localFile = localFile,
            remoteImageUrl = remoteImageUrl,
            highQualityCandidates = highQualityCandidates,
        )
    }

    private fun resolveHighQualityUri(
        appContext: Context,
        payload: SharePayload,
        runtime: ImageViewerNativeShareSymbols,
    ): Uri? {
        val tbMd5Method = runtime.tbMd5Method
        val storageGetInstance = runtime.storageFileGetInstanceMethod
        val storageGetDir = runtime.storageFileGetDirectoryNameMethod
        for (candidateUrl in payload.highQualityCandidates) {
            if (tbMd5Method != null && storageGetInstance != null && storageGetDir != null) {
                val hostCacheFile = ImageOriginalUrlPolicy.resolveHostOriginalCacheFile(
                    cacheDir = appContext.cacheDir,
                    url = candidateUrl,
                    tbMd5Method = tbMd5Method,
                    storageFileGetInstanceMethod = storageGetInstance,
                    storageFileGetDirectoryNameMethod = storageGetDir,
                )
                if (hostCacheFile != null) {
                    if (ImageOriginalUrlPolicy.ensureOriginal(candidateUrl, hostCacheFile)) {
                        val uri = stageLocalFileToContentUri(
                            appContext,
                            hostCacheFile,
                            runtime,
                            guessImageExt(candidateUrl),
                        )
                        if (uri != null) return uri
                    }
                    continue
                }
            }
            val uri = downloadVerifiedHighQualityToContentUri(appContext, candidateUrl, runtime)
            if (uri != null) return uri
        }
        return null
    }

    private fun downloadVerifiedHighQualityToContentUri(
        context: Context,
        imageUrl: String,
        runtime: ImageViewerNativeShareSymbols,
    ): Uri? {
        if (imageUrl.isBlank()) return null
        return runCatching {
            stageImage(
                cacheDir = context.cacheDir,
                extension = guessImageExt(imageUrl),
                write = { targetFile ->
                    if (!ImageOriginalUrlPolicy.downloadVerifiedImageToFile(imageUrl, targetFile)) {
                        targetFile.delete()
                    }
                },
                publish = { fileToContentUri(context, it, runtime) },
            )
        }.getOrElse { failure ->
            XposedCompat.logW("[ImageViewerNativeShareHook] high-quality share download failed: ${failure.message}")
            null
        }
    }

    private fun buildNativeShareIntent(
        context: Context,
        title: String,
        shareText: String?,
        imageContentUri: Uri,
    ): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = resolveImageMimeType(context, imageContentUri)
            putExtra(Intent.EXTRA_STREAM, imageContentUri)
            clipData = ClipData.newUri(context.contentResolver, "tbhook_share_image", imageContentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, title)
            if (!shareText.isNullOrBlank()) putExtra(Intent.EXTRA_TEXT, shareText)
        }
    }

    private fun resolveLocalContentUri(context: Context, imageUri: Uri?, localFile: String, runtime: ImageViewerNativeShareSymbols): Uri? {
        if (localFile.isNotBlank()) {
            val file = File(localFile)
            if (file.exists() && file.length() > 0L) {
                val uri = stageLocalFileToContentUri(context, file, runtime)
                if (uri != null) return uri
            }
        }
        if (imageUri == null) return null
        return when (imageUri.scheme?.lowercase(Locale.ROOT)) {
            "content" -> if (canOpenUri(context, imageUri)) imageUri else null
            "file" -> {
                val path = imageUri.path.orEmpty()
                if (path.isBlank()) null else {
                    val file = File(path)
                    if (file.exists() && file.length() > 0L) {
                        stageLocalFileToContentUri(context, file, runtime)
                    } else {
                        null
                    }
                }
            }
            else -> null
        }
    }

    private fun downloadRemoteImageToContentUri(context: Context, imageUrl: String, runtime: ImageViewerNativeShareSymbols): Uri? {
        if (imageUrl.isBlank()) return null
        return runCatching { stageImage(context.cacheDir, guessImageExt(imageUrl), { targetFile ->
            val connection = URL(imageUrl).openConnection()
            try {
                if (connection is HttpURLConnection) {
                    connection.connectTimeout = IMAGE_FETCH_CONNECT_TIMEOUT_MS
                    connection.readTimeout = IMAGE_FETCH_READ_TIMEOUT_MS
                    connection.instanceFollowRedirects = true
                    connection.requestMethod = "GET"
                    if (connection.responseCode !in 200..299) {
                        return@stageImage
                    }
                }
                connection.getInputStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        input.copyTo(output, 16 * 1024)
                    }
                }
                if (!ImageOriginalUrlPolicy.isValidImageFile(targetFile)) {
                    targetFile.delete()
                }
            } finally {
                if (connection is HttpURLConnection) {
                    connection.disconnect()
                }
            }
        }, { fileToContentUri(context, it, runtime) }) }.getOrElse { t ->
            XposedCompat.logW("[ImageViewerNativeShareHook] remote image download failed: ${t.message}")
            null
        }
    }

    internal fun <T : Any> stageImage(
        cacheDir: File,
        extension: String,
        write: (File) -> Unit,
        publish: (File) -> T?,
    ): T? {
        val dir = File(cacheDir, SHARE_STAGING_DIR)
        if (!dir.mkdirs() && !dir.isDirectory) return null
        pruneStaleStagedFiles(dir)
        val target = File.createTempFile("share_", extension, dir)
        var published = false
        try {
            write(target)
            val result = if (target.length() > 0L) publish(target) else null
            published = result != null
            return result
        } finally {
            if (!published && target.exists() && !target.delete()) {
                XposedCompat.logW("[ImageViewerNativeShareHook] failed to remove unpublished image: ${target.name}")
            }
        }
    }

    internal fun pruneStaleStagedFiles(dir: File, nowMs: Long = System.currentTimeMillis()) {
        val stagedFiles = dir.listFiles()?.filter { it.isFile && it.name.startsWith("share_") }.orEmpty()
        if (stagedFiles.isEmpty()) return
        val retained = mutableListOf<File>()
        for (file in stagedFiles) {
            if (nowMs - file.lastModified() >= SHARE_STAGING_MAX_AGE_MS) {
                runCatching { file.delete() }
            } else {
                retained.add(file)
            }
        }
        if (retained.size > SHARE_STAGING_MAX_RETAINED_FILES) {
            retained.sortByDescending { it.lastModified() }
            for (index in SHARE_STAGING_MAX_RETAINED_FILES until retained.size) {
                runCatching { retained[index].delete() }
            }
        }
    }

    private fun stageLocalFileToContentUri(
        context: Context,
        sourceFile: File,
        runtime: ImageViewerNativeShareSymbols,
        extension: String = guessImageExt(sourceFile.name),
    ): Uri? {
        return runCatching { stageImage(context.cacheDir, extension, { targetFile ->
            sourceFile.inputStream().use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output, 16 * 1024)
                }
            }
        }, { fileToContentUri(context, it, runtime) }) }.getOrElse { t ->
            XposedCompat.logW("[ImageViewerNativeShareHook] stage local file failed: ${t.message}")
            null
        }
    }

    private fun guessImageExt(imageUrl: String): String {
        val cleanUrl = imageUrl.substringBefore('?').lowercase(Locale.ROOT)
        return when {
            cleanUrl.endsWith(".png") -> ".png"
            cleanUrl.endsWith(".gif") -> ".gif"
            cleanUrl.endsWith(".webp") -> ".webp"
            cleanUrl.endsWith(".jpeg") -> ".jpeg"
            cleanUrl.endsWith(".jpg") -> ".jpg"
            else -> ".jpg"
        }
    }

    private fun fileToContentUri(context: Context, file: File, runtime: ImageViewerNativeShareSymbols): Uri? {
        val authority = "${context.packageName}.fileprovider"
        val uri = getUriByFileProvider(context, authority, file, runtime) ?: return null
        return if (canOpenUri(context, uri)) uri else null
    }

    private fun getUriByFileProvider(context: Context, authority: String, file: File, runtime: ImageViewerNativeShareSymbols): Uri? {
        return runCatching {
            runtime.fileProviderGetUriMethod.invoke(null, context, authority, file) as? Uri
        }.onFailure { t ->
            val root = t.rootCause()
            XposedCompat.logW(
                "[ImageViewerNativeShareHook] FileProvider getUriForFile failed: " +
                    "authority=$authority file=${file.absolutePath} " +
                    "errType=${root.javaClass.name} err=${root.message}",
            )
        }.getOrNull()
    }

    private fun canOpenUri(context: Context, uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { true } ?: false
        }.getOrDefault(false)
    }

    private fun resolveImageMimeType(context: Context, uri: Uri): String {
        val resolverType = runCatching { context.contentResolver.getType(uri) }
            .getOrNull()
            ?.takeIf { it.startsWith("image/") }
        if (!resolverType.isNullOrBlank()) return resolverType

        val lower = uri.toString().lowercase(Locale.ROOT).substringBefore('?')
        return when {
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".gif") -> "image/gif"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".jpeg") || lower.endsWith(".jpg") -> "image/jpeg"
            else -> "image/*"
        }
    }

    private fun composeShareText(linkUrl: String, content: String): String? {
        if (linkUrl.isBlank() && content.isBlank()) return null
        if (linkUrl.isBlank()) return content
        if (content.isBlank()) return linkUrl
        return if (content.contains(linkUrl)) content else "$content\n$linkUrl"
    }

    private fun showShareFailedToast(context: Context) {
        if (isContextInvalidForUi(context)) return
        runCatching {
            Toast.makeText(
                context.applicationContext ?: context,
                UiText.ImageViewerNativeShare.START_FAILED,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private fun isContextInvalidForUi(context: Context): Boolean {
        return context is Activity && (context.isFinishing || context.isDestroyed)
    }

    private fun String.isHttpUrl(): Boolean {
        return startsWith("http://", ignoreCase = true) || startsWith("https://", ignoreCase = true)
    }

    private fun Throwable.rootCause(): Throwable {
        var current: Throwable = this
        while (current.cause != null && current.cause !== current) {
            current = current.cause!!
        }
        return current
    }
}
