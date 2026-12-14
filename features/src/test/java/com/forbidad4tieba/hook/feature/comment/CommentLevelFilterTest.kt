package com.forbidad4tieba.hook.feature.comment

import com.forbidad4tieba.hook.config.CommentLevelFilterSettings
import com.forbidad4tieba.hook.config.KeywordRules
import com.forbidad4tieba.hook.symbol.model.CommentProtocol
import com.forbidad4tieba.hook.symbol.model.NestMoreProtocol
import java.util.Collections
import java.util.LinkedList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tbclient.NestMore.NestMoreResIdl
import tbclient.PbContent
import tbclient.PbPage.DataRes
import tbclient.Post
import tbclient.SubPost
import tbclient.SubPostList
import tbclient.User

class CommentLevelFilterTest {
    private val filter = CommentLevelFilter(CommentProtocol(javaClass.classLoader!!))
    private val settings = CommentLevelFilterSettings(true, 5, false, false)

    @Test
    fun thresholdKeepsEqualityHidesUnknownLevelsAndDisabledPassesIdentity() {
        val data = page(post(4), post(5), post(6), post(null), post(0), post(-1))
        val result = apply(data)

        assertEquals(listOf(5, 6), result.post_list!!.map { it.author!!.level_id })
        assertSame(data, apply(data, settings.copy(enabled = false)))
        assertSame(data.page, result.page)
        assertSame(result, apply(result))

        val minimumOne = settings.copy(minimumLevel = 1)
        val ungraded = page(post(null), post(0), post(-1), post(1), post(18))
        assertEquals(listOf(1, 18), apply(ungraded, minimumOne).post_list!!.map { it.author!!.level_id })
    }

    @Test
    fun nestedSkipAndKeepWithRepliesRespectTheOriginalCardContext() {
        val replies = listOf(child(null), child(1), child(5))
        val low = post(null, replies.size, replies)
        val high = post(5, replies.size, replies)
        val skip = settings.copy(skipNested = true)

        val result = apply(page(low, high), skip)
        assertEquals(listOf(high), result.post_list)
        assertSame(high, result.post_list!!.single())
        assertSame(high, apply(page(low, high), skip.copy(keepWithReplies = true)).post_list!!.last())

        val expanded = tbclient.PbFloor.DataRes.Builder().apply {
            post = low
            subpost_list = replies
            subpost_num = 40
            page = Any()
        }.build(false)
        assertSame(expanded, filter.filter(expanded, true, skip))
        assertEquals(
            listOf(5),
            (filter.filter(expanded, true, settings) as tbclient.PbFloor.DataRes)
                .subpost_list!!.map { it.author!!.level_id },
        )
    }

    @Test
    fun everyCommentSurfaceUsesThePolicyAndPreservesItsContext() {
        val low = post(2, id = 20)
        val high = post(6, id = 21)
        val data = DataRes.Builder(page(high)).apply {
            first_floor_post = high
            hot_post_list = tbclient.PbHotPost.Builder().apply {
                post_list = listOf(low, high)
                hot_post_list = listOf(low)
            }.build(false)
            top_agree_post_list = tbclient.PbTopAgreePost.Builder().apply {
                post_list = listOf(low, high)
            }.build(false)
            top_answer = low
        }.build(false)
        val result = apply(data)

        assertSame(high, result.first_floor_post)
        assertEquals(listOf(high), result.hot_post_list!!.post_list)
        assertTrue(result.hot_post_list!!.hot_post_list!!.isEmpty())
        assertEquals(listOf(high), result.top_agree_post_list!!.post_list)
        assertNull(result.top_answer)
        assertSame(data.post_list, result.post_list)

        val expanded = tbclient.PbFloor.DataRes.Builder().apply {
            post = post(1, 3, listOf(child(2)))
            subpost_list = listOf(child(4), child(5), child(null))
            subpost_num = 40
            page = Any()
        }.build(false)
        val expandedResult = filter.filter(
            expanded,
            true,
            settings.copy(keepWithReplies = true),
        ) as tbclient.PbFloor.DataRes
        assertEquals(listOf(5), expandedResult.subpost_list!!.map { it.author!!.level_id })
        assertEquals(expanded.post!!.id, expandedResult.post!!.id)
        assertEquals(40, expandedResult.subpost_num)
        assertSame(expanded.page, expandedResult.page)
    }

