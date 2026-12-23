package com.forbidad4tieba.hook.feature.ui

import android.content.Context
import android.view.View
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.feature.shared.ImageOriginalUrlPolicy
import com.forbidad4tieba.hook.symbol.model.HighQualityImageSymbols
import java.io.File
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean

object HighQualityImageHook {
    private const val TAG = "HighQualityImageHook"
    private val installed = AtomicBoolean(false)
    private val loggedViewRewrite = AtomicBoolean(false)
    private val loggedSavePrepare = AtomicBoolean(false)
    private val pendingDownloads = Collections.synchronizedMap(WeakHashMap<Any, ViewDownload>())
    private val fallbackRetryInFlight = ThreadLocal<Boolean>()

    internal data class ViewOriginalRewrite(
        val preferredUrl: String,
        val preferredMd5: String,
    )

    private data class ViewDownload(
        val assistData: Any,
        val rawOriginalUrl: String,
        val rawMd5: String,
        val preferredUrl: String,
        val preferredMd5: String,
    )

    internal data class SaveTargetResolution(
        val imageUrlData: Any,
        val matchedMapKey: String?,
    )

    private val IMAGE_FILE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")

    internal fun hook(targets: HighQualityImageSymbols): Boolean {
        if (!installed.compareAndSet(false, true)) return true
        val module = XposedCompat.module ?: run {
            installed.set(false)
            XposedCompat.log("[$TAG] skipped: module unavailable")
            return false
        }
        var hookCount = 0
        try {
            val directStartMethod = targets.urlDragDirectStartMethod
            val outerField = targets.urlDragDownloadOuterField
            val failedMethod = targets.urlDragDownloadFailedMethod
            val succeedMethod = targets.urlDragDownloadSucceedMethod
            var callbackHooksInstalled = false
            if (directStartMethod != null && outerField != null && failedMethod != null && succeedMethod != null &&
                targets.downloadDataGetPathMethod != null
            ) {
                RuntimeHooks.builder(module, failedMethod, TAG, "hook:urlDragDownloadFailed").intercept { chain ->
                    val view = outerField.get(chain.thisObject) ?: return@intercept chain.proceed()
                    val state = pendingDownloads[view] ?: return@intercept chain.proceed()
                    val file = resolveDownloadDataFile(chain.args.firstOrNull(), targets) ?: return@intercept chain.proceed()
                    if (!matchesDownload(state, view, file, targets)) return@intercept null
                    pendingDownloads.remove(view)
                    if (state.rawOriginalUrl == state.preferredUrl) return@intercept chain.proceed()
                    val errorCode = chain.args.getOrNull(1) as? Int
                    if (errorCode != null && errorCode in 400..499 && errorCode != 408 && errorCode != 429) {
                        ImageOriginalUrlPolicy.markRejectedHighQualityUrl(state.preferredUrl)
                    }
                    if (restoreAndRetry(view, state, targets, directStartMethod)) null else chain.proceed()
                }
                hookCount++

                RuntimeHooks.builder(module, succeedMethod, TAG, "hook:urlDragDownloadSucceed").intercept { chain ->
                    val callback = chain.thisObject ?: return@intercept chain.proceed()
                    val view = outerField.get(callback) ?: return@intercept chain.proceed()
                    val download = chain.args.firstOrNull() ?: return@intercept chain.proceed()
                    val file = resolveDownloadDataFile(download, targets) ?: return@intercept chain.proceed()
                    val state = pendingDownloads[view]
                    if (state == null) return@intercept chain.proceed()
                    if (!matchesDownload(state, view, file, targets)) return@intercept null
                    if (state.rawOriginalUrl == state.preferredUrl) {
                        pendingDownloads.remove(view)
                        return@intercept chain.proceed()
                    }
                    // The host callback redraws the current page. Never retain a hook chain
                    // across threads, and check the binding again after the disk read.
                    val imageView = view as? View ?: return@intercept chain.proceed()
                    CompletableFuture.runAsync {
                        val valid = runCatching { ImageOriginalUrlPolicy.isValidImageFile(file) }.getOrDefault(false)
                        imageView.post {
                            if (pendingDownloads[view] !== state || !matchesDownload(state, view, file, targets)) {
                                return@post
                            }
                            pendingDownloads.remove(view)
                            if (!valid) {
                                ImageOriginalUrlPolicy.markRejectedHighQualityUrl(state.preferredUrl)
                                if (restoreAndRetry(view, state, targets, directStartMethod)) return@post
                            }
                            runCatching { succeedMethod.invoke(callback, download) }
                                .onFailure { XposedCompat.log(it) }
                        }
                    }
                    null
                }
                hookCount++
                callbackHooksInstalled = true
            }

            if (directStartMethod != null) {
                RuntimeHooks.builder(module, directStartMethod, TAG, "hook:urlDragDirectStart").intercept { chain ->
                    // A previously validated cache path may have been evicted. Only rewrite with live retry hooks.
                    if (!callbackHooksInstalled || !ConfigManager.snapshot().isPreferHighQualityImageEnabled ||
                        fallbackRetryInFlight.get() == true
                    ) {
                        NativeOfflineTrialViewer.noteOriginalDownloadStarted(chain.thisObject)
                        return@intercept chain.proceed()
                    }
                    val requestedMd5 = chain.args.firstOrNull() as? String
                    val assistData = runCatching { targets.urlDragAssistDataMethod?.invoke(chain.thisObject) }.getOrNull()
                    val assistOriginalUrl = assistData?.let { data ->
                        runCatching { targets.imageUrlDataOriginalUrlField?.get(data) as? String }.getOrNull()
                    }
                    val assistImageUrl = assistData?.let { data ->
                        runCatching { targets.imageUrlDataImageUrlField?.get(data) as? String }.getOrNull()
                    }
                    val rewrite = resolveViewOriginalRewrite(
                        requestedMd5 = requestedMd5,
                        assistOriginalUrl = assistOriginalUrl,
                        imageUrl = assistImageUrl,
                        tbMd5Method = targets.tbMd5Method,
                    )
                    val view = chain.thisObject
                    val previous = view?.let { pendingDownloads.remove(it) }
                    if (previous != null && previous.assistData !== assistData &&
                        readStringField(targets.imageUrlDataOriginalUrlField, previous.assistData) == previous.preferredUrl
                    ) {
                        targets.imageUrlDataOriginalUrlField?.set(previous.assistData, previous.rawOriginalUrl)
                    }
                    if (rewrite != null && view != null && assistData != null && !assistOriginalUrl.isNullOrBlank()) {
                        val rawMd5 = ImageOriginalUrlPolicy.originalCacheName(assistOriginalUrl, targets.tbMd5Method)
                            ?: return@intercept chain.proceed()
                        pendingDownloads[view] = ViewDownload(
                            assistData, assistOriginalUrl, rawMd5, rewrite.preferredUrl, rewrite.preferredMd5,
                        )
                        targets.imageUrlDataOriginalUrlField?.set(assistData, rewrite.preferredUrl)
                        NativeOfflineTrialViewer.noteOriginalDownloadStarted(chain.thisObject)
                        if (loggedViewRewrite.compareAndSet(false, true)) {
                            XposedCompat.log("[$TAG] stripped w/q transform for original view")
                        }
                        return@intercept chain.proceed(arrayOf<Any?>(rewrite.preferredMd5))
                    }
                    if (view != null && assistData != null &&
                        !assistOriginalUrl.isNullOrBlank() && !requestedMd5.isNullOrBlank()
                    ) {
                        pendingDownloads[view] = previous?.takeIf {
                            it.assistData === assistData && it.preferredUrl == assistOriginalUrl && it.preferredMd5 == requestedMd5
                        } ?: ViewDownload(
                            assistData, assistOriginalUrl, requestedMd5, assistOriginalUrl, requestedMd5,
                        )
                    }
                    NativeOfflineTrialViewer.noteOriginalDownloadStarted(chain.thisObject)
                    chain.proceed()
                }
                hookCount++
            }

            val saveDoInBackground = targets.saveTaskDoInBackgroundMethod
            if (saveDoInBackground != null) {
                RuntimeHooks.builder(module, saveDoInBackground, TAG, "hook:saveTaskDoInBackground").intercept { chain ->
                    if (!ConfigManager.snapshot().isPreferHighQualityImageEnabled) return@intercept chain.proceed()
                    val restore = runCatching { prepareHighQualityOriginalForSave(chain.thisObject, targets) }
                        .onFailure { XposedCompat.logW("[$TAG] save pre-populate failed, fallback to host: ${it.message}") }
                        .getOrNull()
                    try {
                        chain.proceed()
                    } finally {
                        restore?.invoke()
                    }
                }
                hookCount++
            }

            if (hookCount == 0) {
                installed.set(false)
                XposedCompat.log("[$TAG] disabled: no hook points installed")
                return false
            }
            XposedCompat.log("[$TAG] hooks INSTALLED: count=$hookCount")
            return true
        } catch (failure: Throwable) {
            installed.set(false)
            XposedCompat.log("[$TAG] FAILED: ${failure.message}")
            XposedCompat.log(failure)
            return false
        }
    }

