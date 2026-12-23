package com.forbidad4tieba.hook.feature.ui

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import android.os.ResultReceiver
import android.os.SharedMemory
import android.system.Os
import android.system.OsConstants
import androidx.annotation.RequiresApi
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialGalleryRoute
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLongViewer
import io.github.libxposed.api.XposedInterface
import java.io.EOFException
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.ByteBuffer

internal object NativeOfflineGalleryTransfer {
    private const val TAG = "NativeOfflineGalleryTransfer"
    private const val RECEIVER = "com.forbidad4tieba.hook.archive.gallery_receiver"
    private const val ORIGINAL_RECEIVER = "com.forbidad4tieba.hook.archive.original_receiver"
    private const val PAYLOAD = "payload"
    private const val REPLY = "reply"
    private const val OFFER = 1
    private const val SAVED = 1
    private const val REJECTED = 0

    data class Photo(val threadId: Long, val postId: Long, val keys: Set<String>, val picId: Long?)

    fun interface Accept {
        fun enqueue(photo: Photo, openStream: () -> InputStream?, completed: (Boolean) -> Unit): Boolean
    }

    fun install(api: XposedInterface, route: NativeOfflineTrialGalleryRoute,
        isSaving: () -> Boolean,
        original: (Activity) -> ((Long?, NativeOfflineViewedOriginals.Entry) -> Unit)?,
        accept: (Activity) -> Accept?): XposedInterface.HookHandle =
        RuntimeHooks.builder(api, route.method, TAG, "attachArchiveReceiver").intercept { chain ->
            if (!isSaving()) return@intercept chain.proceed()
            if (Looper.myLooper() != Looper.getMainLooper()) return@intercept chain.proceed()
            runCatching {
                val launch = route.launch(chain.args.firstOrNull()) ?: return@runCatching
                val page = nativeOfflineTrialActivity(launch.context) ?: return@runCatching
                val component = launch.intent.component
                if (component != null && (component.packageName != page.packageName ||
                        component.className != StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS)) return@runCatching
                launch.intent.removeExtra(RECEIVER)
                launch.intent.removeExtra(ORIGINAL_RECEIVER)
                original(page)?.let { target -> launch.intent.putExtra(ORIGINAL_RECEIVER, originalReceiver(target)) }
                val target = accept(page) ?: return@runCatching
                // The host dispatches this Intent after its remote service replies.
                launch.intent.putExtra(RECEIVER, receiver(target))
                XposedCompat.logD { "[$TAG] archive receiver attached" }
            }.onFailure { XposedCompat.logW("[$TAG] route admission failed: ${it.javaClass.simpleName}") }
            chain.proceed()
        }

    @Suppress("DEPRECATION")
    fun takeEndpoint(activity: Activity): ResultReceiver? {
        val intent = activity.intent ?: return null
        return try {
            intent.getParcelableExtra(RECEIVER)
        } finally {
            intent.removeExtra(RECEIVER)
        }
    }

    @Suppress("DEPRECATION")
    fun takeOriginalEndpoint(activity: Activity): ResultReceiver? = activity.intent?.let { intent ->
        try { intent.getParcelableExtra<ResultReceiver>(ORIGINAL_RECEIVER) }
        finally { intent.removeExtra(ORIGINAL_RECEIVER) }
    }

    fun sendOriginal(receiver: ResultReceiver, displayed: NativeOfflineTrialLongViewer.DisplayedOriginal) {
        receiver.send(OFFER, Bundle().apply {
            putString("key", displayed.imageKey)
            putStringArrayList("aliases", ArrayList(displayed.alternateKeys))
            putString("directory", displayed.relativeDirectory)
            putString("md5", displayed.md5)
            putString("sourceUrl", NativeOfflineArchiveMedia.normalizeSourceUrl(displayed.sourceUrl))
            putLong("pic", displayed.picId?.toLongOrNull() ?: 0L)
            putLong("post", displayed.postId ?: 0L)
            putLong("thread", displayed.threadId ?: 0L)
            putLong("originalSize", displayed.originalSize ?: 0L)
        })
    }

