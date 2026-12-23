package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialAuthorBadge
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialAuthorDetails
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLink
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeOfflineThreadExportArchiveTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun galleryLoadsImagesFromUnrenderedMainAndSubfloorPagesOnlyWhenOpened() {
        val images = (1..4).map { index ->
            NativeOfflineThreadExportArchive.Asset("images/$index.jpg", temporary.newFile("$index.jpg").apply { writeBytes(byteArrayOf(1)) })
        }
        fun image(index: Int) = listOf(NativeOfflineThreadExportArchive.ContentBlock.Image(images[index - 1]))
        val posts = (1..65).map { floor ->
            NativeOfflineThreadExportArchive.Post(floor.toString(), floor, floor.toLong(),
                content = when (floor) { 1 -> image(1); 29 -> image(2); 61 -> image(3); else -> emptyList() },
                authorId = if (floor == 1 || floor == 61) 7L else 8L)
        }
        val children = (1..25).map { index ->
            NativeOfflineThreadExportArchive.Post((100L + index).toString(), null, index.toLong(),
                content = if (index == 25) image(4) else emptyList(), authorId = 7L)
        }
        val reads = ArrayList<List<Long>>()
        val subfloorReads = ArrayList<Int>()
        val document = NativeOfflineThreadExportArchive.readerDocument(
            NativeOfflineThreadExportArchive.ThreadMetadata("77", "标题", "测试", 1L, 2L),
            posts.map { NativeOfflineTrialTargets.PostOrderHint(it.postId.toLong(), it.floor!!, it.createdAt.toInt(), it.authorId) },
            subfloors = NativeOfflineThreadExportArchive.ReaderSubfloors(mapOf(29L to 25)) { _, _, offset, limit ->
                subfloorReads += offset
                NativeOfflineThreadExportArchive.ReaderSubfloorPage(posts[28], children.drop(offset).take(limit), false)
            },
        ) { ids ->
            reads += ids
            NativeOfflineThreadExportArchive.ReaderPage(ids.map { posts[it.toInt() - 1] }, false)
        }
        val page = requireNotNull(document.render(document.startPath))
        assertEquals(listOf((1L..25L).toList()), reads)
        assertTrue(subfloorReads.isEmpty())
        val route = Regex("href=\"([^\"]+)\" class=\"image-link\"").find(page)!!.groupValues[1]
        requireNotNull(document.render(route))
        assertEquals("1/4", document.screen(route)?.title)
        assertEquals(listOf(0, 24), subfloorReads)
        val shown = ArrayList<File>()
        var current: String? = route
        while (current != null) {
            val photo = requireNotNull(document.photo(current))
            shown += photo.file
            current = photo.next
        }
        assertEquals(images.map { it.file }, shown)
        val ownerRoute = requireNotNull(document.photo(route)?.author)
        requireNotNull(document.render(ownerRoute))
        assertEquals("1/3", document.screen(ownerRoute)?.title)
        assertEquals(images[2].file, document.photo(requireNotNull(document.photo(ownerRoute)?.next))?.file)
        val readsAfterOpen = reads.size
        document.screen(ownerRoute)
        document.photo(ownerRoute)
        document.acceptsPage(ownerRoute)
        assertEquals(readsAfterOpen, reads.size)
        document.close()
        assertNull(document.render(route))
        assertNull(document.photo(route))
        assertTrue(document.images.isEmpty())
    }

    @Test
    fun photoPagesBoundThePreparedWindowAndKeepTheirSelectedScope() {
        val posts = (1..5).map { index ->
            val asset = NativeOfflineThreadExportArchive.Asset("images/$index.jpg",
                temporary.newFile("$index.jpg").apply { writeBytes(byteArrayOf(1)) })
            NativeOfflineThreadExportArchive.Post(index.toString(), index, 0L,
                content = listOf(NativeOfflineThreadExportArchive.ContentBlock.Image(asset)),
                authorId = if (index % 2 == 1) 7L else 8L)
        }
        val document = readerDocument(NativeOfflineThreadExportArchive.ThreadArchive(
            NativeOfflineThreadExportArchive.ThreadMetadata("77", "标题", "测试", 1L, 2L), posts))
        val body = requireNotNull(document.render(document.startPath))
        val route = Regex("href=\"([^\"]+)\" class=\"image-link\"").find(body)!!.groupValues[1]
        fun paths(page: String) = Regex("data-path=\"([^\"]+)\"").findAll(page).map { it.groupValues[1] }.toList()
        val first = requireNotNull(document.render(route))
        val secondRoute = requireNotNull(document.photo(route)?.next)
        assertEquals(listOf(route, secondRoute, requireNotNull(document.photo(secondRoute)?.next)), paths(first))
        assertTrue(first.contains("data-current=\"0\""))
        val middleRoute = requireNotNull(document.photo(requireNotNull(document.photo(route)?.next))?.next)
        val middle = requireNotNull(document.render(middleRoute))
        val middlePhoto = requireNotNull(document.photo(middleRoute))
        val lastRoute = requireNotNull(document.photo(requireNotNull(middlePhoto.next))?.next)
        assertEquals(listOf(route, middlePhoto.previous, middleRoute, middlePhoto.next, lastRoute), paths(middle))
        assertEquals(5, Regex("<img ").findAll(middle).count())
        assertTrue(middle.contains("data-current=\"2\""))
        val chunk = org.json.JSONObject(requireNotNull(document.render(middleRoute, fragment = true)))
        assertEquals(2, chunk.getInt("current"))
        val panes = chunk.getJSONArray("panes")
        assertEquals(paths(middle), (0 until panes.length()).map { panes.getJSONObject(it).getString("path") })
        assertTrue((0 until panes.length()).all { panes.getJSONObject(it).getString("source") in document.images })
        assertEquals(listOf(middleRoute, document.photo(lastRoute)?.previous, lastRoute), paths(requireNotNull(document.render(lastRoute))))
        val ownerRoute = requireNotNull(middlePhoto.author)
        val ownerPaths = paths(requireNotNull(document.render(ownerRoute)))
        assertEquals(3, ownerPaths.size)
        assertTrue(ownerPaths.all { it.startsWith("/photo/author/") && document.acceptsPage(it) })
        assertTrue(ownerPaths.all { document.photo(it)?.file?.name in setOf("1.jpg", "3.jpg", "5.jpg") })
        document.close()
    }

    @Test
    fun readerUsesChronologicalLocalFloorsInEverySortWithoutChangingSavedBodies() {
        val posts = listOf(
            NativeOfflineThreadExportArchive.Post("1", 1, 1L, content = emptyList()),
            NativeOfflineThreadExportArchive.Post("2", 0, 2L, content = emptyList()),
            NativeOfflineThreadExportArchive.Post("3", 5, 3L, content = emptyList()),
        )
        val document = NativeOfflineThreadExportArchive.readerDocument(
            NativeOfflineThreadExportArchive.ThreadMetadata("77", "标题", "测试", 1L, 2L),
            listOf(NativeOfflineTrialTargets.PostOrderHint(1L, 1, 1, null), NativeOfflineTrialTargets.PostOrderHint(2L, 9, 2, null),
                NativeOfflineTrialTargets.PostOrderHint(3L, 5, 3, null)),
            hotOrders = listOf(NativeOfflineTrialTargets.HotOrder(false, 3, 1, 1)),
        ) { ids -> NativeOfflineThreadExportArchive.ReaderPage(ids.map { id -> posts.single { it.postId.toLong() == id } }, false) }
        listOf("asc", "desc", "hot").forEach { mode ->
            val html = requireNotNull(document.render("/page/$mode/all/1.html"))
            fun article(id: Int) = html.substringAfter("<article id=\"post-$id\"").substringBefore("</article>")
            assertTrue(article(2).contains(">第2楼</span>"))
            assertTrue(article(3).contains(">第3楼</span>"))
        }
        assertEquals(listOf(1, 0, 5), posts.map { it.floor })
    }

    @Test
    fun galleryDeduplicatesSharedImagesWithoutLosingAnOriginalOrItsAuthorScope() {
        val full = temporary.newFile("full.jpg").apply { writeBytes(byteArrayOf(1)) }
        val small = temporary.newFile("small.jpg").apply { writeBytes(byteArrayOf(2)) }
        val rich = NativeOfflineThreadExportArchive.Asset("images/shared.jpg", small,
            original = NativeOfflineThreadExportArchive.Asset("images/full.jpg", full))
        val plain = NativeOfflineThreadExportArchive.Asset("images/shared.jpg", small)
        val posts = listOf(rich, plain).mapIndexed { index, asset ->
            NativeOfflineThreadExportArchive.Post((index + 1).toString(), index + 1, 0L,
                content = listOf(NativeOfflineThreadExportArchive.ContentBlock.Image(asset)), authorId = 7L)
        }
        val document = readerDocument(NativeOfflineThreadExportArchive.ThreadArchive(
            NativeOfflineThreadExportArchive.ThreadMetadata("77", "标题", "测试", 1L, 2L), posts))
        val html = requireNotNull(document.render(document.startPath))
        val route = Regex("href=\"([^\"]+)\" class=\"image-link\"").find(html)!!.groupValues[1]
        requireNotNull(document.render(route))
        assertEquals("1/1", document.screen(route)?.title)
        assertEquals(full, document.photo(route)?.file)
        assertNull(document.photo(route)?.next)
        assertTrue(document.acceptsPage(requireNotNull(document.photo(route)?.author)))
    }

    @Test
    fun closingDuringGalleryReadRejectsPublicationAndStopsFollowingBatches() {
        val image = NativeOfflineThreadExportArchive.Asset("images/photo.jpg",
            temporary.newFile("photo.jpg").apply { writeBytes(byteArrayOf(1)) })
        val posts = (1..60).map { floor -> NativeOfflineThreadExportArchive.Post(floor.toString(), floor, 0L,
            content = if (floor == 1) listOf(NativeOfflineThreadExportArchive.ContentBlock.Image(image)) else emptyList()) }
        var closeOnRead = false
        var reads = 0
        lateinit var document: NativeOfflineThreadExportArchive.ReaderDocument
        document = readerDocument(NativeOfflineThreadExportArchive.ThreadArchive(
            NativeOfflineThreadExportArchive.ThreadMetadata("77", "标题", "测试", 1L, 2L), posts), onRead = {
            reads++
            if (closeOnRead) document.close()
        })
        val html = requireNotNull(document.render(document.startPath))
        val route = Regex("href=\"([^\"]+)\" class=\"image-link\"").find(html)!!.groupValues[1]
        closeOnRead = true
        assertNull(document.render(route))
        assertEquals(2, reads)
        assertNull(document.photo(route))
        assertTrue(document.images.isEmpty())
    }

    @Test
    fun closingDuringAssetValidationCannotRegisterFilesAfterReaderCleanup() {
        val source = temporary.newFile("closing.jpg").apply { writeBytes(byteArrayOf(1)) }
        var closeOnValidation = false
        lateinit var document: NativeOfflineThreadExportArchive.ReaderDocument
        val file = object : File(source.path) {
            override fun canRead(): Boolean {
                if (closeOnValidation) document.close()
                return super.canRead()
            }
        }
        val post = NativeOfflineThreadExportArchive.Post("1", 1, 0L,
            content = listOf(NativeOfflineThreadExportArchive.ContentBlock.Image(
                NativeOfflineThreadExportArchive.Asset("images/closing.jpg", file))))
        document = readerDocument(NativeOfflineThreadExportArchive.ThreadArchive(
            NativeOfflineThreadExportArchive.ThreadMetadata("77", "title", "forum", 1L, 2L), listOf(post)))
        val body = requireNotNull(document.render(document.startPath))
        val route = Regex("href=\"([^\"]+)\" class=\"image-link\"").find(body)!!.groupValues[1]
        closeOnValidation = true
        assertNull(document.render(route))
        assertNull(document.photo(route))
        assertTrue(document.images.isEmpty())
    }

    @Test
    fun readerLoadsOnlyTheRequestedPageAndLinksOnlyLocalImages() {
        val original = temporary.newFile("original.jpg").apply { writeBytes(byteArrayOf(1)) }
        val preview = temporary.newFile("preview.png").apply { writeBytes(byteArrayOf(2)) }
        val image = NativeOfflineThreadExportArchive.Asset(
            "images/original.jpg", original, NativeOfflineThreadExportArchive.Asset("previews/preview.png", preview),
        )
        val externalMarkup = "<img src=\"https://example.invalid/tracker.png\">"
        val posts = (1..65).map { floor ->
            NativeOfflineThreadExportArchive.Post(
                postId = floor.toString(),
                floor = floor,
                createdAt = 0L,
                content = if (floor != 1) emptyList() else listOf(
                    NativeOfflineThreadExportArchive.ContentBlock.Text(externalMarkup),
                    NativeOfflineThreadExportArchive.ContentBlock.Image(image, width = 325, height = 325, meme = true),
                ),
            )
        }
        val reads = ArrayList<List<Long>>()
        val document = readerDocument(
            NativeOfflineThreadExportArchive.ThreadArchive(
                NativeOfflineThreadExportArchive.ThreadMetadata("77", "标题", "", 1L, 2L), posts,
            ),
            onRead = { reads.add(it) },
        )
        assertTrue(document.acceptsPage(document.startPath))
        assertTrue(reads.isEmpty())
        assertTrue(document.images.isEmpty())
        val first = requireNotNull(document.render(document.startPath))
        val middle = requireNotNull(document.render("/page/asc/all/2.html"))
        val last = requireNotNull(document.render("/page/asc/all/3.html"))
        assertTrue(first.contains(">倒序</a>"))
        assertTrue(first.contains("<nav class=\"sort\""))
        assertFalse(first.contains(">已保存 64 条评论</p>"))
        assertTrue(first.contains("data-end=\"已到末尾，共保存 64 条评论\""))
        listOf(first, middle, last).forEach { page ->
            assertFalse(page.contains("position:fixed"))
            assertFalse(page.contains("href=\"#replies\""))
            assertFalse(page.contains("href=\"#thread-start\""))
        }
        assertTrue(first.contains("data-next=\"/page/asc/all/2.html\""))
        assertEquals("/page/asc/all/1.html", document.paging("/page/asc/all/2.html")?.previous)
        assertEquals("/page/asc/all/3.html", document.jump("/page/asc/all/2.html", 3))
        assertNull(document.jump("/page/asc/all/2.html", 4))
        assertNull(document.paging("/page/asc/all/3.html")?.next)
        val chunk = org.json.JSONObject(requireNotNull(document.render("/page/asc/all/2.html", fragment = true)))
        assertFalse(chunk.getString("html").contains("<html"))
        assertEquals(24, Regex("<article ").findAll(chunk.getString("html")).count())
        assertFalse(document.acceptsPage("/page/asc/all/4.html"))
        assertFalse(document.acceptsPage("/page/asc/author/1.html"))
        assertEquals(listOf((1L..25L).toList(), listOf(1L) + (26L..49L), listOf(1L) + (50L..65L), (26L..49L).toList()), reads)
        assertEquals(64, listOf(first, middle, last).sumOf { Regex("class=\"post\"").findAll(it).count() })
        assertTrue(first.contains("src=\"/assets/previews/preview.png\""))
        assertTrue(first.contains("data-meme=\"true\""))
        assertTrue(first.contains("width=\"325\" height=\"325\""))
        val galleryPath = Regex("href=\"([^\"]+)\" class=\"image-link\"").find(first)!!.groupValues[1]
        val photo = requireNotNull(document.render(galleryPath))
        assertEquals("1/1", document.screen(galleryPath)?.title)
        assertTrue(photo.contains("src=\"/assets/images/original.jpg\""))
        assertFalse(photo.contains("查看原图"))
        assertFalse(first.contains(externalMarkup))
        assertEquals(mapOf("/assets/images/original.jpg" to original, "/assets/previews/preview.png" to preview), document.images)
    }

    @Test
    fun threadAuthorBadgeUsesTheOpenerIdentityInInlineAndExpandedReplies() {
        fun post(id: String, uid: Long, floor: Int? = null, children: List<NativeOfflineThreadExportArchive.Post> = emptyList()) =
            NativeOfflineThreadExportArchive.Post(id, floor, 0L, NativeOfflineThreadExportArchive.Author("user-$uid"),
                listOf(NativeOfflineThreadExportArchive.ContentBlock.Text("reply-$id")), children, authorId = uid)
        val owner = post("21", 7L)
        val other = post("22", 8L)
        val parent = post("2", 8L, 2, listOf(owner, other))
        val archive = NativeOfflineThreadExportArchive.ThreadArchive(
            NativeOfflineThreadExportArchive.ThreadMetadata("77", "标题", "测试", 1L, 2L),
            listOf(post("1", 7L, 1), parent),
        )
        val document = readerDocument(archive)
        val outer = requireNotNull(document.render(document.startPath)).substringAfter("<body>")
        val inner = requireNotNull(document.render("/replies/2/1.html")).substringAfter("<body>")
        assertEquals(1, Regex("class=\"owner\"").findAll(outer).count())
        assertEquals(1, Regex("class=\"owner\"").findAll(inner).count())
        assertTrue(outer.contains("user-7</a><span class=\"owner\">"))
    }

    @Test
    fun threadShowsAllSavedPreviewsInOrderWithoutExpansion() {
        val missing = NativeOfflineThreadExportArchive.ContentBlock.Missing("[内容未保存]")
        fun text(value: String) = NativeOfflineThreadExportArchive.ContentBlock.Text(value)
        val image = NativeOfflineThreadExportArchive.Asset(
            "images/reply.png", temporary.newFile("reply.png").apply { writeBytes(byteArrayOf(1)) },
        )
        val previews = listOf(
            listOf(text(" 回复 "), text("<回复对象>"), text(" :预览1"), text("接续正文")),
            listOf(text(" : "), text("预览2")),
            listOf(text("预览3"), missing),
            listOf(text("预览4"), NativeOfflineThreadExportArchive.ContentBlock.Image(image)),
        ).mapIndexed { index, content ->
            NativeOfflineThreadExportArchive.Post(
                (10 + index).toString(), null, (4 - index).toLong(), NativeOfflineThreadExportArchive.Author("昵称${index + 1}"), content,
            )
        }
        val archive = NativeOfflineThreadExportArchive.ThreadArchive(
            NativeOfflineThreadExportArchive.ThreadMetadata("77", "标题", "测试", 1L, 2L),
            listOf(NativeOfflineThreadExportArchive.Post("1", 1, 0L, content = emptyList(), subposts = previews + previews.first())),
        )
        val document = readerDocument(archive)
        val hot = requireNotNull(document.render("/replies/1/hot/1.html"))
        assertEquals(listOf("预览1", "预览2", "预览3", "预览4"), Regex("预览[1-4]").findAll(hot).map { it.value }.toList())
        assertTrue(hot.contains("<h1 class=\"reply-count\">4条楼中楼</h1>"))
        assertFalse(hot.contains("未保存热门排序"))
        val thread = requireNotNull(document.render(document.startPath)).substringAfter("<body>")
        assertEquals(listOf("预览1", "预览2", "预览3", "预览4"), Regex("预览[1-4]").findAll(thread).map { it.value }.toList())
        assertFalse(thread.contains("<details"))
        assertTrue(thread.contains("&lt;回复对象&gt;</span> :预览1接续正文"))
        assertFalse(thread.contains("[内容未保存]"))
        assertFalse(thread.contains("查看全部4条回复"))
        val earliest = requireNotNull(document.render("/replies/1/1.html"))
        assertEquals(listOf("预览4", "预览3", "预览2", "预览1"), Regex("预览[1-4]").findAll(earliest).map { it.value }.toList())
        val imagePath = Regex("href=\"([^\"]+)\" class=\"image-link\"").find(thread)!!.groupValues[1]
        assertTrue(document.acceptsPage(imagePath))
        assertTrue(requireNotNull(document.render(imagePath)).contains("/assets/images/reply.png"))
    }

    @Test
    fun subfloorEntryOnlyAppearsWhenKnownRepliesExceedVisiblePreviews() {
        val child = NativeOfflineThreadExportArchive.Post("12", null, 0L, content = emptyList())
        fun html(count: Int, children: List<NativeOfflineThreadExportArchive.Post>): String {
            val parent = NativeOfflineThreadExportArchive.Post("2", 2, 0L, content = emptyList(), subposts = children, subpostCount = count)
            return requireNotNull(readerDocument(NativeOfflineThreadExportArchive.ThreadArchive(
                NativeOfflineThreadExportArchive.ThreadMetadata("77", "标题", "测试", 1L, 2L), listOf(parent),
            )).let { it.render(it.startPath) }).substringAfter("<body>")
        }
        assertFalse(html(1, listOf(child)).contains("subfloor-link"))
        assertTrue(html(2, listOf(child)).contains("查看全部2条回复"))
        assertTrue(html(2, emptyList()).contains("查看全部2条回复"))
    }

    @Test
    fun expandedReplyDropsOnlyTheStandaloneHostNameSeparator() {
        fun text(value: String) = NativeOfflineThreadExportArchive.ContentBlock.Text(value)
        val replies = listOf(
            listOf(text(" : "), text("正文：保留")),
            listOf(text("：合法正文")),
            listOf(text(" 回复 "), text("对象"), text(" :回复正文")),
        ).mapIndexed { index, content -> NativeOfflineThreadExportArchive.Post((12 + index).toString(), null, 0L,
            NativeOfflineThreadExportArchive.Author("作者"), content) }
        val parent = NativeOfflineThreadExportArchive.Post("2", 2, 0L, content = listOf(text(" : "), text("主回复")), subposts = replies, subpostCount = 3)
        val document = readerDocument(NativeOfflineThreadExportArchive.ThreadArchive(
            NativeOfflineThreadExportArchive.ThreadMetadata("77", "标题", "测试", 1L, 2L), listOf(parent),
        ))
        document.render(document.startPath)
        val inner = requireNotNull(document.render("/replies/2/1.html")).substringAfter("<body>")
        assertFalse(inner.substringBefore("</article>").contains("subfloor-link"))
        assertTrue(inner.contains(">正文：保留</p>"))
        assertTrue(inner.contains(">：合法正文</p>"))
        assertTrue(inner.contains(" 回复 对象 :回复正文"))
        assertTrue(inner.contains(" : 主回复"))
        assertEquals(" : ", (replies.first().content.first() as NativeOfflineThreadExportArchive.ContentBlock.Text).value)
    }

    @Test
    fun readerShowsAuthorDetailsAndReadOnlyLikesWithTypedNavigation() {
        val site = requireNotNull(NativeOfflineTrialLink.Web.parse("https://example.test/path?x=1&y=2"))
        val mention = NativeOfflineTrialLink.User(57L)
        val preview = NativeOfflineThreadExportArchive.Post("12", null, 0L,
            NativeOfflineThreadExportArchive.Author("预览作者"), listOf(
                NativeOfflineThreadExportArchive.ContentBlock.Text(" 回复 "),
                NativeOfflineThreadExportArchive.ContentBlock.Text("@用户", mention),
                NativeOfflineThreadExportArchive.ContentBlock.Text(" :回帖"),
            ), authorId = 77L, agreeCount = 4L)
        val root = NativeOfflineThreadExportArchive.Post("1", 1, 0L, content = emptyList(), agreeCount = 516L)
        val post = NativeOfflineThreadExportArchive.Post("2", 2, 0L, NativeOfflineThreadExportArchive.Author("作者", details =
            NativeOfflineTrialAuthorDetails("浙江", 15, "如雷贯耳", "manager", "某吧吧主", listOf(
                NativeOfflineTrialAuthorBadge("personal_icon", "印记", null),
            ))), listOf(
                NativeOfflineThreadExportArchive.ContentBlock.Text("富文本", site),
                NativeOfflineThreadExportArchive.ContentBlock.Text("@正文用户", mention),
            ),
            subposts = listOf(preview), authorId = 38L, agreeCount = 22L)
        val archive = NativeOfflineThreadExportArchive.ThreadArchive(
            NativeOfflineThreadExportArchive.ThreadMetadata("77", "标题", "测试", 1L, 2L), listOf(root, post),
        )
        val document = readerDocument(archive, levelIcon = { level -> "fixture-$level" })
        val html = requireNotNull(document.render(document.startPath)).substringAfter("<body>")
        listOf("如雷贯耳", "某吧吧主", "IP属地：浙江", "aria-label=\"516 次点赞\"", "aria-label=\"22 次点赞\"")
            .forEach { assertTrue(it, it in html) }
        assertFalse("印记" in html)
        assertFalse("4 次点赞" in html)
        assertTrue("href=\"/out/user/77\" class=\"rich-link preview-name\">预览作者</a>" in html)
        assertTrue("class=\"forum-level\" src=\"data:image/png;base64,fixture-15\"" in html)
        assertTrue("href=\"/out/user/38\"" in html)
        assertTrue("href=\"/out/user/57\" class=\"rich-link preview-name\">@用户</a> :回帖" in html)
        assertTrue("href=\"/out/user/57\" class=\"rich-link\">@正文用户</a>" in html)
        val webPath = NativeOfflineReaderLink.path(site)
        assertTrue("href=\"$webPath\"" in html)
        assertEquals(site, NativeOfflineReaderLink.parse(webPath))
        assertEquals(mention, NativeOfflineReaderLink.parse("/out/user/57"))
        assertFalse(document.acceptsPage(webPath))
        assertFalse(html.contains("https://example.test"))
    }

    @Test
    fun importedLinkPayloadCannotOpenAnIntentOrDiscardTheVisibleText() {
        for (bad in listOf("javascript:alert(1)", "intent://example.test", "file:///private", "https://a.test@b.test")) {
            val json = """{"v":1,"id":3,"floor":2,"time":3,"content":[["text","可读文字","web","$bad"]]}"""
            val decoded = requireNotNull(NativeOfflinePortableArchive.readPost(json))
            assertEquals("可读文字", (decoded.content.single() as com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock.Text).value)
            val path = "/out/web/" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bad.toByteArray())
            assertNull(NativeOfflineReaderLink.parse(path))
        }
        assertNull(NativeOfflineReaderLink.parse("/out/user/9223372036854775808"))
        assertNull(NativeOfflineReaderLink.parse("/out/portrait/tb.1.example/.."))
    }

    @Test
    fun readerUsesCapturedHotScopeAndFiltersAuthorWithoutADecoder() {
        val posts = (1..4).map { floor ->
            NativeOfflineThreadExportArchive.Post(
                postId = floor.toString(), floor = floor, createdAt = 0L,
                content = listOf(NativeOfflineThreadExportArchive.ContentBlock.Text("reply-$floor")),
                authorId = if (floor == 3) 9L else 8L,
            )
        }
        val archive = NativeOfflineThreadExportArchive.ThreadArchive(
            NativeOfflineThreadExportArchive.ThreadMetadata("77", "标题", "", 1L, 2L), posts,
        )
        val allRanks = listOf(
            NativeOfflineTrialTargets.HotOrder(false, 3, 1, 1),
            NativeOfflineTrialTargets.HotOrder(false, 2, 1, 2),
        )
        val partial = readerDocument(archive, NativeOfflineTrialTargets.SORT_TYPE_HOT, allRanks)
        fun contents(html: String?) = Regex("reply-[1-4]").findAll(requireNotNull(html)).map { it.value }.toList()
        val hot = requireNotNull(partial.render(partial.startPath))
        val sortChoices = hot.substringAfter("<nav class=\"sort\"").substringBefore("</nav>")
        assertTrue(sortChoices.indexOf("热门") < sortChoices.indexOf("正序"))
        assertTrue(sortChoices.indexOf("正序") < sortChoices.indexOf("倒序"))
        assertEquals(listOf("reply-1", "reply-3", "reply-2", "reply-4"), contents(hot))
        assertTrue(hot.contains("href=\"/page/asc/author/1.html#replies\">只看楼主</a>"))
        assertFalse(hot.contains("其中 2 条保留热门顺序，其余按时间正序排列"))
        assertFalse(hot.contains(">已保存 3 条评论</p>"))
        assertEquals(listOf("reply-1", "reply-4", "reply-2"), contents(partial.render("/page/desc/author/1.html")))
        assertFalse(partial.acceptsPage("/page/hot/author/1.html"))
        assertNull(partial.render("/page/hot/author/1.html"))
        assertFalse(requireNotNull(partial.render("/page/asc/author/1.html")).contains(">热门<"))

        val withoutHot = readerDocument(archive, NativeOfflineTrialTargets.SORT_TYPE_HOT, emptyList())
        assertEquals("/page/asc/all/1.html", withoutHot.startPath)
        assertFalse(withoutHot.acceptsPage("/page/hot/all/1.html"))
        assertFalse(requireNotNull(withoutHot.render(withoutHot.startPath)).contains(">热门<"))

        val both = readerDocument(
            archive, NativeOfflineTrialTargets.SORT_TYPE_HOT, allRanks + NativeOfflineTrialTargets.HotOrder(true, 4, 1, 1),
        )
        val bothHot = requireNotNull(both.render(both.startPath))
        assertTrue(bothHot.contains("href=\"/page/hot/author/1.html#replies\">只看楼主</a>"))
        assertEquals(listOf("reply-1", "reply-4", "reply-2"), contents(both.render("/page/hot/author/1.html")))
    }

    @Test
    fun threadAndSubfloorKeepTheReadingOrderAndKeepInternalIdsOutOfTheLayout() {
        val title = "帖子的标题"
        val metadata = NativeOfflineThreadExportArchive.ThreadMetadata("123456789", title, "测试", 1L, 2L)
        val opener = NativeOfflineThreadExportArchive.Post(
            "1001", 1, 0L, NativeOfflineThreadExportArchive.Author("发帖人"),
            listOf(NativeOfflineThreadExportArchive.ContentBlock.Text(title), NativeOfflineThreadExportArchive.ContentBlock.Text("首楼正文")),
        )
        val child = NativeOfflineThreadExportArchive.Post(
            "1003", null, 0L, content = listOf(NativeOfflineThreadExportArchive.ContentBlock.Text("楼中楼正文")),
        )
        val reply = NativeOfflineThreadExportArchive.Post(
            "1002", 4, 1_790_000_000L, NativeOfflineThreadExportArchive.Author("回复人"),
            listOf(NativeOfflineThreadExportArchive.ContentBlock.Text("楼层正文")), subposts = listOf(child),
        )
        val reads = mutableListOf<Triple<NativeOfflineArchiveDb.SubfloorOrder, Int, Int>>()
        val document = NativeOfflineThreadExportArchive.readerDocument(
            metadata,
            listOf(NativeOfflineTrialTargets.PostOrderHint(1001L, 1, 0, 8L), NativeOfflineTrialTargets.PostOrderHint(1002L, 4, 0, 9L)),
            subfloors = NativeOfflineThreadExportArchive.ReaderSubfloors(mapOf(1002L to 25)) { id, order, offset, limit ->
                assertEquals(1002L, id)
                reads += Triple(order, offset, limit)
                NativeOfflineThreadExportArchive.ReaderSubfloorPage(reply, listOf(child), hasPortableGap = false)
            },
        ) { NativeOfflineThreadExportArchive.ReaderPage(listOf(opener, reply), hasPortableGap = false) }
        val thread = requireNotNull(document.render(document.startPath))
        fun assertInOrder(html: String, vararg elements: String) {
            var offset = 0
            elements.forEach { element ->
                val found = html.indexOf(element, offset)
                assertTrue("Missing or out of order: $element", found >= offset)
                offset = found + element.length
            }
        }
        assertEquals("测试吧", document.screen(document.startPath)?.title)
        assertInOrder(thread, "发帖人", "<h1>$title</h1>", "首楼正文", "全部回复", "回复人", "楼层正文", "第2楼", "<time", "查看全部25条回复")
        assertFalse(thread.contains(">$title</p>"))
        assertFalse(thread.contains(metadata.threadId))
        assertFalse(thread.contains(">1002<"))
        val subfloorPath = "/replies/1002/2.html"
        assertEquals("2楼的回复", document.screen(subfloorPath)?.title)
        assertTrue(reads.isEmpty())
        val subfloor = requireNotNull(document.render(subfloorPath))
        assertEquals(listOf(Triple(NativeOfflineArchiveDb.SubfloorOrder.EARLIEST, 24, 24)), reads)
        assertInOrder(subfloor, "楼层正文", "25条楼中楼", "楼中楼正文")
        assertEquals(1, Regex("楼中楼正文").findAll(subfloor).count())
        assertEquals("/replies/1002/1.html", document.paging(subfloorPath)?.previous)
        assertTrue(subfloor.contains(">最早</strong>"))
        assertTrue(subfloor.contains("href=\"/replies/1002/hot/1.html#replies\">热门</a>"))
        val hot = requireNotNull(document.render("/replies/1002/hot/1.html"))
        assertEquals(Triple(NativeOfflineArchiveDb.SubfloorOrder.HOT, 0, 24), reads.last())
        assertTrue(hot.contains("data-next=\"/replies/1002/hot/2.html\""))
    }

    private fun readerDocument(
        archive: NativeOfflineThreadExportArchive.ThreadArchive,
        defaultSortType: Int = NativeOfflineTrialTargets.SORT_TYPE_ASC,
        hotOrders: List<NativeOfflineTrialTargets.HotOrder> = emptyList(),
        levelIcon: (Int) -> String? = { null },
        onRead: (List<Long>) -> Unit = {},
    ): NativeOfflineThreadExportArchive.ReaderDocument {
        val posts = archive.posts.associateBy { it.postId.toLong() }
        val hints = posts.map { (id, post) ->
            NativeOfflineTrialTargets.PostOrderHint(id, post.floor ?: 0, post.createdAt.toInt(), post.authorId)
        }
        return NativeOfflineThreadExportArchive.readerDocument(archive.metadata, hints, defaultSortType, hotOrders, levelIcon = levelIcon) { ids ->
            onRead(ids)
            NativeOfflineThreadExportArchive.ReaderPage(ids.map(posts::getValue), hasPortableGap = false)
        }
    }

    @Test
    fun writesVersionedManifestOfflineHtmlAndStreamedAssets() {
        val image = temporary.newFile("photo.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val avatar = temporary.newFile("avatar.png").apply { writeBytes(byteArrayOf(5, 6)) }
        val output = ByteArrayOutputStream()
        NativeOfflineThreadExportArchive.write(
            NativeOfflineThreadExportArchive.ThreadArchive(
                metadata = NativeOfflineThreadExportArchive.ThreadMetadata(
                    threadId = "12345",
                    title = "标题 <&> \"quoted\"\n第二行",
                    forumName = "吧名",
                    savedAt = 100L,
                    updatedAt = 200L,
                ),
                posts = listOf(
                    NativeOfflineThreadExportArchive.Post(
                        postId = "101",
                        floor = 1,
                        createdAt = 110L,
                        author = NativeOfflineThreadExportArchive.Author(
                            nickname = "<img src=\"https://evil.invalid/\">作者",
                            avatar = NativeOfflineThreadExportArchive.Asset("avatars/a1.png", avatar),
                        ),
                        content = listOf(
                            NativeOfflineThreadExportArchive.ContentBlock.Text("<script>alert('x')</script> & plain https://evil.invalid/"),
                            NativeOfflineThreadExportArchive.ContentBlock.Image(
                                NativeOfflineThreadExportArchive.Asset("images/p1.jpg", image),
                                alt = "图片 \"一\"",
                            ),
                        ),
                        subposts = listOf(
                            NativeOfflineThreadExportArchive.Post(
                                postId = "202",
                                floor = 2,
                                createdAt = 120L,
                                author = NativeOfflineThreadExportArchive.Author("回复者"),
                                content = listOf(NativeOfflineThreadExportArchive.ContentBlock.Text("楼中楼内容")),
                            ),
                        ),
                    ),
                ),
            ),
            output,
        )

        val zipFile = temporary.newFile("thread-export.zip").apply { writeBytes(output.toByteArray()) }
        java.util.zip.ZipFile(zipFile).use { zip ->
            assertEquals(NativeOfflineThreadExportArchive.ARCHIVE_COMMENT, zip.comment)
            val metas = zip.entries().toList()
            assertTrue(metas.all { it.comment == null && it.time > 1_000_000_000_000L })
        }
        val entries = unzip(output.toByteArray())
        assertEquals(setOf("manifest.json", "index.html", "assets/avatars/a1.png", "assets/images/p1.jpg"), entries.keys)
        val manifest = entries.getValue("manifest.json").toString(Charsets.UTF_8)
        assertTrue(manifest.contains("\"format\":\"native-offline-thread\""))
        assertTrue(manifest.contains("\"version\":${NativeOfflineThreadExportArchive.FORMAT_VERSION}"))
        assertFalse(manifest.contains("\"accountId\""))
        val manifestJson = org.json.JSONObject(manifest)
        assertFalse(manifestJson.has("accountIdSha256"))
        assertEquals(100L, manifestJson.getJSONObject("thread").getLong("savedAt"))
        assertEquals(200L, manifestJson.getJSONObject("thread").getLong("updatedAt"))
        assertTrue(manifest.contains("\"posts\":1,\"subposts\":1,\"assets\":2"))
        assertTrue(manifest.contains("标题 \\u003c\\u0026\\u003e \\\"quoted\\\"\\n第二行"))

        val html = entries.getValue("index.html").toString(Charsets.UTF_8)
        assertTrue(html.contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt; &amp; plain https://evil.invalid/"))
        assertTrue(html.contains("&lt;img src=&quot;https://evil.invalid/&quot;&gt;作者"))
        assertTrue(html.contains("src=\"assets/images/p1.jpg\""))
        assertTrue(html.contains("src=\"assets/avatars/a1.png\""))
        assertTrue(html.contains("楼中楼内容"))
        assertTrue(html.contains("default-src 'none'; img-src 'self'; style-src 'unsafe-inline'"))
        assertFalse(html.contains("<script>"))
        assertFalse(html.contains("src=\"https://"))
        assertFalse(html.contains("href=\"https://"))
        assertFalse(manifest.contains(temporary.root.absolutePath))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), entries.getValue("assets/images/p1.jpg"))
        assertArrayEquals(byteArrayOf(5, 6), entries.getValue("assets/avatars/a1.png"))
    }

    @Test
    fun fallsBackToPreviewWhenOriginalFileIsUnavailable() {
        val preview = temporary.newFile("preview.jpg").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        val output = ByteArrayOutputStream()
        NativeOfflineThreadExportArchive.write(
            NativeOfflineThreadExportArchive.ThreadArchive(
                metadata = NativeOfflineThreadExportArchive.ThreadMetadata("77", "标题", "", 1L, 2L),
                posts = listOf(
                    NativeOfflineThreadExportArchive.Post(
                        postId = "88",
                        floor = 1,
                        createdAt = 2L,
                        content = listOf(
                            NativeOfflineThreadExportArchive.ContentBlock.Image(
                                NativeOfflineThreadExportArchive.Asset(
                                    "images/original.jpg",
                                    File(temporary.root, "missing.jpg"),
                                    preview = NativeOfflineThreadExportArchive.Asset("images/preview.jpg", preview),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
            output,
        )

        val entries = unzip(output.toByteArray())
        assertTrue(entries.containsKey("assets/images/preview.jpg"))
        assertFalse(entries.containsKey("assets/images/original.jpg"))
        assertTrue(entries.getValue("index.html").toString(Charsets.UTF_8).contains("src=\"assets/images/preview.jpg\""))
        assertArrayEquals(byteArrayOf(9, 8, 7), entries.getValue("assets/images/preview.jpg"))
    }

    @Test
    fun rejectsAbsoluteTraversalAndExternalAssetPathsBeforeWritingZipEntries() {
        val image = temporary.newFile("image.jpg").apply { writeBytes(byteArrayOf(1)) }
        listOf(
            "/absolute.jpg",
            "../escape.jpg",
            "images/../../escape.jpg",
            "..\\escape.jpg",
            "https://example.invalid/image.jpg",
            "images/photo.jpg?remote=1",
        ).forEach { path ->
            val output = ByteArrayOutputStream()
            val archive = NativeOfflineThreadExportArchive.ThreadArchive(
                NativeOfflineThreadExportArchive.ThreadMetadata("1", "title", "", 1L, 1L),
                listOf(
                    NativeOfflineThreadExportArchive.Post(
                        postId = "2",
                        floor = 1,
                        createdAt = 1L,
                        content = listOf(
                            NativeOfflineThreadExportArchive.ContentBlock.Image(
                                NativeOfflineThreadExportArchive.Asset(path, image),
                            ),
                        ),
                    ),
                ),
            )

            val failure = runCatching { NativeOfflineThreadExportArchive.write(archive, output) }.exceptionOrNull()
            assertTrue("Expected unsafe path to fail: $path", failure is IllegalArgumentException)
            assertEquals("Invalid asset must fail before writing any ZIP bytes: $path", 0, output.size())
        }
    }

    @Test
    fun rejectsConflictingFilesForOneExportAssetPath() {
        val first = temporary.newFile("first.jpg").apply { writeBytes(byteArrayOf(1)) }
        val second = temporary.newFile("second.jpg").apply { writeBytes(byteArrayOf(2)) }
        val archive = NativeOfflineThreadExportArchive.ThreadArchive(
            NativeOfflineThreadExportArchive.ThreadMetadata("1", "title", "", 1L, 1L),
            listOf(
                NativeOfflineThreadExportArchive.Post(
                    postId = "2",
                    floor = 1,
                    createdAt = 1L,
                    content = listOf(
                        NativeOfflineThreadExportArchive.ContentBlock.Image(
                            NativeOfflineThreadExportArchive.Asset("images/same.jpg", first),
                        ),
                        NativeOfflineThreadExportArchive.ContentBlock.Image(
                            NativeOfflineThreadExportArchive.Asset("images/same.jpg", second),
                        ),
                    ),
                ),
            ),
        )
        val output = ByteArrayOutputStream()

        val failure = runCatching { NativeOfflineThreadExportArchive.write(archive, output) }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(0, output.size())
    }

    @Test
    fun preservesUnnumberedReplyAndSubpostMetadataWithoutInventingFloors() {
        val output = ByteArrayOutputStream()
        NativeOfflineThreadExportArchive.write(
            NativeOfflineThreadExportArchive.ThreadArchive(
                NativeOfflineThreadExportArchive.ThreadMetadata("1", "title", "", 1L, 1L),
                listOf(
                    NativeOfflineThreadExportArchive.Post(
                        postId = "2",
                        floor = null,
                        createdAt = 1L,
                        content = listOf(NativeOfflineThreadExportArchive.ContentBlock.Text("长图评论")),
                        subposts = listOf(
                            NativeOfflineThreadExportArchive.Post(
                                postId = "3",
                                floor = null,
                                createdAt = 1L,
                                content = listOf(NativeOfflineThreadExportArchive.ContentBlock.Text("楼中楼评论")),
                            ),
                        ),
                    ),
                ),
            ),
            output,
        )

        val html = unzip(output.toByteArray()).getValue("index.html").toString(Charsets.UTF_8)
        assertTrue(html.contains("<div class=\"meta\">2</div>"))
        assertTrue(html.contains("<div class=\"meta\">3</div>"))
        assertTrue(html.contains("长图评论"))
        assertTrue(html.contains("楼中楼评论"))
        assertFalse(html.contains("楼层"))
        assertFalse(html.contains("null"))
    }

    @Test
    fun exportsImageSourceUrlInHtmlDataUrlManifestAndTransferRoundTrip() {
        val mediaKey = "a".repeat(64)
        val imageUrl = "https://tiebapic.baidu.com/forum/pic/item/0123456789abcdef0123456789abcdef.jpg"
        val imageFile = temporary.newFile("sample.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 16))
        }
        val savedThread = NativeOfflineArchiveRepository.LoadedPortableThread(
            thread = NativeOfflineArchiveDb.ThreadRecord(
                generationId = 1L,
                threadId = "9901",
                title = "Image URL Test",
                forumName = "test",
                stage = 0,
                hostStamp = NativeOfflinePortableArchive.STORAGE_KEY,
                defaultSortType = 0,
                savedAt = 1000L,
                updatedAt = 2000L,
            ),
            content = NativeOfflinePortableArchive.Content(
                posts = listOf(
                    com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost(
                        postId = 10L,
                        floor = 1,
                        createdAt = 1000,
                        authorId = 1L,
                        author = null,
                        content = listOf(
                            com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock.Image(
                                key = mediaKey,
                                alt = "photo",
                            ),
                        ),
                    ),
                ),
                subposts = emptyMap(),
                coverage = NativeOfflinePortableArchive.Coverage.COMPLETE,
            ),
            media = listOf(
                NativeOfflineArchiveMedia(
                    key = mediaKey,
                    file = imageFile,
                    original = true,
                    sourceUrl = imageUrl,
                ),
            ),
            avatars = emptyList(),
        )

        val archive = NativeOfflineThreadExporter.projectPortable("34", savedThread)
        val transfer = NativeOfflineArchiveTransfer.export(savedThread)
        val output = ByteArrayOutputStream()
        NativeOfflineThreadExportArchive.write(archive, output, transfer)

        val entries = unzip(output.toByteArray())
        val html = entries.getValue("index.html").toString(Charsets.UTF_8)
        val manifest = org.json.JSONObject(entries.getValue("manifest.json").toString(Charsets.UTF_8))
        val model = org.json.JSONObject(entries.getValue("archive.json").toString(Charsets.UTF_8))

        assertTrue(html.contains("data-url=\"$imageUrl\""))
        val mediaEntry = model.getJSONArray("media").getJSONObject(0)
        assertEquals(imageUrl, mediaEntry.getString("url"))
        val blobPath = mediaEntry.getString("original")
        assertEquals(imageUrl, manifest.getJSONObject("assetUrls").getString(blobPath))

        val plan = NativeOfflineArchiveTransfer.prepare(model, mapOf(blobPath to imageFile))
        assertEquals(imageUrl, plan.images.single().sourceUrl)

        val merged = NativeOfflineArchiveDb.MediaRecord(
            key = mediaKey,
            relPath = "blobs/images/aa/$mediaKey.jpg",
            original = false,
            previewRelPath = null,
            byteSize = 10L,
            previewByteSize = 0L,
            sourceUrl = "https://tiebapic.baidu.com/forum/w%3D580/sign=old/a.jpg",
        ).mergedWith(
            NativeOfflineArchiveDb.MediaRecord(
                key = mediaKey,
                relPath = "blobs/images/aa/$mediaKey-orig.jpg",
                original = true,
                previewRelPath = null,
                byteSize = 20L,
                previewByteSize = 0L,
                sourceUrl = imageUrl,
            ),
        )
        assertEquals(imageUrl, merged.sourceUrl)
    }

    @Test
    fun archiveTransferRejectsNonHttpMediaUrl() {
        val mediaKey = "b".repeat(64)
        val blobName = "assets/blobs/${"c".repeat(64)}.jpg"
        val imageFile = temporary.newFile("bad-url.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 16))
        }
        val model = org.json.JSONObject().apply {
            put("format", "fa4tb-portable-thread")
            put("version", 1)
            put("threadId", "123")
            put("title", "t")
            put("forum", "f")
            put("savedAt", 1000L)
            put("updatedAt", 1000L)
            put("sort", 0)
            put("posts", org.json.JSONArray().put(org.json.JSONObject(NativeOfflinePortableArchive.encodePost(
                com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost(
                    postId = 1L,
                    floor = 1,
                    createdAt = 10,
                    authorId = 1L,
                    author = null,
                    content = listOf(com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock.Text("hi")),
                ),
            ))))
            put("replies", org.json.JSONArray())
            put("hot", org.json.JSONArray())
            put("media", org.json.JSONArray().put(org.json.JSONObject().apply {
                put("key", mediaKey)
                put("inline", blobName)
                put("url", "file:///etc/passwd")
            }))
            put("avatars", org.json.JSONArray())
        }
        val failure = runCatching {
            NativeOfflineArchiveTransfer.prepare(model, mapOf(blobName to imageFile))
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes), Charsets.UTF_8).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
                zip.closeEntry()
            }
        }
        return entries
    }
}