    internal fun resetForTest() {
        installed.set(false)
        pendingDownloads.clear()
        fallbackRetryInFlight.remove()
    }

    private fun matchesDownload(
        state: ViewDownload,
        view: Any,
        file: File,
        targets: HighQualityImageSymbols,
    ): Boolean = file.name == state.preferredMd5 && targets.urlDragAssistDataMethod?.invoke(view) === state.assistData &&
        readStringField(targets.imageUrlDataOriginalUrlField, state.assistData) == state.preferredUrl

    private fun restoreAndRetry(
        view: Any,
        state: ViewDownload,
        targets: HighQualityImageSymbols,
        directStartMethod: Method,
    ): Boolean {
        targets.imageUrlDataOriginalUrlField?.set(state.assistData, state.rawOriginalUrl)
        fallbackRetryInFlight.set(true)
        return try {
            runCatching {
                directStartMethod.invoke(view, state.rawMd5)
                true
            }.getOrDefault(false)
        } finally {
            fallbackRetryInFlight.remove()
        }
    }

    private fun resolveDownloadDataFile(downloadData: Any?, targets: HighQualityImageSymbols): File? {
        if (downloadData == null) return null
        val path = runCatching { targets.downloadDataGetPathMethod?.invoke(downloadData) as? String }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        return File(path)
    }