    @Test
    fun sequentialListsKeepTheUnchangedPrefixWithoutIndexedReads() {
        val prefix = List(256) { post(6, id = it.toLong() + 100) }
        val source = object : LinkedList<Post>(prefix + post(2)) {
            override fun get(index: Int): Post = error("Sequential list must be traversed by iterator")
        }
        val data = DataRes.Builder().apply { post_list = source }.build(false)

        assertEquals(prefix, apply(data).post_list)
        source.removeLast()
        assertSame(data, apply(data))
    }

    @Test
    fun contentKeywordAndUserIdFilterCommentsAndSubfloorsIgnoringLevelBypassFlags() {
        val spamChild = child(level = 10, authorId = 20, texts = listOf("Buy ", "SPAM now"))
        val blockedUserChild = child(level = 12, authorId = 99, texts = listOf("normal subfloor"))
        val cleanChild = child(level = 10, authorId = 21, texts = listOf("hello"))

        val firstFloor = post(
            level = 1,
            count = 3,
            children = listOf(spamChild, blockedUserChild, cleanChild),
            id = 1,
            floor = 1,
            authorId = 99,
            texts = listOf("SPAM in thread body"),
        )
        val keywordWithReplies = post(
            level = 10,
            count = 1,
            children = listOf(cleanChild),
            id = 2,
            authorId = 10,
            texts = listOf("contains ", "Spam"),
        )
        val blockedUserWithReplies = post(
            level = 10,
            count = 1,
            children = listOf(cleanChild),
            id = 3,
            authorId = 99,
            texts = listOf("normal comment"),
        )
        val cleanPost = post(
            level = 10,
            count = 3,
            children = listOf(spamChild, blockedUserChild, cleanChild),
            id = 4,
            authorId = 11,
            texts = listOf("ordinary"),
        )

        val keywordAndUserSettings = CommentLevelFilterSettings(
            enabled = true,
            minimumLevel = 5,
            keepWithReplies = true,
            skipNested = true,
            contentKeywords = KeywordRules.parse("spam"),
            blockedUserIds = setOf(99L),
        )
        val data = DataRes.Builder(page(firstFloor, keywordWithReplies, blockedUserWithReplies, cleanPost)).apply {
            first_floor_post = firstFloor
        }.build(false)
        val result = apply(data, keywordAndUserSettings)

        // Floor 1 body survives even when matching keyword & blocked user, while its inline subfloors are filtered.
        assertEquals(listOf(1L, 4L), result.post_list!!.map { it.id })
        assertEquals(listOf(21L), result.post_list!!.first().sub_post_list!!.sub_post_list!!.map { it.author_id })
        assertEquals(listOf(21L), result.post_list!!.last().sub_post_list!!.sub_post_list!!.map { it.author_id })
        assertEquals(listOf(21L), result.first_floor_post!!.sub_post_list!!.sub_post_list!!.map { it.author_id })

        // Expanded subfloor page still filters keywords and blocked users even when level skipNested=true and level enabled=false.
        val userOnlySettings = CommentLevelFilterSettings(
            enabled = false,
            minimumLevel = 5,
            keepWithReplies = true,
            skipNested = true,
            contentKeywords = KeywordRules.parse("spam"),
            blockedUserIds = setOf(99L),
        )
        val expanded = tbclient.PbFloor.DataRes.Builder().apply {
            post = cleanPost
            subpost_list = listOf(spamChild, blockedUserChild, cleanChild)
            subpost_num = 3
            page = Any()
        }.build(false)
        val expandedResult = filter.filter(expanded, true, userOnlySettings) as tbclient.PbFloor.DataRes
        assertEquals(listOf(21L), expandedResult.subpost_list!!.map { it.author_id })
        assertEquals(listOf(21L), expandedResult.post!!.sub_post_list!!.sub_post_list!!.map { it.author_id })
    }

