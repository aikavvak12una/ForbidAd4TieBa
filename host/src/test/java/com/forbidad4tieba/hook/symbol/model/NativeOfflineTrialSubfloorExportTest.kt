package com.forbidad4tieba.hook.symbol.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tbclient.PbContent
import tbclient.PbFloor.DataRes
import tbclient.Post
import tbclient.SubPostList
import tbclient.ThreadInfo
import tbclient.User

class NativeOfflineTrialSubfloorExportTest {
    @Test
    fun richTextUsesMentionIdentityAndKeepsPlainTextWhenTheTargetIsMissing() {
        val codec = NativeOfflinePbContentImages(tbclient.PbContent::class.java.classLoader!!)
        fun mention(id: Long?, token: String?) = tbclient.PbContent.Builder().apply {
            type = 4
            text = "@昵称"
            uid = id
            portrait = token
            link = "https://example.test/unrelated"
        }.build(false)
        assertEquals(listOf(NativeOfflineTrialExportBlock.Text("@昵称", NativeOfflineTrialLink.User(42))),
            codec.exportBlocks(mention(42, "tb.1.example")))
        assertEquals(listOf(NativeOfflineTrialExportBlock.Text("@昵称", NativeOfflineTrialLink.Portrait.parse("tb.1.example"))),
            codec.exportBlocks(mention(null, "tb.1.example")))
        assertEquals(listOf(NativeOfflineTrialExportBlock.Text("@昵称")), codec.exportBlocks(mention(null, null)))
        val site = tbclient.PbContent.Builder().apply {
            type = 1
            text = "网页"
            link = "https://example.test/page"
        }.build(false)
        assertEquals(listOf(NativeOfflineTrialExportBlock.Text("网页", NativeOfflineTrialLink.Web.parse("https://example.test/page"))),
            codec.exportBlocks(site))
    }

    @Test
    fun webLinkUnwrapsTiebaCheckUrlGatewayAndPreservesOtherLinks() {
        val target = "https://example.test/a+b/%E4%B8%AD%E6%96%87?k=1&v=%40ok#sec"
        val checkurl = "https://tieba.baidu.com/mo/q/checkurl?url=https%3A%2F%2Fexample.test%2Fa%2Bb%2F%25E4%25B8%25AD%25E6%2596%2587%3Fk%3D1%26v%3D%2540ok%23sec&urlrefer=d319c171a1202bbe8e2e0ba1730da3c1"
        val unwrapped = requireNotNull(NativeOfflineTrialLink.Web.parse(checkurl))
        assertEquals(target, unwrapped.uri.toASCIIString())
        assertEquals(unwrapped, NativeOfflineTrialLink.Web.parse(unwrapped.uri.toASCIIString()))

        val subCheckurl = "http://m.tieba.baidu.com/mo/q/checkurl/?url=https%3A%2F%2Fmp.weixin.qq.com%2Fs%2FLJ3uamNX&urlrefer=abc"
        assertEquals("https://mp.weixin.qq.com/s/LJ3uamNX", NativeOfflineTrialLink.Web.parse(subCheckurl)?.uri?.toASCIIString())

        val nestedTwice = "https://tieba.baidu.com/mo/q/checkurl?url=https%3A%2F%2Ftieba.baidu.com%2Fmo%2Fq%2Fcheckurl%3Furl%3Dhttps%253A%252F%252Fexample.org%252Fp%253Fx%253D1%26urlrefer%3D111&urlrefer=222"
        assertEquals("https://example.org/p?x=1", NativeOfflineTrialLink.Web.parse(nestedTwice)?.uri?.toASCIIString())

        val encodedPlus = "https://tieba.baidu.com/mo/q/checkurl?url=https%3A%2F%2Fexample.test%2Fa%2Bb&urlrefer=abc"
        assertEquals("https://example.test/a+b", NativeOfflineTrialLink.Web.parse(encodedPlus)?.uri?.toASCIIString())

        val unencodedPlus = "https://tieba.baidu.com/mo/q/checkurl?url=https%3A%2F%2Fexample.test%2Fa+b&urlrefer=abc"
        assertEquals(unencodedPlus, NativeOfflineTrialLink.Web.parse(unencodedPlus)?.uri?.toASCIIString())

        val encodedSpace = "https://tieba.baidu.com/mo/q/checkurl?url=https%3A%2F%2Fexample.test%2Fsearch%3Fq%3Dhello%2520world&urlrefer=abc"
        assertEquals("https://example.test/search?q=hello%20world", NativeOfflineTrialLink.Web.parse(encodedSpace)?.uri?.toASCIIString())

        var deep = "https://example.org/end"
        var retained = ""
        repeat(4) {
            val encoded = java.net.URLEncoder.encode(deep, "UTF-8")
            deep = "https://tieba.baidu.com/mo/q/checkurl?url=$encoded&urlrefer=deadbeef"
            if (it == 0) retained = deep
        }
        assertEquals(retained, NativeOfflineTrialLink.Web.parse(deep)?.uri?.toASCIIString())

        val tiebaSearch = "https://tieba.baidu.com/mo/q/hybrid-usergrow-search/searchGlobal/result?pageType=result&keyword=%E6%9C%B4%E5%90%A7"
        assertEquals(tiebaSearch, NativeOfflineTrialLink.Web.parse(tiebaSearch)?.uri?.toASCIIString())

        val nonHttpTarget = "https://tieba.baidu.com/mo/q/checkurl?url=javascript%3Aalert%281%29&urlrefer=abc"
        val kept = requireNotNull(NativeOfflineTrialLink.Web.parse(nonHttpTarget))
        assertEquals(nonHttpTarget, kept.uri.toASCIIString())
    }
    private val protocol = NativeOfflineSubfloorProtocol(DataRes::class.java.classLoader!!)

