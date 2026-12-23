package com.forbidad4tieba.hook.feature.ui

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.view.View
import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.contract.NativeOfflineTrialContract
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialGalleryReady
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLongViewer
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialNativeViewer
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialOriginalAction
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.WeakHashMap

internal val NativeOfflineTrialViewerFeature = FeatureDefinition.observed(
    id = "NativeOfflineTrialViewer",
    phase = FeaturePhase.POST_ATTACH,
    process = FeatureProcess.IMAGE_VIEWER_REMOTE,
) { loader, _ ->
    NativeOfflineTrialContract.restorePrivateViewer(loader, symbols)?.let { viewer ->
        val longViewer = NativeOfflineTrialContract.restoreLongViewer(loader, symbols)
        NativeOfflineTrialViewer.install(
            viewer,
            longViewer,
            NativeOfflineTrialContract.restoreOriginalAction(loader, symbols),
            NativeOfflineTrialContract.restoreGalleryReady(loader, symbols, longViewer),
        )
    }
}

internal object NativeOfflineTrialViewer {
    private const val TAG = "NativeOfflineTrialViewer"
    private const val MAX_ENCODED_DIMENSION = 65535
    @Volatile private var installed = false
    private val originalRequests = NativeOfflineOriginalRequests<View>()
    private var originalEndpoint: Pair<WeakReference<Activity>, ResultReceiver>? = null
    @Volatile private var activeLongViewer: NativeOfflineTrialLongViewer? = null
    @Volatile private var activeGallery: NativeOfflineGalleryCapture? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val boundsWorker by lazy {
        ThreadPoolExecutor(
            1,
            1,
            15L,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(24),
            { task -> Thread(task, "TBArchivePhotoBounds").apply { isDaemon = true } },
            ThreadPoolExecutor.AbortPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }
    }

    fun install(
        viewer: NativeOfflineTrialNativeViewer,
        longViewer: NativeOfflineTrialLongViewer?,
        originalAction: NativeOfflineTrialOriginalAction?,
        galleryReady: NativeOfflineTrialGalleryReady?,
    ) {
        if (installed) return
        val api = XposedCompat.module ?: return
        val handles = ArrayList<XposedInterface.HookHandle>(8)
        installed = true
        try {
            val tile = longViewer?.tile
            val galleryCapture = if (galleryReady != null && longViewer != null && originalAction != null && tile != null) {
                NativeOfflineGalleryCapture(galleryReady, longViewer, main, boundsWorker)
            } else null
            val originalHandles = if (originalAction != null && tile != null) {
                installOriginalCapture(api, originalAction, longViewer, tile, galleryCapture)
            } else emptyList()
            handles += originalHandles
            val galleryHandles = if (originalHandles.isNotEmpty()) galleryCapture?.install(api).orEmpty() else emptyList()
            handles += galleryHandles
            val gallery = galleryCapture?.takeIf { galleryHandles.isNotEmpty() }
            if (originalHandles.isNotEmpty()) {
                activeLongViewer = longViewer
                activeGallery = gallery
            }
            handles += RuntimeHooks.builder(api, viewer.create, TAG, "bindOnlineAlbum").intercept { chain ->
                val activity = chain.thisObject as Activity
                if (originalAction != null) originalRequests.clear()
                originalEndpoint = NativeOfflineGalleryTransfer.takeOriginalEndpoint(activity)?.let { WeakReference(activity) to it }
                gallery?.open(activity)
                chain.proceed()
            }
            handles += RuntimeHooks.builder(api, viewer.destroy, TAG, "releasePrivateAlbum").intercept { chain ->
                if (originalEndpoint?.first?.get() === chain.thisObject) originalEndpoint = null
                gallery?.close(chain.thisObject)
                if (originalAction != null) originalRequests.clear()
                chain.proceed()
            }
            handles += RuntimeHooks.builder(api, viewer.setUrl, TAG, "rebindOnlinePhoto").intercept { chain ->
                if (originalEndpoint == null) return@intercept chain.proceed()
                val view = chain.thisObject as? View ?: return@intercept chain.proceed()
                gallery?.rebound(view)
                if (originalAction != null) originalRequests.abandon(view)
                chain.proceed()
            }
            XposedCompat.log(
                "[$TAG] hooks INSTALLED: count=${handles.size}, longViewer=${longViewer != null}, originalCapture=${originalHandles.isNotEmpty()}, galleryCapture=${galleryHandles.size}",
            )
        } catch (failure: Throwable) {
            installed = false
            activeLongViewer = null
            activeGallery = null
            handles.asReversed().forEach { runCatching { it.unhook() } }
            throw failure
        }
    }