    private fun originalReceiver(target: (Long?, NativeOfflineViewedOriginals.Entry) -> Unit): ResultReceiver =
        remote(object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (resultCode != OFFER || resultData == null) return
                runCatching {
                    val entry = NativeOfflineViewedOriginals.Entry(
                        resultData.getString("key") ?: return,
                        resultData.getString("directory") ?: return,
                        resultData.getString("md5") ?: return,
                        resultData.getStringArrayList("aliases") ?: emptyList(),
                        resultData.getLong("pic").takeIf { it > 0 },
                        resultData.getLong("post").takeIf { it > 0 },
                        resultData.getLong("originalSize").takeIf { it > 0 },
                        sourceUrl = NativeOfflineArchiveMedia.normalizeSourceUrl(resultData.getString("sourceUrl")),
                    )
                    if (NativeOfflineViewedOriginals.valid(entry)) {
                        target(resultData.getLong("thread").takeIf { it > 0 }, entry)
                    }
                }.onFailure { XposedCompat.logW("[$TAG] original receipt failed: ${it.javaClass.simpleName}") }
            }
        })

    fun sendBitmap(receiver: ResultReceiver, reply: ResultReceiver, photo: Photo, bytes: ByteArray): Boolean =
        Build.VERSION.SDK_INT >= 27 && validSize(bytes.size.toLong()) && Memory.send(receiver, reply, photo, bytes)

    fun sendTile(receiver: ResultReceiver, reply: ResultReceiver, photo: Photo, dataDir: String, path: String): Boolean {
        val root = File(dataDir, "cacheimage").canonicalFile
        val file = File(path).canonicalFile
        if (!file.path.startsWith(root.path + File.separator)) return false
        val descriptor = Os.open(file.path, OsConstants.O_RDONLY or OsConstants.O_NONBLOCK or OsConstants.O_NOFOLLOW, 0)
        try {
            return ParcelFileDescriptor.dup(descriptor).use { duplicate ->
                val size = regularSize(duplicate)
                if (!validSize(size)) return@use false
                send(receiver, reply, photo, size.toInt(), duplicate)
                true
            }
        } finally {
            Os.close(descriptor)
        }
    }

    fun acknowledgement(handler: Handler, completed: (Boolean) -> Unit): ResultReceiver =
        remote(object : ResultReceiver(handler) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) = completed(resultCode == SAVED)
        })

    private fun receiver(target: Accept): ResultReceiver = remote(object : ResultReceiver(Handler(Looper.getMainLooper())) {
        @Suppress("DEPRECATION")
        override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
            val payload = resultData?.getParcelable<Parcelable>(PAYLOAD) ?: return
            val reply = resultData.getParcelable<ResultReceiver>(REPLY)
            fun completed(saved: Boolean) {
                runCatching { (payload as? AutoCloseable)?.close() }
                reply?.send(if (saved) SAVED else REJECTED, null)
            }
            var queued = false
            try {
                if (resultCode != OFFER || reply == null) return
                val size = resultData.getInt("size")
                val keys = resultData.getStringArrayList("keys") ?: return
                if (!validSize(size.toLong()) || keys.size !in 1..3 || keys.any { !NativeOfflineArchivePathPolicy.isHashKey(it) }) return
                val threadId = resultData.getLong("thread")
                val postId = resultData.getLong("post")
                // H5 galleries can omit these IDs. The visit-bound receiver still requires
                // a unique exact image key; positive IDs must agree with that saved image.
                if (threadId < 0 || postId < 0) return
                val photo = Photo(threadId, postId, keys.toSet(), resultData.getLong("pic").takeIf { it > 0L })
                queued = target.enqueue(photo, { open(payload, size) }, ::completed)
            } catch (failure: Exception) {
                XposedCompat.logW("[$TAG] offer failed: ${failure.javaClass.simpleName}")
            } finally {
                if (!queued) completed(false)
            }
        }
    })

    private fun open(payload: Parcelable, size: Int): InputStream? = when {
        payload is ParcelFileDescriptor && regularSize(payload) == size.toLong() -> {
            val duplicate = ParcelFileDescriptor.dup(payload.fileDescriptor)
            ExactFileStream(ParcelFileDescriptor.AutoCloseInputStream(duplicate), size)
        }
        Build.VERSION.SDK_INT >= 27 -> Memory.open(payload, size)
        else -> null
    }

    private fun regularSize(descriptor: ParcelFileDescriptor): Long {
        val info = Os.fstat(descriptor.fileDescriptor)
        return if (OsConstants.S_ISREG(info.st_mode)) info.st_size else -1L
    }

    private fun validSize(size: Long) = size in 1L..NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES

    private fun send(receiver: ResultReceiver, reply: ResultReceiver, photo: Photo, size: Int, payload: Parcelable) {
        receiver.send(OFFER, Bundle().apply {
            putParcelable(PAYLOAD, payload)
            putParcelable(REPLY, reply)
            putStringArrayList("keys", ArrayList(photo.keys))
            putLong("thread", photo.threadId)
            putLong("post", photo.postId)
            putLong("pic", photo.picId ?: 0L)
            putInt("size", size)
        })
    }

    private fun remote(receiver: ResultReceiver): ResultReceiver {
        val parcel = Parcel.obtain()
        return try {
            receiver.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            ResultReceiver.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }

    @RequiresApi(27)
    private object Memory {
        fun send(receiver: ResultReceiver, reply: ResultReceiver, photo: Photo, bytes: ByteArray): Boolean =
            SharedMemory.create("tb-gallery", bytes.size).use { memory ->
                val writable = memory.mapReadWrite()
                try {
                    writable.put(bytes)
                } finally {
                    SharedMemory.unmap(writable)
                }
                if (!memory.setProtect(OsConstants.PROT_READ)) return@use false
                send(receiver, reply, photo, bytes.size, memory)
                true
            }

        fun open(payload: Parcelable, size: Int): InputStream? {
            val memory = payload as? SharedMemory ?: return null
            if (memory.size != size) return null
            return SharedMemoryStream(memory.mapReadOnly())
        }

        private class SharedMemoryStream(private var buffer: ByteBuffer?) : InputStream() {
            override fun read(): Int {
                val source = buffer ?: return -1
                return if (source.hasRemaining()) source.get().toInt() and 255 else -1
            }

            override fun read(target: ByteArray, offset: Int, count: Int): Int {
                if (count == 0) return 0
                val source = buffer ?: return -1
                val copied = minOf(count, source.remaining())
                if (copied == 0) return -1
                source.get(target, offset, copied)
                return copied
            }

            override fun close() {
                buffer?.let(SharedMemory::unmap)
                buffer = null
            }
        }
    }

    private class ExactFileStream(source: InputStream, private var remaining: Int) : FilterInputStream(source) {
        override fun read(): Int {
            val value = super.read()
            if (remaining == 0 && value < 0) return -1
            if (remaining == 0 || value < 0) throw EOFException("Gallery file size changed")
            remaining--
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
            if (count == 0) return 0
            if (remaining == 0) return read()
            val copied = super.read(buffer, offset, minOf(remaining, count))
            if (copied < 0) throw EOFException("Gallery file size changed")
            remaining -= copied
            return copied
        }
    }
}
