package com.forbidad4tieba.hook.feature.ui

import android.app.Activity
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.view.View
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.SimpleToggle
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialGalleryReady
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLongViewer
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.Executor

internal class NativeOfflineGalleryCapture(
    private val ready: NativeOfflineTrialGalleryReady,
    private val longViewer: NativeOfflineTrialLongViewer,
    private val main: Handler,
    private val worker: Executor,
) {
    private data class PhotoKey(val post: Long, val key: String)
    private data class Loaded(val binding: Any, val tiled: Boolean)
    private class Gallery(activity: Activity, val receiver: ResultReceiver) {
        val owner = WeakReference(activity)
        val loaded = WeakHashMap<View, Loaded>()
        val explicitOriginals = HashSet<PhotoKey>()
        val saved = HashSet<PhotoKey>()
        var checkScheduled = false
    }

    private var gallery: Gallery? = null
    private var pending: Any? = null

    fun install(api: XposedInterface): List<XposedInterface.HookHandle> {
        val handles = ArrayList<XposedInterface.HookHandle>(3)
        return runCatching {
            handles += RuntimeHooks.builder(api, ready.bitmapBound, TAG, "captureGalleryBitmap").intercept { chain ->
                val result = chain.proceed()
                onMainGallery { album -> rememberLoaded(album, chain.thisObject as? View) }
                result
            }
            handles += RuntimeHooks.builder(api, ready.selection, TAG, "captureSelectedGalleryPhoto").intercept { chain ->
                val result = chain.proceed()
                onMainGallery { album ->
                    val parent = chain.args.firstOrNull() as? View ?: return@onMainGallery
                    if (nativeOfflineTrialActivity(parent.context) === album.owner.get()) checkLater(album)
                }
                result
            }
            ready.tiles?.let { tiles ->
                runCatching {
                    RuntimeHooks.builder(api, tiles.ready, TAG, "captureGalleryTiles").intercept { chain ->
                        val result = chain.proceed()
                        onMainGallery { album -> rememberLoaded(album, tiles.photoFor(chain.thisObject), tiled = true) }
                        result
                    }
                }.onFailure { XposedCompat.logW("[$TAG] tile capture unavailable: ${it.javaClass.simpleName}") }
                    .getOrNull()?.let(handles::add)
            }
            handles
        }.getOrElse { failure ->
            handles.asReversed().forEach { runCatching { it.unhook() } }
            XposedCompat.logW("[$TAG] gallery capture unavailable: ${failure.javaClass.simpleName}")
            emptyList()
        }
    }

    fun open(activity: Activity) {
        val receiver = runCatching { NativeOfflineGalleryTransfer.takeEndpoint(activity) }.getOrNull()
        gallery = receiver?.takeUnless { ConfigManager.snapshot()[SimpleToggle.DEFAULT_ORIGINAL_IMAGE] }
            ?.let { Gallery(activity, it) }
        if (receiver != null) XposedCompat.logD { "[$TAG] archive receiver received, capture=${gallery != null}" }
    }

    fun close(activity: Any?) {
        if (gallery?.owner?.get() === activity) gallery = null
    }

    fun rebound(view: View) = onMainGallery { it.loaded.remove(view) }

    fun originalRequested(photo: View, binding: Any) = onMainGallery { album ->
        val owner = album.owner.get() ?: return@onMainGallery
        if (nativeOfflineTrialActivity(photo.context) === owner) {
            val identity = photoIdentity(binding) ?: return@onMainGallery
            album.explicitOriginals.addAll(identity.aliases())
        }
    }

    private inline fun onMainGallery(action: (Gallery) -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper()) return
        val album = gallery ?: return
        runCatching { action(album) }.onFailure { XposedCompat.logD { "[$TAG] callback failed: ${it.javaClass.simpleName}" } }
    }

    private fun rememberLoaded(album: Gallery, photo: View?, tiled: Boolean = false) {
        if (photo == null || nativeOfflineTrialActivity(photo.context) !== album.owner.get()) return
        // The host can replace the outer request metadata after display. The bitmap's
        // own binding identifies its encoded bytes and stays authoritative until rebind.
        val binding = (if (tiled) longViewer.originalBinding(photo) else ready.bitmapBinding(photo)) ?: return
        album.loaded[photo] = Loaded(binding, tiled)
        checkLater(album)
    }

    private fun currentBinding(photo: View, loaded: Loaded): Any? =
        if (loaded.tiled) longViewer.originalBinding(photo) else ready.bitmapBinding(photo)

    private fun checkLater(album: Gallery, delayMillis: Long = 0) {
        if (album.checkScheduled) return
        album.checkScheduled = true
        main.postDelayed({
            album.checkScheduled = false
            if (gallery === album) runCatching { checkSelected(album, waitForFocus = delayMillis == 0L) }
                .onFailure { XposedCompat.logD { "[$TAG] selection failed: ${it.javaClass.simpleName}" } }
        }, delayMillis)
    }

    private fun checkSelected(album: Gallery, waitForFocus: Boolean) {
        if (pending != null) return
        val activity = album.owner.get() ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        if (!activity.hasWindowFocus()) {
            if (waitForFocus) checkLater(album, delayMillis = 250)
            return
        }
        val photo = ready.selected(activity)?.takeIf(View::isShown) ?: return
        val loaded = album.loaded[photo] ?: return
        val binding = loaded.binding
        if (currentBinding(photo, loaded) !== binding) return
        val identity = photoIdentity(binding) ?: return
        val aliases = identity.aliases()
        if (aliases.any { it in album.saved || it in album.explicitOriginals }) return
        val tile = ready.tiles?.path(photo)
        val bytes = if (tile == null) ready.bitmapBytes(photo, binding)?.takeIf {
            it.size.toLong() in 1L..NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES
        } else null
        if (tile == null && bytes == null) return
        val dataDir = activity.applicationInfo.dataDir
        val token = Any()
        pending = token
        fun finish(saved: Boolean) {
            if (pending !== token) return
            pending = null
            if (saved) album.saved.addAll(aliases)
            gallery?.let { next ->
                val changed = runCatching { ready.selected(activity) !== photo }.getOrDefault(false)
                if (saved || next !== album || changed) checkLater(next)
            }
        }
        val timeout = Runnable { finish(false) }
        main.postDelayed(timeout, 20_000)
        fun completed(saved: Boolean) {
            main.removeCallbacks(timeout)
            finish(saved)
        }
        val reply = NativeOfflineGalleryTransfer.acknowledgement(main, ::completed)
        try { worker.execute {
            val valid = bytes == null || isSupportedImage(bytes)
            main.post {
                try {
                    if (!valid || pending !== token || gallery !== album || !activity.hasWindowFocus() ||
                        !photo.isShown || ready.selected(activity) !== photo || currentBinding(photo, loaded) !== binding ||
                        aliases.any(album.explicitOriginals::contains) ||
                        (if (tile != null) ready.tiles?.path(photo) != tile else ready.bitmapBytes(photo, binding) !== bytes)) {
                        completed(false)
                        return@post
                    }
                    worker.execute {
                        val sent = runCatching {
                            if (tile != null) NativeOfflineGalleryTransfer.sendTile(album.receiver, reply, identity, dataDir, tile)
                            else NativeOfflineGalleryTransfer.sendBitmap(album.receiver, reply, identity, requireNotNull(bytes))
                        }.getOrDefault(false)
                        if (!sent) main.post { completed(false) }
                    }
                } catch (failure: Exception) {
                    completed(false)
                    XposedCompat.logD { "[$TAG] offer failed: ${failure.javaClass.simpleName}" }
                }
            }
        } } catch (failure: Exception) {
            completed(false)
            XposedCompat.logD { "[$TAG] offer failed: ${failure.javaClass.simpleName}" }
        }
    }

    private fun photoIdentity(binding: Any): NativeOfflineGalleryTransfer.Photo? {
        val displayed = longViewer.displayedOriginal(binding) ?: return null
        return NativeOfflineGalleryTransfer.Photo(
            displayed.threadId ?: 0L,
            displayed.postId ?: 0L,
            (listOf(displayed.imageKey) + displayed.alternateKeys).toSet(),
            displayed.picId?.toLongOrNull()?.takeIf { it > 0L },
        )
    }

    private fun NativeOfflineGalleryTransfer.Photo.aliases(): List<PhotoKey> = keys.map { PhotoKey(postId, it) }

    private fun isSupportedImage(bytes: ByteArray): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        NativeOfflineTrialViewer.supportedEncodedSize(bounds.outWidth, bounds.outHeight)
    }.getOrDefault(false)

    private companion object {
        const val TAG = "NativeOfflineGalleryCapture"
    }
}