    internal fun noteOriginalDownloadStarted(photo: Any?) {
        val view = photo as? View ?: return
        val endpoint = originalEndpoint ?: return
        val viewer = activeLongViewer ?: return
        if (nativeOfflineTrialActivity(view.context) !== endpoint.first.get()) return
        val binding = viewer.originalBinding(view) ?: return
        activeGallery?.originalRequested(view, binding)
        originalRequests.begin(view, binding, System.currentTimeMillis())
    }

    private fun installOriginalCapture(
        api: XposedInterface,
        action: NativeOfflineTrialOriginalAction,
        viewer: NativeOfflineTrialLongViewer,
        tile: Method,
        gallery: NativeOfflineGalleryCapture?,
    ): List<XposedInterface.HookHandle> {
        val handles = ArrayList<XposedInterface.HookHandle>(2)
        return runCatching {
            handles += RuntimeHooks.builder(api, action.click, TAG, "captureNativeOriginalClick").intercept { chain ->
                val endpoint = originalEndpoint ?: return@intercept chain.proceed()
                val index = chain.args[0] as? Int ?: return@intercept chain.proceed()
                val photo = runCatching { action.photoAt(chain.thisObject, index) }.getOrNull()
                    ?: return@intercept chain.proceed()
                if (nativeOfflineTrialActivity(photo.context) !== endpoint.first.get()) return@intercept chain.proceed()
                val binding = viewer.originalBinding(photo) ?: return@intercept chain.proceed()
                gallery?.originalRequested(photo, binding)
                val request = originalRequests.begin(photo, binding, System.currentTimeMillis())
                try {
                    chain.proceed()
                } catch (failure: Throwable) {
                    originalRequests.abandon(photo, request)
                    throw failure
                }
            }
            handles += RuntimeHooks.builder(api, tile, TAG, "captureRequestedOriginalReady").intercept { chain ->
                if (originalEndpoint == null) return@intercept chain.proceed()
                val photo = chain.thisObject as? View ?: return@intercept chain.proceed()
                val request = originalRequests.pending(photo) ?: return@intercept chain.proceed()
                val result = chain.proceed()
                val binding = viewer.originalBinding(photo)
                if (originalRequests.complete(photo, request, binding, loaded = result == true) && binding != null) {
                    runCatching {
                        val endpoint = originalEndpoint
                        if (endpoint != null && nativeOfflineTrialActivity(photo.context) === endpoint.first.get()) {
                            viewer.displayedOriginal(binding)?.let { NativeOfflineGalleryTransfer.sendOriginal(endpoint.second, it) }
                        }
                    }
                }
                result
            }
            handles
        }.getOrElse { failure ->
            handles.asReversed().forEach { runCatching { it.unhook() } }
            originalRequests.clear()
            XposedCompat.logW("[$TAG] online original capture unavailable: ${failure.javaClass.simpleName}")
            emptyList()
        }
    }

    internal fun supportedEncodedSize(width: Int, height: Int): Boolean =
        width in 1..MAX_ENCODED_DIMENSION && height in 1..MAX_ENCODED_DIMENSION

}

internal class NativeOfflineOriginalRequests<Owner : Any> {
    class Request internal constructor(binding: Any, val startedAtMillis: Long) {
        internal val binding = WeakReference(binding)
    }

    private val pending = WeakHashMap<Owner, Request>()

    @Synchronized
    fun begin(owner: Owner, binding: Any, startedAtMillis: Long): Request =
        Request(binding, startedAtMillis).also { pending[owner] = it }

    @Synchronized
    fun pending(owner: Owner): Request? = pending[owner]

    @Synchronized
    fun complete(owner: Owner, request: Request, binding: Any?, loaded: Boolean): Boolean {
        if (pending[owner] !== request) return false
        if (binding == null || request.binding.get() !== binding) {
            pending.remove(owner)
            return false
        }
        if (!loaded) return false
        pending.remove(owner)
        return true
    }

    @Synchronized
    fun abandon(owner: Owner, request: Request? = null) {
        if (request == null || pending[owner] === request) pending.remove(owner)
    }

    @Synchronized
    fun clear() = pending.clear()
}