    @Test
    fun anchorsReferToTheWholeCommentAndInlineOrExpandedReply() {
        val rules = settings.copy(enabled = false, skipNested = true,
            contentKeywords = KeywordRules.parse("字面", "^加[ .]{1,2}群$"))
        val hit = child(10, texts = listOf("加", " .群"))
        val keep = child(10, texts = listOf("禁止", "加 群"))
        val body = post(10, id = 1, floor = 1, texts = listOf("加 群"), children = listOf(hit, keep))
        val data = page(body, post(10, id = 2, texts = listOf("加 ", "群")),
            post(10, id = 3, texts = listOf("加 群", "是什么意思")), post(10, id = 4, texts = listOf("字", "面")))
        val filtered = apply(data, rules)
        assertEquals(listOf(1L, 3L), filtered.post_list!!.map { it.id })
        assertEquals(listOf(keep), filtered.post_list!!.first().sub_post_list!!.sub_post_list)
        val expanded = tbclient.PbFloor.DataRes.Builder().apply {
            subpost_list = listOf(hit, keep)
        }.build(false)
        val result = filter.filter(expanded, true, rules) as tbclient.PbFloor.DataRes
        assertEquals(listOf(keep), result.subpost_list)
    }

    @Test
    fun expandingMoreRepliesFiltersBothModesWithoutChangingThePageOrTheOriginalList() {
        val protocol = NestMoreProtocol(javaClass.classLoader!!)
        val literal = child(10, texts = listOf("推广"))
        val regex = child(10, texts = listOf("加", " .群"))
        val keep = child(1, texts = listOf("正常回复"))
        val page = Any()
        val response = NestMoreResIdl(tbclient.NestMore.DataRes(listOf(literal, regex, keep), page, 7))
        assertSame(response, filter.filterNestMore(response, protocol, KeywordRules.EMPTY))
        val rules = KeywordRules.parse("推广", "^加[ .]{1,2}群$")
        val filtered = filter.filterNestMore(response, protocol, rules) as NestMoreResIdl
        assertEquals(listOf(keep), filtered.data!!.post_list)
        assertSame(page, filtered.data.page)
        assertEquals(7, filtered.data.remaining)
        assertEquals(listOf(literal, regex, keep), response.data!!.post_list)
        assertSame(filtered, filter.filterNestMore(filtered, protocol, rules))
    }

    private fun pbTexts(texts: List<String>): List<PbContent> =
        texts.map { value -> PbContent.Builder().apply { text = value }.build(false) }

    private fun user(id: Long, level: Int?) = User.Builder().apply {
        this.id = id
        level_id = level
    }.build(false)

    private fun child(
        level: Int?,
        authorId: Long = 2,
        texts: List<String> = emptyList(),
    ) = SubPostList.Builder().apply {
        author = user(authorId, level)
        author_id = authorId
        content = pbTexts(texts)
    }.build(false)

    private fun post(
        level: Int?,
        count: Int = 0,
        children: List<SubPostList> = emptyList(),
        id: Long = 10,
        floor: Int = 2,
        authorId: Long = 1,
        texts: List<String> = emptyList(),
    ) = Post.Builder().apply {
        this.id = id
        this.floor = floor
        author = user(authorId, level)
        author_id = authorId
        content = pbTexts(texts)
        sub_post_number = count
        sub_post_list = SubPost.Builder().apply {
            sub_post_list = Collections.unmodifiableList(children)
        }.build(false)
    }.build(false)

    private fun page(vararg posts: Post) = DataRes.Builder().apply {
        post_list = Collections.unmodifiableList(posts.toList())
        page = Any()
    }.build(false)

    private fun apply(data: DataRes, value: CommentLevelFilterSettings = settings) =
        filter.filter(data, false, value) as DataRes
}
