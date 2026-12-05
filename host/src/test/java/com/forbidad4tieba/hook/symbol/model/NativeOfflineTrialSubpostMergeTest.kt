package com.forbidad4tieba.hook.symbol.model

import com.squareup.wire.Wire
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.lang.reflect.InvocationTargetException
import tbclient.PbContent
import tbclient.SubPostList
import tbclient.User
import tbclient.UserShowInfo

class NativeOfflineTrialSubpostMergeTest {
    private val loader = SubPostList::class.java.classLoader!!
    private val codec = NativeOfflineSubpostProtocol(loader, NativeOfflinePbContentImages(loader))

    @Test fun richerRevisitFillsMissingContentTimeAndInlineAuthorIdentity() {
        val existing = SubPostList.Builder().apply {
            id = 7L
            time = 0
            content = emptyList()
            retained = "first capture"
        }.build(false)
        val incoming = SubPostList.Builder().apply {
            id = 7L
            time = 100
            content = listOf(text("saved reply"))
            author = richAuthor()
        }.build(false)

        val merged = merge(existing, incoming)

        assertEquals(listOf("saved reply"), merged.content?.map { it.text })
        assertEquals(100, merged.time)
        assertEquals(42L, merged.author_id)
        assertEquals("Nickname", merged.author?.name_show)
        assertEquals("first capture", merged.retained)
    }

    @Test fun thinnerRevisitKeepsSavedFieldsAndRichAuthorWhileFillingMissingPortrait() {
        val existing = SubPostList.Builder().apply {
            id = 7L
            time = 100
            content = listOf(text("saved reply"))
            author = richAuthor()
            retained = "first capture"
        }.build(false)
        val incoming = SubPostList.Builder().apply {
            id = 7L
            time = 0
            content = emptyList()
            author = User.Builder().apply {
                id = 42L
                name_show = "fallback"
                portrait = "new portrait"
            }.build(false)
        }.build(false)

        val merged = merge(existing, incoming)

        assertEquals(listOf("saved reply"), merged.content?.map { it.text })
        assertEquals(100, merged.time)
        assertEquals(42L, merged.author_id)
        assertEquals("Nickname", merged.author?.name_show)
        assertEquals("rich author", merged.author?.user_show_info?.label)
        assertEquals("new portrait", merged.author?.portrait)
        assertEquals("first capture", merged.retained)
    }

    @Test fun populatedReplyFieldsStayWithTheirOriginalAuthorIdentity() {
        val existing = SubPostList.Builder().apply {
            id = 7L
            time = 100
            content = listOf(text("saved reply"))
            author_id = 42L
            retained = "first capture"
        }.build(false)
        val incoming = SubPostList.Builder().apply {
            id = 7L
            time = 200
            content = listOf(text("conflicting reply"))
            author_id = 42L
            author = richAuthor()
        }.build(false)

        val merged = merge(existing, incoming)

        assertEquals(listOf("saved reply"), merged.content?.map { it.text })
        assertEquals(100, merged.time)
        assertEquals(42L, merged.author_id)
        assertEquals("Nickname", merged.author?.name_show)
        assertEquals("first capture", merged.retained)
    }

    @Test fun differentReplyIdentitiesCannotBeMerged() {
        val existing = SubPostList.Builder().apply { id = 7L }.build(false)
        val incoming = SubPostList.Builder().apply { id = 8L }.build(false)

        assertThrows(IllegalArgumentException::class.java) {
            codec.mergeSubpostBytes(existing.toByteArray(), incoming.toByteArray())
        }
    }

    @Test fun revisitAddsLongFlagOnlyToMatchingSavedPhoto() {
        val existing = SubPostList.Builder().apply {
            id = 7L
            content = listOf(text("saved body"), photo("same"), photo("retained"))
        }.build(false)
        val incoming = SubPostList.Builder().apply {
            id = 7L
            content = listOf(photo("other", long = true), photo("same", long = true), text("new body"))
        }.build(false)

        val merged = merge(existing, incoming)

        assertEquals(existing.content?.map { it.text to it.src }, merged.content?.map { it.text to it.src })
        assertEquals(listOf(null, 1, 0), merged.content?.map { it.is_long_pic })
        assertArrayEquals(merged.toByteArray(), codec.mergeSubpostBytes(merged.toByteArray(), existing.toByteArray()))
    }

    @Test fun revisitedContentRepairsAnUnreadableSavedReply() {
        val incoming = SubPostList.Builder().apply {
            id = 7L
            content = listOf(text("revisited body"))
        }.build(false).toByteArray()

        assertArrayEquals(incoming, codec.mergeSubpostBytes(byteArrayOf(0x80.toByte()), incoming))
    }

    @Test fun thinRevisitDoesNotOverwriteAnUnreadableSavedReply() {
        val stored = byteArrayOf(0x80.toByte())
        val incoming = SubPostList.Builder().apply { id = 7L }.build(false).toByteArray()

        assertArrayEquals(stored, codec.mergeSubpostBytes(stored, incoming))
    }

    @Test fun unreadableIncomingReplyCannotRepairAStoredReply() {
        val stored = byteArrayOf(0x80.toByte())

        assertThrows(InvocationTargetException::class.java) {
            codec.mergeSubpostBytes(stored, byteArrayOf(0x81.toByte()))
        }
    }

    private fun merge(existing: SubPostList, incoming: SubPostList): SubPostList {
        val bytes = codec.mergeSubpostBytes(existing.toByteArray(), incoming.toByteArray())
        return Wire(emptyArray()).parseFrom(bytes, SubPostList::class.java) as SubPostList
    }

    private fun richAuthor(): User = User.Builder().apply {
        id = 42L
        name_show = "Nickname"
        user_show_info = UserShowInfo("rich author")
        level_id = 12
    }.build(false)

    private fun text(value: String): PbContent = PbContent.Builder().apply {
        type = 0
        text = value
    }.build(false)

    private fun photo(name: String, long: Boolean = false): PbContent = PbContent.Builder().apply {
        type = 3
        src = "https://example.org/$name.jpg"
        is_long_pic = if (long) 1 else 0
    }.build(false)
}