    internal fun resolveViewOriginalRewrite(
        requestedMd5: String?,
        assistOriginalUrl: String?,
        imageUrl: String?,
        tbMd5Method: Method?,
    ): ViewOriginalRewrite? {
        val preferredUrl = ImageOriginalUrlPolicy.selectPreferredOriginalUrl(
            originalUrl = assistOriginalUrl,
            imageUrl = imageUrl,
        )?.takeIf { it.isNotBlank() } ?: return null
        val preferredMd5 = ImageOriginalUrlPolicy.originalCacheName(preferredUrl, tbMd5Method) ?: return null
        val urlChanged = preferredUrl != assistOriginalUrl
        val md5Changed = preferredMd5 != requestedMd5
        if (!urlChanged && !md5Changed) return null
        return ViewOriginalRewrite(preferredUrl = preferredUrl, preferredMd5 = preferredMd5)
    }

    private fun prepareHighQualityOriginalForSave(taskObject: Any?, targets: HighQualityImageSymbols): (() -> Unit)? {
        if (taskObject == null) return null
        val urlField = targets.saveTaskUrlField ?: return null
        val hostField = targets.saveTaskHostField ?: return null
        val activityField = targets.saveControllerActivityField ?: return null
        val urlMapMethod = targets.activityUrlMapMethod ?: return null
        val originalUrlField = targets.imageUrlDataOriginalUrlField ?: return null
        val coreAppGetInstMethod = targets.coreAppGetInstMethod ?: return null
        val tbMd5Method = targets.tbMd5Method ?: return null
        val storageGetInstanceMethod = targets.storageFileGetInstanceMethod ?: return null
        val storageGetDirMethod = targets.storageFileGetDirectoryNameMethod ?: return null

        val taskUrl = runCatching { urlField.get(taskObject) as? String }.getOrNull().orEmpty()
        val hostController = runCatching { hostField.get(taskObject) }.getOrNull() ?: return null
        val viewerActivity = runCatching { activityField.get(hostController) }.getOrNull() ?: return null
        val urlMap = runCatching { urlMapMethod.invoke(viewerActivity) as? Map<*, *> }.getOrNull() ?: return null

        val resolution = resolveSaveTarget(
            urlMap = urlMap,
            taskUrl = taskUrl,
            readAssistData = { readCurrentAssistData(hostController, targets) },
            imageUrlField = targets.imageUrlDataImageUrlField,
            originalUrlField = originalUrlField,
        ) ?: return null
        val syncedTaskUrl = computeSyncedTaskUrl(
            taskUrl = taskUrl,
            matchedMapKey = resolution.matchedMapKey,
            mapKeys = urlMap.keys,
        )
        val imageUrlData = resolution.imageUrlData
        val effectiveTaskUrl = syncedTaskUrl ?: taskUrl
        val currentOriginalUrl = runCatching { originalUrlField.get(imageUrlData) as? String }.getOrNull()
        val displayUrl = runCatching { targets.imageUrlDataImageUrlField?.get(imageUrlData) as? String }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: effectiveTaskUrl

        val candidates = ImageOriginalUrlPolicy.buildHighQualityCandidates(currentOriginalUrl, displayUrl)
        if (candidates.isEmpty()) return null

        val cacheDir = resolveHostCacheDir(coreAppGetInstMethod) ?: return null
        for (candidateUrl in candidates) {
            val cacheFile = ImageOriginalUrlPolicy.resolveHostOriginalCacheFile(
                cacheDir = cacheDir,
                url = candidateUrl,
                tbMd5Method = tbMd5Method,
                storageFileGetInstanceMethod = storageGetInstanceMethod,
                storageFileGetDirectoryNameMethod = storageGetDirMethod,
            ) ?: continue
            if (!ImageOriginalUrlPolicy.ensureOriginal(candidateUrl, cacheFile)) continue
            if (syncedTaskUrl != null) urlField.set(taskObject, syncedTaskUrl)
            if (loggedSavePrepare.compareAndSet(false, true)) {
                XposedCompat.log("[$TAG] prepared high-quality original cache for save")
            }
            // The save worker and the viewer share this binding. Keep the override local to the save.
            if (currentOriginalUrl == candidateUrl || originalUrlField.get(imageUrlData) != currentOriginalUrl) return null
            originalUrlField.set(imageUrlData, candidateUrl)
            return {
                if (originalUrlField.get(imageUrlData) == candidateUrl) {
                    originalUrlField.set(imageUrlData, currentOriginalUrl)
                }
            }
        }
        return null
    }