    @Test fun onlyExplicitHotResponsesPublishTheirPageNumber() {
        assertEquals(3, capture(currentTab = 2, pageNumber = 3).hotPage)
        assertEquals(null, capture(currentTab = 0, pageNumber = 3).hotPage)
        assertEquals(null, capture(currentTab = 2, pageNumber = 0).hotPage)
        assertEquals(null, capture().hotPage)
    }

    @Test fun extractedMetadataExportsSavedSubpostsWithoutBecomingACompletePage() {
        val extracted = capture()
        val exported = protocol.exportPosts(extracted.metaProto, "555", "10", sources(extracted), emptyList())

        assertEquals(7L, exported.single().postId)
        assertEquals("Nickname", exported.single().author?.nickname)
        assertEquals(listOf(NativeOfflineTrialExportBlock.Text("saved reply")), exported.single().content)
        assertThrows(IllegalArgumentException::class.java) {
            protocol.decode(extracted.metaProto, "555", "10")
        }

    }

    @Test fun metadataParentAndThreadRemainRequiredForExport() {
        val extracted = capture()
        for ((threadId, parentId) in listOf("999" to "10", "555" to "99")) {
            assertThrows(IllegalArgumentException::class.java) {
                protocol.exportPosts(extracted.metaProto, threadId, parentId, sources(extracted), emptyList())
            }

        }
    }

    @Test fun metadataWithoutAThreadIdentityCannotBeExported() {
        val extracted = capture()
        val incomplete = DataRes.Builder().apply {
            post = Post.Builder().apply { id = 10L }.build(false)
            subpost_list = emptyList()
        }.build(false).toByteArray()

        assertThrows(IllegalArgumentException::class.java) {
            protocol.exportPosts(incomplete, "555", "10", sources(extracted), emptyList())
        }

    }

    private fun capture(
        parentContent: List<PbContent> = emptyList(),
        replyContent: List<PbContent> = listOf(PbContent.Builder().apply { type = 0; text = "saved reply" }.build(false)),
        currentTab: Int? = null,
        pageNumber: Int? = null,
    ): NativeOfflineTrialSubfloorTargets.ExtractedPage {
        val reply = SubPostList.Builder().apply {
            id = 7L
            time = 100
            author = User.Builder().apply {
                id = 42L
                name_show = "Nickname"
            }.build(false)
            content = replyContent
        }.build(false)
        val data = DataRes.Builder().apply {
            current_tab = currentTab
            page = tbclient.Page.Builder().apply { current_page = pageNumber }.build(false)
            post = Post.Builder().apply { id = 10L; tid = 555L; content = parentContent }.build(false)
            thread = ThreadInfo.Builder().apply { id = 555L }.build(false)
            subpost_list = listOf(reply)
        }.build(false)
        val page = requireNotNull(protocol.accept(data, "555"))
        return protocol.extractPage(page)
    }

    private fun sources(extracted: NativeOfflineTrialSubfloorTargets.ExtractedPage): List<NativeOfflineTrialExportPostInput> =
        extracted.subposts.map { NativeOfflineTrialExportPostInput(it.subpostId, 0, it.createdAt, it.authorId, it.proto) }
}
