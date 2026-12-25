package com.forbidad4tieba.hook.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeExitDiagnosticsTest {
    private fun field(tag: Int, value: ByteArray): ByteArray {
        require(value.size < 128)
        val key = if (tag >= 128) byteArrayOf(tag.toByte(), 1) else byteArrayOf(tag.toByte())
        return key + value.size.toByte() + value
    }

    private fun thread(tid: Int, path: String): ByteArray {
        val frame = byteArrayOf(8, 0x23) + field(50, path.toByteArray())
        val body = byteArrayOf(8, tid.toByte()) + field(34, frame) + field(42, "private".toByteArray())
        return field(130, field(18, body) + byteArrayOf(8, tid.toByte()))
    }

    @Test fun selectsFaultingThreadEvenWhenMapComesFirstAndDropsPrivateFields() {
        val proto = thread(1, "other.so") + thread(7, "/data/user/0/private/libfoo.so") +
            byteArrayOf(40, 1, 48, 7, 82, 2, 8, 11) + field(114, "private".toByteArray())
        assertEquals("tid=7 signal=11\n#0 pc 23 libfoo.so",
            NativeBacktrace.read(proto.inputStream(), 1))
        assertEquals("trace=pid-mismatch", NativeBacktrace.read(proto.inputStream(), 2))
    }

    @Test fun limitsOutputAndRedactsUnknownMappingNames() {
        val body = byteArrayOf(8, 7) + (1..30).map { field(34, byteArrayOf(8, 1)) }.reduce { a, b -> a + b }
        val entry = byteArrayOf(8, 7) + field(18, body)
        val proto = byteArrayOf(40, 1, 48, 7) + field(130, entry)
        assertEquals(25, NativeBacktrace.read(proto.inputStream(), 1).lines().size)
        val anonymous = byteArrayOf(40, 1, 48, 7) + thread(7, "user-data")
        assertTrue(NativeBacktrace.read(anonymous.inputStream(), 1).endsWith("pc 23 ?"))
    }

    @Test fun missingTruncatedAndOversizedDataCannotProduceAnInventedFrame() {
        assertEquals("trace=no-frames", NativeBacktrace.read(byteArrayOf(40, 1, 48, 2).inputStream(), 1))
        for (bad in listOf(byteArrayOf(40, 1, 48, 1, 82, 9), ByteArray(11) { -1 },
            ByteArray(4 * 1024 * 1024 + 1))) {
            assertTrue(NativeBacktrace.read(bad.inputStream(), 1).startsWith("trace="))
        }
    }
}