    internal fun resolveSaveTarget(
        urlMap: Map<*, *>,
        taskUrl: String,
        readAssistData: () -> Any?,
        imageUrlField: Field?,
        originalUrlField: Field?,
    ): SaveTargetResolution? {
        if (taskUrl.isBlank()) return null
        urlMap[taskUrl]?.let { return SaveTargetResolution(it, taskUrl) }
        val taskFile = extractCanonicalImageFileName(taskUrl)
        val exact = mutableListOf<SaveTargetResolution>()
        val sameFile = mutableListOf<SaveTargetResolution>()
        for ((key, data) in urlMap) {
            if (data == null || key !is String) continue
            if (key.substringBefore('*') == taskUrl) {
                exact += SaveTargetResolution(data, key)
                continue
            }
            val image = readStringField(imageUrlField, data)
            val original = readStringField(originalUrlField, data)
            if (taskUrl == image || taskUrl == original) {
                exact += SaveTargetResolution(data, key)
            } else if (taskFile != null && listOf(key, image, original).any {
                    taskFile.equals(extractCanonicalImageFileName(it), ignoreCase = true)
                }) {
                sameFile += SaveTargetResolution(data, key)
            }
        }
        val matches = exact.ifEmpty { sameFile }
        if (matches.size <= 1) return matches.singleOrNull()
        // Only use the visible page to disambiguate entries for the requested image.
        val assist = readAssistData() ?: return null
        return matches.singleOrNull { it.imageUrlData === assist }
    }

    internal fun computeSyncedTaskUrl(
        taskUrl: String,
        matchedMapKey: String?,
        mapKeys: Collection<*>,
    ): String? {
        if (matchedMapKey.isNullOrBlank()) return null
        if (matchedMapKey == taskUrl) return null
        val baseKeyUrl = matchedMapKey.substringBefore('*').ifBlank { matchedMapKey }
        val baseMatches = mapKeys.count { key -> key is String && key.substringBefore('*') == baseKeyUrl }
        val resolved = if (baseMatches == 1) baseKeyUrl else matchedMapKey
        return resolved.takeUnless { it == taskUrl }
    }

    private fun readCurrentAssistData(
        hostController: Any,
        targets: HighQualityImageSymbols,
    ): Any? {
        val multiImageViewField = targets.saveControllerMultiImageViewField ?: return null
        val currentUrlDragMethod = targets.multiImageViewCurrentUrlDragMethod ?: return null
        val assistDataMethod = targets.urlDragAssistDataMethod ?: return null
        val multiImageView = runCatching { multiImageViewField.get(hostController) }.getOrNull() ?: return null
        val currentUrlDrag = runCatching { currentUrlDragMethod.invoke(multiImageView) }.getOrNull() ?: return null
        return runCatching { assistDataMethod.invoke(currentUrlDrag) }.getOrNull()
    }

    private fun readStringField(field: Field?, target: Any): String? {
        if (field == null) return null
        return runCatching { field.get(target) as? String }.getOrNull()
    }

    private fun extractCanonicalImageFileName(urlOrKey: String?): String? {
        val raw = urlOrKey?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val withoutIndex = raw.substringBefore('*')
        val withoutFragment = withoutIndex.substringBefore('#')
        val withoutQuery = withoutFragment.substringBefore('?')
        val segment = withoutQuery.substringAfterLast('/', "")
        if (segment.length < 16) return null
        val dotIndex = segment.lastIndexOf('.')
        if (dotIndex <= 0 || dotIndex >= segment.length - 1) return null
        val stem = segment.substring(0, dotIndex)
        val ext = segment.substring(dotIndex + 1).lowercase(Locale.ROOT)
        if (ext !in IMAGE_FILE_EXTENSIONS) return null
        if (stem.length < 16) return null
        return segment
    }

    private fun resolveHostCacheDir(coreAppGetInstMethod: java.lang.reflect.Method): File? {
        val coreApp = runCatching { coreAppGetInstMethod.invoke(null) as? Context }.getOrNull() ?: return null
        return coreApp.cacheDir
    }
}
