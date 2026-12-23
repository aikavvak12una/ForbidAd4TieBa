package com.forbidad4tieba.hook.feature.ui

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A bounded read window for file uploads. Edits arrive in order, so only the
 * current unchanged range needs to be retained, regardless of image size. */
internal class ImageContainer private constructor(
    private val source: RandomAccessFile?,
    private val buffer: ByteArray,
    val size: Int,
    private val destination: File?,
) : AutoCloseable {
    constructor(bytes: ByteArray) : this(null, bytes, bytes.size, null)
    constructor(file: RandomAccessFile, destination: File) : this(
        file, ByteArray(64 * 1024), Math.toIntExact(file.length()), destination,
    )

    private var windowStart = 0
    private var windowEnd = if (source == null) size else 0
    private var copiedUntil = 0
    private var sizeDelta = 0
    private var output: OutputStream? = null
    private var webpFlagsOffset: Int? = null
    private var webpFlags = 0
    val modified: Boolean get() = output != null

    operator fun get(index: Int): Byte {
        if (index < windowStart || index >= windowEnd) {
            require(index in 0 until size)
            val file = requireNotNull(source)
            file.seek(index.toLong())
            windowStart = index
            windowEnd = index + minOf(buffer.size, size - index)
            file.readFully(buffer, 0, windowEnd - index)
        }
        return buffer[index - windowStart]
    }

    fun fourcc(offset: Int): String = String(ByteArray(4) { get(offset + it) }, Charsets.US_ASCII)

    fun matches(offset: Int, bytes: ByteArray): Boolean =
        offset >= 0 && offset <= size - bytes.size && bytes.indices.all { get(offset + it) == bytes[it] }

    fun outputOffset(offset: Int): Int = Math.addExact(offset, sizeDelta)

    private fun writer(): OutputStream = output ?: (
        destination?.outputStream()?.buffered() ?: ByteArrayOutputStream()
    ).also { output = it }

    private fun copyUntil(end: Int) {
        val sink = writer()
        while (copiedUntil < end) {
            get(copiedUntil) // Load the window containing the next range.
            val count = minOf(windowEnd, end) - copiedUntil
            sink.write(buffer, copiedUntil - windowStart, count)
            copiedUntil += count
        }
    }

    fun replace(start: Int, end: Int, bytes: ByteArray = EMPTY) {
        require(start >= copiedUntil && start <= end && end <= size)
        if (end - start == bytes.size && matches(start, bytes)) return
        copyUntil(start)
        writer().write(bytes)
        copiedUntil = end
        sizeDelta = Math.addExact(sizeDelta, bytes.size - (end - start))
    }

    fun updateWebpHeader(flagOffset: Int, oldFlags: Int, newFlags: Int) {
        if (!modified && oldFlags == newFlags) return
        writer()
        webpFlagsOffset = flagOffset
        webpFlags = newFlags
    }

    fun finish(): ByteArray? {
        val sink = output ?: return if (source == null) buffer else null
        copyUntil(size)
        sink.close()
        val bytes = (sink as? ByteArrayOutputStream)?.toByteArray()
        val flagOffset = webpFlagsOffset
        if (flagOffset != null) {
            val length = outputOffset(size) - 8
            if (bytes != null) {
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, length)
                if (flagOffset >= 0) bytes[flagOffset] = webpFlags.toByte()
            } else {
                RandomAccessFile(requireNotNull(destination), "rw").use { file ->
                    file.seek(4)
                    file.writeInt(Integer.reverseBytes(length))
                    if (flagOffset >= 0) {
                        file.seek(flagOffset.toLong())
                        file.write(webpFlags)
                    }
                }
            }
        }
        return bytes
    }

    override fun close() {
        output?.close()
    }

    private companion object {
        val EMPTY = ByteArray(0)
    }
}
