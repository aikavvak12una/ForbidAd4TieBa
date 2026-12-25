package com.forbidad4tieba.hook.ui

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.InputStream
import java.nio.ByteBuffer

/** Called only on the scan log copy worker. Never store a tombstone or attach a signal handler. */
internal object NativeExitDiagnostics {
    fun latest(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "NativeExit api-unavailable"
        return try {
            val manager = context.getSystemService(ActivityManager::class.java) ?: return "NativeExit unavailable"
            val exit = manager.getHistoricalProcessExitReasons(context.packageName, 0, 32).firstOrNull {
                it.processName == context.packageName && (it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
                    (it.reason == ApplicationExitInfo.REASON_SIGNALED && it.status == 11))
            } ?: return "NativeExit no-recent-record"
            val summary = "NativeExit time=" + exit.timestamp + " pid=" + exit.pid +
                " reason=" + exit.reason + " status=" + exit.status
            // A signaled exit can have an ANR text trace. Only CRASH_NATIVE carries a tombstone.
            val trace = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                try {
                    exit.traceInputStream?.use { NativeBacktrace.read(it, exit.pid) } ?: "trace=unavailable"
                } catch (failure: Exception) {
                    "trace=" + failure.javaClass.simpleName
                }
            } else "trace=unavailable"
            "$summary $trace"
        } catch (failure: Exception) {
            "NativeExit unavailable=" + failure.javaClass.simpleName
        }
    }
}

/** Bounded subset of AOSP system/core/debuggerd/proto/tombstone.proto.
 * Keep only module basenames and relative PCs. Skip memory, registers, messages and log buffers.
 */
internal object NativeBacktrace {
    private const val LIMIT = 4 * 1024 * 1024
    private const val MAX_FRAMES = 24
    private val library = Regex("[A-Za-z0-9_.+-]{1,96}[.](so|apk|oat|odex|dex)")

    fun read(stream: InputStream, pid: Int): String {
        val bytes = ByteArray(LIMIT)
        var size = 0
        while (size < LIMIT) {
            val count = stream.read(bytes, size, LIMIT - size)
            if (count <= 0) break
            size += count
        }
        if (size == LIMIT && stream.read() != -1) return "trace=too-large"
        return try {
            decode(ByteBuffer.wrap(bytes, 0, size), pid)
        } catch (_: IllegalArgumentException) {
            "trace=malformed"
        }
    }

    private fun decode(root: ByteBuffer, pid: Int): String {
        var process = 0L
        var tid = 0L
        var signal = 0L
        root.fields { tag, number, data ->
            when (tag) {
                40 -> process = number
                48 -> tid = number
                82 -> data!!.fields { key, value, _ -> if (key == 8) signal = value }
            }
        }
        if (process != pid.toLong()) return "trace=pid-mismatch"
        if (tid <= 0) return "trace=no-thread"
        val frames = ArrayList<String>()
        root.rewind()
        root.fields { tag, _, entry ->
            if (tag != 130 || frames.isNotEmpty()) return@fields
            var key = 0L
            var thread: ByteBuffer? = null
            entry!!.fields { field, number, data ->
                if (field == 8) key = number
                if (field == 18) thread = data
            }
            if (key == tid) thread?.fields { field, number, frame ->
                if (field == 8) require(number == tid)
                if (field == 34 && frames.size < MAX_FRAMES) frames.add(formatFrame(frame!!))
            }
        }
        if (frames.isEmpty()) return "trace=no-frames"
        return buildString {
            append("tid=$tid signal=$signal")
            frames.forEachIndexed { index, frame -> append("\n#$index $frame") }
        }
    }

    private fun formatFrame(frame: ByteBuffer): String {
        var pc = 0L
        var name = "?"
        frame.fields { tag, number, data ->
            if (tag == 8) pc = number
            if (tag == 50 && data!!.remaining() <= 1024) {
                val path = Charsets.UTF_8.decode(data).toString().substringAfterLast('/')
                if (library.matches(path)) name = path
            }
        }
        return "pc " + java.lang.Long.toHexString(pc) + " " + name
    }

    // Tags include wire type. Unknown fields are skipped within the enclosing message only.
    private inline fun ByteBuffer.fields(consume: (Int, Long, ByteBuffer?) -> Unit) {
        while (hasRemaining()) {
            val tag = varint()
            require(tag in 8..Int.MAX_VALUE.toLong())
            when (tag.toInt() and 7) {
                0 -> consume(tag.toInt(), varint(), null)
                1 -> position(position() + 8)
                2 -> {
                    val length = varint()
                    require(length in 0..remaining().toLong())
                    val data = slice()
                    data.limit(length.toInt())
                    position(position() + length.toInt())
                    consume(tag.toInt(), 0L, data)
                }
                5 -> position(position() + 4)
                else -> throw IllegalArgumentException()
            }
        }
    }

    private fun ByteBuffer.varint(): Long {
        var value = 0L
        for (shift in 0..63 step 7) {
            require(hasRemaining())
            val byte = get().toInt() and 255
            require(shift < 63 || byte <= 1)
            value = value or ((byte and 127).toLong() shl shift)
            if (byte < 128) return value
        }
        throw IllegalArgumentException()
    }
}
