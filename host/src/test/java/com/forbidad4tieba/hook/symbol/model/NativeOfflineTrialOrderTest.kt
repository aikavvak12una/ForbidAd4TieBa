package com.forbidad4tieba.hook.symbol.model

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets.Kind
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets.ReloadRequest
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.HotOrder
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.PostOrderHint
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.RequestContext
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.SortMode
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOfflineTrialOrderTest {
    @Test
    fun imageMemeRoutePreservesSizingWithoutClassifyingOrdinaryPictures() = compileFixture().use { fixture ->
        val content = NativeOfflineProto("tbclient.PbContent", fixture.loader)
        val images = NativeOfflinePbContentImages(fixture.loader)
        fun picture(scheme: String) = content.build(mapOf(content.field("type") to 3,
            content.field("src") to "https://tiebapic.baidu.com/forum/pic/item/image.jpg",
            content.field("bsize") to "325,325", content.field("scheme") to scheme))
        val params = """{"page":"h5/openWebView","pageParams":{"initData":{"memeId":1236293}}}"""
        val route = "tiebaapp://router/portal?params=" + java.net.URLEncoder.encode(params, "UTF-8")
        val meme = images.exportBlocks(picture(route)).filterIsInstance<NativeOfflineTrialExportBlock.Image>().single()
        assertTrue(meme.meme)
        assertEquals(325, meme.width)
        assertEquals(325, meme.height)
        for (scheme in listOf("", "tiebaapp://router/portal?params=%", "https://example.test/?memeId=1236293")) {
            assertFalse(images.exportBlocks(picture(scheme)).filterIsInstance<NativeOfflineTrialExportBlock.Image>().single().meme)
        }
    }

    @Test
    fun cachedFavoriteProjectionPreservesTextImagesAuthorsLikesAndInlineReplies() = compileFixture().use { fixture ->
        val type = Class.forName("com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialProtocol")
        val protocol = type.getDeclaredConstructor(ClassLoader::class.java).apply { isAccessible = true }.newInstance(fixture.loader)
        val content = NativeOfflineProto("tbclient.PbContent", fixture.loader)
        val text = content.build(mapOf(content.field("type") to 0, content.field("text") to "cached body"))
        val photo = content.build(mapOf(content.field("type") to 3, content.field("src") to "https://img.example/cached.jpg",
            content.field("bsize") to "1080,1537"))
        val details = NativeOfflineTrialAuthorDetails(location = "测试属地", forumLevel = 12)
        val author = NativeOfflineTrialAuthor(100, listOf("name", "nickname", "portrait", null, null), details)
        val child = NativeOfflineTrialCachedPost(71, 555, 0, 123, author, listOf(text), emptyList(), 9)
        val source = NativeOfflineTrialCachedPost(7, 555, 7, 120, author, listOf(text, photo), listOf(child), 23)
        val encoded = type.getDeclaredMethod("encodeCachedPost", NativeOfflineTrialCachedPost::class.java).apply {
            isAccessible = true
        }.invoke(protocol, source) as NativeOfflineTrialTargets.EncodedReply
        assertEquals(listOf(NativeOfflineTrialExportBlock.Text("cached body")), encoded.post.readable.content.filterIsInstance<NativeOfflineTrialExportBlock.Text>())
        assertEquals(1, encoded.post.images.size)
        val picture = encoded.post.readable.content.filterIsInstance<NativeOfflineTrialExportBlock.Image>().single()
        assertEquals(1080, picture.width)
        assertEquals(1537, picture.height)
        assertEquals(details, encoded.post.readable.author?.details)
        assertEquals(details, encoded.user?.readable?.details)
        assertEquals(23L, encoded.post.readable.agreeCount)
        assertEquals(71L, encoded.post.readable.subposts.single().postId)
        assertEquals(9L, encoded.post.readable.subposts.single().agreeCount)
        assertEquals(details, encoded.post.readable.subposts.single().author?.details)
        assertEquals(0, encoded.post.proto.size)
    }

    private val NativeOfflineTrialTargets.ExtractedCapture.hotOrders: List<HotOrder>
        get() = hotPage?.let { page ->
            page.positions.map { (postId, position) -> HotOrder(page.onlyAuthor, postId, page.page, position) }
        }.orEmpty()

    @Test
    fun missingImageFieldsKeepBaseProtocolRestorable() {
        val fixture = compileFixture(includeImageFields = false)
        try {
            val protocolClass = Class.forName(
                "com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialProtocol",
                true,
                NativeOfflineTrialTargets::class.java.classLoader,
            )
            val protocol = protocolClass.getDeclaredConstructor(ClassLoader::class.java).apply {
                isAccessible = true
            }.newInstance(fixture.loader)
            val available = protocolClass.getDeclaredMethod("getImageProjectionAvailable").apply {
                isAccessible = true
            }.invoke(protocol)
            assertEquals(false, available)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun enrichesNumberedPostBytesWithoutReplacingSavedBodyOrLosingDetails() {
        val fixture = compileFixture()
        try {
            val protocolClass = Class.forName(
                "com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialProtocol",
                true,
                NativeOfflineTrialTargets::class.java.classLoader,
            )
            val protocol = protocolClass.getDeclaredConstructor(ClassLoader::class.java).apply {
                isAccessible = true
            }.newInstance(fixture.loader)
            val merge = protocolClass.getDeclaredMethod("mergePostBytes", ByteArray::class.java, ByteArray::class.java).apply {
                isAccessible = true
            }
            val wireHelper = fixture.loader.loadClass("com.squareup.wire.Wire")
            val wire = wireHelper.getConstructor(emptyArray<Class<*>>().javaClass).newInstance(emptyArray<Class<*>>() as Any)
            val postType = fixture.loader.loadClass("tbclient.Post")
            val parse = wireHelper.getMethod("parseFrom", ByteArray::class.java, Class::class.java)
            val makePost = wireHelper.getMethod(
                "postBytes",
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                java.lang.Long::class.java,
                Long::class.javaPrimitiveType,
            )
            val serialize = fixture.loader.loadClass("com.squareup.wire.Message").getMethod("toByteArray")
            val count = postType.getField("sub_post_number")
            val schema = postType.getField("floor_schema")
            val content = postType.getField("content")
            val contentType = fixture.loader.loadClass("tbclient.PbContent")
            val text = contentType.getField("text")
            val longFlag = contentType.getField("is_long_pic")
            val photoBuilder = fixture.loader.loadClass("tbclient.PbContent\$Builder")
            fun photo(marked: Boolean): Any = photoBuilder.getConstructor().newInstance().let { builder ->
                photoBuilder.getField("type").set(builder, 3)
                photoBuilder.getField("src").set(builder, "https://example.org/same.jpg")
                photoBuilder.getField("is_long_pic").set(builder, if (marked) 1 else 0)
                requireNotNull(photoBuilder.getMethod("build", Boolean::class.javaPrimitiveType).invoke(builder, false))
            }
            val previewType = fixture.loader.loadClass("tbclient.SubPost")
            val previewField = postType.getField("sub_post_list")
            val previewItems = previewType.getField("sub_post_list")
            val childType = fixture.loader.loadClass("tbclient.SubPostList")
            val childContent = childType.getField("content")
            fun withPhoto(value: Any, marked: Boolean) {
                content.set(value, (content.get(value) as List<*>) + photo(marked))
                val childBuilder = fixture.loader.loadClass("tbclient.SubPostList\$Builder")
                val child = childBuilder.getConstructor().newInstance().let { builder ->
                    childBuilder.getField("id").set(builder, 73L)
                    childBuilder.getField("content").set(builder, listOf(photo(marked)))
                    childBuilder.getMethod("build", Boolean::class.javaPrimitiveType).invoke(builder, false)
                }
                val previewBuilder = fixture.loader.loadClass("tbclient.SubPost\$Builder")
                val preview = previewBuilder.getConstructor().newInstance().let { builder ->
                    previewBuilder.getField("pid").set(builder, 7L)
                    previewBuilder.getField("sub_post_list").set(builder, listOf(child))
                    previewBuilder.getMethod("build", Boolean::class.javaPrimitiveType).invoke(builder, false)
                }
                previewField.set(value, preview)
            }
            val seed = makePost.invoke(null, 7L, 7, 70, 100L, 5L) as ByteArray
            val first = requireNotNull(parse.invoke(wire, seed, postType))
            val revisit = requireNotNull(parse.invoke(wire, seed, postType))
            withPhoto(first, false)
            withPhoto(revisit, true)
            val firstBytes = serialize.invoke(first) as ByteArray
            count.set(revisit, 4)
            schema.set(revisit, "saved-subfloor-schema")
            text.set((content.get(revisit) as List<*>).first(), "revisited body")
            val enrichedBytes = merge.invoke(protocol, firstBytes, serialize.invoke(revisit)) as ByteArray
            val enriched = parse.invoke(wire, enrichedBytes, postType)
            assertEquals(4, count.get(enriched))
            assertEquals("saved-subfloor-schema", schema.get(enriched))
            assertEquals("reply-7", text.get((content.get(enriched) as List<*>).first()))
            val child = (previewItems.get(previewField.get(enriched)) as List<*>).single()
            assertEquals(listOf(1, 1), listOf(
                longFlag.get(requireNotNull((content.get(enriched) as List<*>).last())),
                longFlag.get(requireNotNull((childContent.get(child) as List<*>).single())),
            ))

            val thinBytes = makePost.invoke(null, 7L, 0, 70, 100L, 5L) as ByteArray
            val preserved = parse.invoke(wire, merge.invoke(protocol, enrichedBytes, thinBytes), postType)
            assertEquals(7, postType.getField("floor").get(preserved))
            assertEquals(4, count.get(preserved))
            assertEquals("saved-subfloor-schema", schema.get(preserved))
            assertEquals("reply-7", text.get((content.get(preserved) as List<*>).first()))
        } finally {
            fixture.close()
        }
    }

    @Test
    fun revisitsMergeFloorAndBodyIndependentlyInThePortableProjection() {
        compileFixture(includeImageFields = false).use { fixture ->
            val codec = fixture.archiveMergeFixture()
            val post = codec.wire.getMethod("postWithBody", Int::class.javaPrimitiveType, String::class.java)
            val unnumbered = post.invoke(null, 0, "previously seen") as ByteArray
            val numberedWithoutBody = post.invoke(null, 7, null) as ByteArray
            val numberedWithBody = post.invoke(null, 7, "now readable") as ByteArray

            val promoted = codec.project(codec.merge(unnumbered, numberedWithoutBody))
            assertEquals(7, promoted.floor)
            assertEquals(listOf(NativeOfflineTrialExportBlock.Text("previously seen")), promoted.content)
            assertEquals(listOf(NativeOfflineTrialExportBlock.Text("now readable")),
                codec.project(codec.merge(numberedWithoutBody, numberedWithBody)).content)
        }
    }

    @Test
    fun bodylessRevisitDoesNotReplaceAnUnreadableSavedPost() {
        compileFixture(includeImageFields = false).use { fixture ->
            val codec = fixture.archiveMergeFixture()
            val post = codec.wire.getMethod("postWithBody", Int::class.javaPrimitiveType, String::class.java)
            val bodyless = post.invoke(null, 7, null) as ByteArray
            val readable = post.invoke(null, 7, "recovered body") as ByteArray

            listOf(byteArrayOf(0x80.toByte()), byteArrayOf()).forEach { unreadable ->
                assertArrayEquals(unreadable, codec.merge(unreadable, bodyless))
                assertArrayEquals(readable, codec.merge(unreadable, readable))
            }
        }
    }

    @Test
    fun preferredInlinePreviewPreservesOrFillsAnOverlappingReplyBody() {
        compileFixture(includeImageFields = false).use { fixture ->
            val codec = fixture.archiveMergeFixture()
            val post = codec.wire.getMethod("postWithInlinePreview", LongArray::class.java, Long::class.javaPrimitiveType)
            val singleReadable = post.invoke(null, longArrayOf(71), 0L) as ByteArray
            val longerThin = post.invoke(null, longArrayOf(71, 72), 71L) as ByteArray
            val expected = listOf("child-71", "child-72").map { listOf(NativeOfflineTrialExportBlock.Text(it)) }

            assertEquals(expected, codec.project(codec.merge(singleReadable, longerThin)).subposts.map { it.content })
            assertEquals(expected, codec.project(codec.merge(longerThin, singleReadable)).subposts.map { it.content })
        }
    }

    private fun CompiledHostFixture.archiveMergeFixture(): ArchiveMergeFixture {
        val protocolType = Class.forName("com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialProtocol")
        val codec = protocolType.getDeclaredConstructor(ClassLoader::class.java).apply { isAccessible = true }.newInstance(loader)
        val merge = protocolType.getDeclaredMethod("mergePostBytes", ByteArray::class.java, ByteArray::class.java).apply {
            isAccessible = true
        }
        val export = protocolType.getDeclaredMethod("exportPosts", String::class.java, ByteArray::class.java, List::class.java, List::class.java).apply {
            isAccessible = true
        }
        val wire = loader.loadClass("com.squareup.wire.Wire")
        val parser = wire.getConstructor(emptyArray<Class<*>>().javaClass).newInstance(emptyArray<Class<*>>() as Any)
        val postType = loader.loadClass("tbclient.Post")
        val parse = wire.getMethod("parseFrom", ByteArray::class.java, Class::class.java)
        val floorField = postType.getField("floor")
        return ArchiveMergeFixture(
            wire,
            { stored, incoming -> merge.invoke(codec, stored, incoming) as ByteArray },
            { bytes ->
                val floor = floorField.get(parse.invoke(parser, bytes, postType)) as Int
                val result = export.invoke(codec, "555", null, listOf(NativeOfflineTrialExportPostInput(7, floor, 70, 100L, bytes)), emptyList<ByteArray>())
                (result as List<*>).single() as NativeOfflineTrialExportPost
            },
        )
    }

    private class ArchiveMergeFixture(
        val wire: Class<*>,
        val merge: (ByteArray, ByteArray) -> ByteArray,
        val project: (ByteArray) -> NativeOfflineTrialExportPost,
    )

    @Test
    fun revisitedInlinePreviewsKeepEveryObservedReplyWithoutDuplicatingIds() {
        compileFixture(includeImageFields = false).use { fixture ->
            val protocolClass = Class.forName("com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialProtocol")
            val protocol = protocolClass.getDeclaredConstructor(ClassLoader::class.java).apply {
                isAccessible = true
            }.newInstance(fixture.loader)
            val merge = protocolClass.getDeclaredMethod("mergePostBytes", ByteArray::class.java, ByteArray::class.java).apply {
                isAccessible = true
            }
            val export = protocolClass.getDeclaredMethod("exportPosts", String::class.java, ByteArray::class.java, List::class.java, List::class.java).apply {
                isAccessible = true
            }
            val wire = fixture.loader.loadClass("com.squareup.wire.Wire")
            val makePost = wire.getMethod("postWithInlinePreview", LongArray::class.java)
            val inlineIds = wire.getMethod("inlinePreviewIds", ByteArray::class.java)
            fun encoded(vararg replies: Long): ByteArray = makePost.invoke(null, replies) as ByteArray
            fun archivedReplies(bytes: ByteArray): Map<Long, List<NativeOfflineTrialExportBlock>> {
                val exported = export.invoke(protocol, "555", null, listOf(NativeOfflineTrialExportPostInput(7, 7, 70, 100L, bytes)), emptyList<ByteArray>()) as List<*>
                val replies = (exported.single() as NativeOfflineTrialExportPost).subposts
                return replies.associate { it.postId to it.content }
            }

            val first = encoded(71, 72)
            val second = merge.invoke(protocol, first, encoded(72, 73)) as ByteArray
            val third = merge.invoke(protocol, second, encoded(72, 74, 75, 76)) as ByteArray
            assertArrayEquals(longArrayOf(71, 72, 73), inlineIds.invoke(null, second) as LongArray)
            assertArrayEquals(longArrayOf(72, 74, 75, 76, 71, 73), inlineIds.invoke(null, third) as LongArray)
            assertEquals((71L..76L).associateWith { listOf(NativeOfflineTrialExportBlock.Text("child-$it")) }, archivedReplies(third))
        }
    }

    @Test
    fun hotCaptureRetainsPagePositionsAcrossPagesAndDoesNotInventThem() {
        val fixture = compileFixture()
        try {
            val protocolClass = Class.forName(
                "com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialProtocol",
                true,
                NativeOfflineTrialTargets::class.java.classLoader,
            )
            val protocol = protocolClass.getDeclaredConstructor(ClassLoader::class.java).apply {
                isAccessible = true
            }.newInstance(fixture.loader)
            val extract = protocolClass.getDeclaredMethod(
                "extractCapture",
                Int::class.javaPrimitiveType,
                Any::class.java,
                String::class.java,
                RequestContext::class.java,
            ).apply { isAccessible = true }
            val wireHelper = fixture.loader.loadClass("com.squareup.wire.Wire")
            val makePage = wireHelper.getMethod(
                "hotPageBytes",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                LongArray::class.java,
            )
            val parseResponse = wireHelper.getMethod("responseFromBytes", ByteArray::class.java)
            val responsePostIds = wireHelper.getMethod("responsePostIds", Any::class.java)
            val makeReply = wireHelper.getMethod(
                "replyPost",
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                java.lang.Long::class.java,
                Long::class.javaPrimitiveType,
            )

            fun capture(
                pageNumber: Int,
                sortType: Int,
                includeFirst: Boolean,
                vararg ids: Long,
                request: RequestContext? = RequestContext(SortMode.HOT, false),
            ) =
                extract.invoke(
                    protocol,
                    12,
                    parseResponse.invoke(null, makePage.invoke(null, pageNumber, sortType, includeFirst, ids)),
                    "555",
                    request,
                ) as NativeOfflineTrialTargets.ExtractedCapture

            val firstPage = capture(1, NativeOfflineTrialTargets.SORT_TYPE_HOT, true, 2L, 3L)
            val secondPage = capture(2, NativeOfflineTrialTargets.SORT_TYPE_HOT, false, 4L, 5L)
            val repeatedSecondPage = capture(2, NativeOfflineTrialTargets.SORT_TYPE_HOT, false, 4L, 5L)
            val switchedSort = capture(3, NativeOfflineTrialTargets.SORT_TYPE_DESC, false, 6L)
            val unknownRequest = capture(1, NativeOfflineTrialTargets.SORT_TYPE_HOT, true, 2L, 3L, request = null)
            val mismatchedRequest = capture(
                1,
                NativeOfflineTrialTargets.SORT_TYPE_HOT,
                true,
                2L,
                3L,
                request = RequestContext(SortMode.ASC, false),
            )
            val authorRequest = capture(
                1,
                NativeOfflineTrialTargets.SORT_TYPE_HOT,
                true,
                3L,
                2L,
                request = RequestContext(SortMode.HOT, true),
            )

            fun positions(capture: NativeOfflineTrialTargets.ExtractedCapture) = capture.hotOrders.associate {
                it.postId to (it.page to it.position)
            }
            assertEquals(mapOf(2L to (1 to 1), 3L to (1 to 2)), positions(firstPage))
            assertEquals(mapOf(4L to (2 to 1), 5L to (2 to 2)), positions(secondPage))
            assertEquals(positions(secondPage), positions(repeatedSecondPage))
            assertTrue(switchedSort.hotOrders.isEmpty())
            assertTrue(unknownRequest.hotOrders.isEmpty())
            assertTrue(mismatchedRequest.hotOrders.isEmpty())
            assertTrue(firstPage.hotOrders.none { it.onlyAuthor })
            assertEquals(mapOf(3L to (1 to 1), 2L to (1 to 2)), positions(authorRequest))
            assertTrue(authorRequest.hotOrders.all { it.onlyAuthor })
            firstPage.posts.forEach { saved ->
                assertArrayEquals(saved.proto, unknownRequest.posts.single { it.postId == saved.postId }.proto)
                assertArrayEquals(saved.proto, authorRequest.posts.single { it.postId == saved.postId }.proto)
            }

            val singleReply = NativeOfflineTrialReplyCapture.Reply(
                "7",
                "555",
                requireNotNull(makeReply.invoke(null, 7L, 7, 70, 100L, 0L)),
                null,
                null,
            )
            val encodeReply = protocolClass.getDeclaredMethod("encodeReply", NativeOfflineTrialReplyCapture.Reply::class.java)
                .apply { isAccessible = true }
            val encodedReply = encodeReply.invoke(protocol, singleReply) as NativeOfflineTrialTargets.EncodedReply
            assertEquals(7L, encodedReply.post.postId)
            assertEquals(7, encodedReply.post.floor)

            val responseWithNoHot = parseResponse.invoke(
                null,
                makePage.invoke(
                    null,
                    1,
                    NativeOfflineTrialTargets.SORT_TYPE_HOT,
                    true,
                    longArrayOf(2L, 3L),
                ),
            )
            val dataObj = responseWithNoHot.javaClass.getDeclaredField("data").get(responseWithNoHot)
            val sortTypeClass = Class.forName("tbclient.PbPage.PbSortType", false, fixture.loader)
            val sortCtor = sortTypeClass.getConstructor(Integer::class.java, String::class.java)
            dataObj.javaClass.getDeclaredField("pb_sort_info").set(
                dataObj,
                listOf(sortCtor.newInstance(0, "正序"), sortCtor.newInstance(1, "倒序")),
            )
            val unsupportedHot = extract.invoke(
                protocol,
                12,
                responseWithNoHot,
                "555",
                RequestContext(SortMode.HOT, false),
            ) as NativeOfflineTrialTargets.ExtractedCapture
            assertFalse(unsupportedHot.hotSortSupported)
            assertNull(unsupportedHot.hotPage)
            assertNull(unsupportedHot.defaultSortType)
            assertTrue(firstPage.hotSortSupported)

        } finally {
            fixture.close()
        }
    }

    @Test
    fun onlyAllRepliesCaptureChangesTheDefaultWithoutDroppingFilteredContent() {
        val fixture = compileFixture()
        try {
            val protocolClass = Class.forName(
                "com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialProtocol",
                true,
                NativeOfflineTrialTargets::class.java.classLoader,
            )
            val protocol = protocolClass.getDeclaredConstructor(ClassLoader::class.java).apply {
                isAccessible = true
            }.newInstance(fixture.loader)
            val extract = protocolClass.getDeclaredMethod(
                "extractCapture",
                Int::class.javaPrimitiveType,
                Any::class.java,
                String::class.java,
                RequestContext::class.java,
            ).apply { isAccessible = true }
            val wireHelper = fixture.loader.loadClass("com.squareup.wire.Wire")
            val makePage = wireHelper.getMethod(
                "hotPageBytes",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                LongArray::class.java,
            )
            val parseResponse = wireHelper.getMethod("responseFromBytes", ByteArray::class.java)
            val responseData = fixture.loader.loadClass("tbclient.PbPage.PbPageResIdl").getField("data")
            val dataType = fixture.loader.loadClass("tbclient.PbPage.DataRes")
            val userBuilderType = fixture.loader.loadClass("tbclient.User\$Builder")
            val userBuilder = userBuilderType.getConstructor().newInstance()
            userBuilderType.getField("id").set(userBuilder, 100L)
            userBuilderType.getField("name").set(userBuilder, "archived-author")
            val archivedUser = userBuilderType.getMethod("build", Boolean::class.javaPrimitiveType).invoke(userBuilder, false)

            fun response(includeFirst: Boolean, sortType: Int = NativeOfflineTrialTargets.SORT_TYPE_HOT): Any {
                val value = requireNotNull(parseResponse.invoke(
                    null,
                    makePage.invoke(
                        null,
                        if (includeFirst) 1 else 2,
                        sortType,
                        includeFirst,
                        longArrayOf(2L, 3L),
                    ),
                ))
                val data = responseData.get(value)
                dataType.getField("user_list").set(data, listOf(archivedUser))
                if (!includeFirst) {
                    dataType.getField("first_floor").set(data, null)
                    dataType.getField("first_floor_post").set(data, null)
                }
                return value
            }

            fun capture(response: Any, request: RequestContext?) = extract.invoke(
                protocol,
                12,
                response,
                "555",
                request,
            ) as NativeOfflineTrialTargets.ExtractedCapture

            val paginationResponse = response(includeFirst = false)
            val attributedPagination = capture(paginationResponse, RequestContext(SortMode.HOT, false))
            val authorDescending = capture(
                response(includeFirst = false, sortType = NativeOfflineTrialTargets.SORT_TYPE_DESC),
                RequestContext(SortMode.DESC, true),
            )
            val authorHot = capture(paginationResponse, RequestContext(SortMode.HOT, true))
            val unattributedPagination = capture(paginationResponse, null)
            val unattributedHeader = capture(response(includeFirst = true), null)

            assertEquals(NativeOfflineTrialTargets.SORT_TYPE_HOT, attributedPagination.defaultSortType)
            assertEquals(null, authorDescending.defaultSortType)
            assertEquals(null, authorHot.defaultSortType)
            assertEquals(listOf(2L, 3L), authorDescending.posts.map { it.postId })
            assertEquals(
                attributedPagination.hotOrders.map { it.copy(onlyAuthor = true) },
                authorHot.hotOrders,
            )
            assertEquals(null, unattributedPagination.defaultSortType)
            assertEquals(null, unattributedHeader.defaultSortType)
            assertEquals(null, attributedPagination.headerProto)
            assertEquals(null, unattributedPagination.headerProto)
            assertTrue(unattributedHeader.headerProto != null)
            assertEquals(listOf(2L, 3L), attributedPagination.posts.map { it.postId })
            assertEquals(listOf(2L, 3L), unattributedPagination.posts.map { it.postId })
            assertEquals(listOf(1L, 2L, 3L), unattributedHeader.posts.map { it.postId })
            listOf(attributedPagination, unattributedPagination, unattributedHeader).forEach { captured ->
                assertEquals(listOf(100L), captured.users.map { it.userId })
            }
            attributedPagination.posts.forEach { saved ->
                assertArrayEquals(saved.proto, unattributedPagination.posts.single { it.postId == saved.postId }.proto)
            }
            assertArrayEquals(attributedPagination.users.single().proto, unattributedPagination.users.single().proto)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun hotCaptureRetainsUnnumberedFloorsInTheStoredProtocol() {
        val fixture = compileFixture()
        try {
            val protocolClass = Class.forName(
                "com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialProtocol",
                true,
                NativeOfflineTrialTargets::class.java.classLoader,
            )
            val protocol = protocolClass.getDeclaredConstructor(ClassLoader::class.java).apply {
                isAccessible = true
            }.newInstance(fixture.loader)
            val extract = protocolClass.getDeclaredMethod(
                "extractCapture",
                Int::class.javaPrimitiveType,
                Any::class.java,
                String::class.java,
                RequestContext::class.java,
            ).apply { isAccessible = true }
            val wireHelper = fixture.loader.loadClass("com.squareup.wire.Wire")
            val makePage = wireHelper.getMethod(
                "hotPageBytes",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                LongArray::class.java,
            )
            val response = requireNotNull(wireHelper.getMethod("responseFromBytes", ByteArray::class.java).invoke(
                null,
                makePage.invoke(null, 2, NativeOfflineTrialTargets.SORT_TYPE_HOT, true, longArrayOf(3L, 2L)),
            ))
            val responseData = fixture.loader.loadClass("tbclient.PbPage.PbPageResIdl").getField("data")
            val responsePosts = fixture.loader.loadClass("tbclient.PbPage.DataRes").getField("post_list")
            val postType = fixture.loader.loadClass("tbclient.Post")
            val postId = postType.getField("id")
            val postFloor = postType.getField("floor")
            fun postsIn(envelope: Any): List<*> = responsePosts.get(responseData.get(envelope)) as List<*>
            postFloor.set(postsIn(response).single { postId.get(it) == 3L }, 0)

            val captured = extract.invoke(
                protocol,
                12,
                response,
                "555",
                RequestContext(SortMode.HOT, false),
            ) as NativeOfflineTrialTargets.ExtractedCapture
            assertEquals(listOf(1L to 1, 3L to 0, 2L to 2), captured.posts.map { it.postId to it.floor })
            assertEquals(listOf(HotOrder(false, 3L, 2, 1), HotOrder(false, 2L, 2, 2)), captured.hotOrders)
            val wire = wireHelper.getConstructor(emptyArray<Class<*>>().javaClass).newInstance(emptyArray<Class<*>>() as Any)
            val parse = wireHelper.getMethod("parseFrom", ByteArray::class.java, Class::class.java)
            captured.posts.forEach { saved ->
                assertEquals(saved.floor, postFloor.get(parse.invoke(wire, saved.proto, postType)))
            }
        } finally {
            fixture.close()
        }
    }

    @Test
    fun capturesAndExportsInlineSubpostsWithNoEmbeddedThreadId() {
        val fixture = compileFixture(includeImageFields = true)
        try {
            val loader = fixture.loader
            val protocolClass = Class.forName(
                "com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialProtocol",
                true,
                NativeOfflineTrialTargets::class.java.classLoader,
            )
            val protocol = protocolClass.getDeclaredConstructor(ClassLoader::class.java).apply {
                isAccessible = true
            }.newInstance(loader)
            val extract = protocolClass.getDeclaredMethod(
                "extractCapture",
                Int::class.javaPrimitiveType,
                Any::class.java,
                String::class.java,
                RequestContext::class.java,
            ).apply { isAccessible = true }
            val export = protocolClass.getDeclaredMethod(
                "exportPosts", String::class.java, ByteArray::class.java, List::class.java, List::class.java,
            )
                .apply { isAccessible = true }
            val wireHelper = loader.loadClass("com.squareup.wire.Wire")
            val pageBytes = wireHelper.getMethod(
                "hotPageBytes",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                LongArray::class.java,
            ).invoke(null, 1, NativeOfflineTrialTargets.SORT_TYPE_ASC, true, longArrayOf(2L))
            val response = requireNotNull(wireHelper.getMethod("responseFromBytes", ByteArray::class.java).invoke(null, pageBytes))
            val data = loader.loadClass("tbclient.PbPage.PbPageResIdl").getField("data").get(response)
            val postType = loader.loadClass("tbclient.Post")
            val postId = postType.getField("id")
            val pagePosts = loader.loadClass("tbclient.PbPage.DataRes").getField("post_list").get(data) as List<*>
            val parentPost = requireNotNull(pagePosts.single { postId.get(it) == 2L })
            val postThreadId = postType.getField("tid")
            postThreadId.set(pagePosts.single { postId.get(it) == 1L }, null)
            postThreadId.set(parentPost, 0L)
            val userBuilderType = loader.loadClass("tbclient.User\$Builder")
            val userBuilder = userBuilderType.getConstructor().newInstance()
            userBuilderType.getField("id").set(userBuilder, 300L)
            userBuilderType.getField("name_show").set(userBuilder, "Inline Nickname")
            userBuilderType.getField("portrait").set(userBuilder, "inline-portrait")
            val inlineAuthor = requireNotNull(userBuilderType.getMethod("build", Boolean::class.javaPrimitiveType).invoke(userBuilder, false))
            val contentBuilderType = loader.loadClass("tbclient.PbContent\$Builder")
            val buildContent = contentBuilderType.getMethod("build", Boolean::class.javaPrimitiveType)
            val textBuilder = contentBuilderType.getConstructor().newInstance()
            contentBuilderType.getField("type").set(textBuilder, 0)
            contentBuilderType.getField("text").set(textBuilder, "saved inline text")
            val inlineText = requireNotNull(buildContent.invoke(textBuilder, false))
            val imageBuilder = contentBuilderType.getConstructor().newInstance()
            contentBuilderType.getField("type").set(imageBuilder, 3)
            contentBuilderType.getField("text").set(imageBuilder, "inline image")
            contentBuilderType.getField("src").set(imageBuilder, "https://images.example.test/inline-display.jpg")
            contentBuilderType.getField("origin_src").set(imageBuilder, "https://images.example.test/inline-original.jpg")
            contentBuilderType.getField("pic_id").set(imageBuilder, 700L)
            contentBuilderType.getField("origin_size").set(imageBuilder, 4096)
            val inlineImage = requireNotNull(buildContent.invoke(imageBuilder, false))
            val childBuilderType = loader.loadClass("tbclient.SubPostList\$Builder")
            val childBuilder = childBuilderType.getConstructor().newInstance()
            childBuilderType.getField("id").set(childBuilder, 7L)
            childBuilderType.getField("time").set(childBuilder, 70)
            childBuilderType.getField("author_id").set(childBuilder, 300L)
            childBuilderType.getField("author").set(childBuilder, inlineAuthor)
            childBuilderType.getField("content").set(childBuilder, listOf(inlineText, inlineImage))
            val inlineChild = requireNotNull(childBuilderType.getMethod("build", Boolean::class.javaPrimitiveType).invoke(childBuilder, false))
            val subPostBuilderType = loader.loadClass("tbclient.SubPost\$Builder")
            val subPostBuilder = subPostBuilderType.getConstructor().newInstance()
            subPostBuilderType.getField("pid").set(subPostBuilder, 2L)
            subPostBuilderType.getField("sub_post_list").set(subPostBuilder, listOf(inlineChild))
            val inlineChildren = requireNotNull(subPostBuilderType.getMethod("build", Boolean::class.javaPrimitiveType).invoke(subPostBuilder, false))
            postType.getField("sub_post_list").set(parentPost, inlineChildren)

            val captured = extract.invoke(protocol, 12, response, "555", RequestContext(SortMode.ASC, false)) as NativeOfflineTrialTargets.ExtractedCapture
            assertEquals(listOf(1L, 2L), captured.posts.map { it.postId })
            assertEquals(listOf("inline-portrait"), captured.users.single { it.userId == 300L }.portraits)
            val savedParent = captured.posts.single { it.postId == 2L }
            val descriptor = savedParent.images.single()
            assertEquals(7L, descriptor.postId)
            assertEquals("https://images.example.test/inline-display.jpg", descriptor.displayUrl)
            assertEquals("https://images.example.test/inline-original.jpg", descriptor.originalUrl)
            assertEquals(700L, descriptor.picId)
            assertEquals(4096L, descriptor.originSize)
            val wire = wireHelper.getConstructor(emptyArray<Class<*>>().javaClass).newInstance(emptyArray<Class<*>>() as Any)
            val savedPost = requireNotNull(wireHelper.getMethod("parseFrom", ByteArray::class.java, Class::class.java).invoke(wire, savedParent.proto, postType))
            assertEquals(0L, postThreadId.get(savedPost))
            assertEquals(2L, loader.loadClass("tbclient.SubPost").getField("pid").get(postType.getField("sub_post_list").get(savedPost)))

            val inputs = captured.posts.map { NativeOfflineTrialExportPostInput(it.postId, it.floor, it.createdAt, it.authorId, it.proto) }
            val users = captured.users.map { it.proto }
            val exported = (export.invoke(protocol, "555", captured.headerProto, inputs, users) as List<*>)
                .map { it as NativeOfflineTrialExportPost }
            assertEquals(listOf(1L, 2L), exported.map { it.postId })
            val exportedParent = exported.single { it.postId == 2L }
            assertEquals(2, exportedParent.floor)
            assertEquals(100L, exportedParent.authorId)
            assertEquals(listOf(NativeOfflineTrialExportBlock.Text("reply-2")), exportedParent.content)
            val exportedChild = exportedParent.subposts.single()
            assertEquals(7L, exportedChild.postId)
            assertEquals(0, exportedChild.floor)
            assertEquals(70, exportedChild.createdAt)
            assertEquals(300L, exportedChild.authorId)
            assertEquals("Inline Nickname", exportedChild.author?.nickname)
            assertEquals(listOf("inline-portrait"), exportedChild.author?.portraits)
            assertEquals(listOf(
                NativeOfflineTrialExportBlock.Text("saved inline text"),
                NativeOfflineTrialExportBlock.Image(descriptor.key, "inline image"),
            ), exportedChild.content)

            val extractPortable = protocolClass.getDeclaredMethod(
                "extractCapture",
                Int::class.javaPrimitiveType,
                Any::class.java,
                String::class.java,
                RequestContext::class.java,
                Boolean::class.javaPrimitiveType,
            ).apply { isAccessible = true }
            val portable = extractPortable.invoke(protocol, 12, response, "555", RequestContext(SortMode.ASC, false), false)
                as NativeOfflineTrialTargets.ExtractedCapture
            val portableParent = portable.posts.single { it.postId == 2L }
            assertTrue(portableParent.proto.isEmpty())
            assertEquals(exportedParent, portableParent.readable)
            assertEquals(listOf(descriptor), portableParent.images)

            assertTrue(assertThrows(InvocationTargetException::class.java) {
                export.invoke(protocol, "777", captured.headerProto, inputs, users)
            }.targetException is IllegalArgumentException)

            postThreadId.set(savedPost, 777L)
            val foreignPost = postType.getMethod("toByteArray").invoke(savedPost) as ByteArray
            val conflictingInputs = inputs.map { input -> if (input.postId == 2L) input.copy(proto = foreignPost) else input }
            assertTrue(assertThrows(InvocationTargetException::class.java) {
                export.invoke(protocol, "555", captured.headerProto, conflictingInputs, users)
            }.targetException is IllegalArgumentException)
        } finally {
            fixture.close()
        }
    }

    /** Protocol fixtures declare only their fields; the same copy/build contract is used by each message. */
    private fun messageSource(path: String, definition: String): String {
        val type = path.substringAfterLast('/').removeSuffix(".java")
        val pkg = path.substringBeforeLast('/').replace('/', '.')
        val fields = definition.split(';').filter(String::isNotBlank)
        val names = fields.map { it.substringAfterLast(' ') }
        val declarations = fields.joinToString("\n") { "public $it;" }
        fun copy(from: String) = names.joinToString("\n") { "this.$it = $from.$it;" }
        return """
            package $pkg;
            import com.squareup.wire.Message;
            import java.util.List;
            import tbclient.*;
            import tbclient.Error;
            public class $type extends Message {
                $declarations
                public $type(Builder b) { ${copy("b")} }
                public static class Builder {
                    $declarations
                    public Builder() {}
                    public Builder($type value) { ${copy("value")} }
                    public $type build(boolean fill) { return new $type(this); }
                }
            }
        """
    }

    private fun compileFixture(
        includeImageFields: Boolean = true,
        includeSortMenuBuilder: Boolean = true,
        includeSortType: Boolean = true,
    ): CompiledHostFixture {
        val imageFields = if (includeImageFields)
            ";String src;String bsize;String big_cdn_src;String big_src;String cdn_src;String cdn_src_active;String origin_src;String dynamic;Integer is_long_pic;Integer show_original_btn;Long pic_id;Integer origin_size;Integer width;Integer height;String scheme" else ""
        val sources = mapOf(
            "com/squareup/wire/Message.java" to """
                package com.squareup.wire;
                import java.io.ByteArrayOutputStream;
                import java.io.ObjectOutputStream;
                import java.io.Serializable;
                public abstract class Message implements Serializable {
                    public byte[] toByteArray() {
                        try {
                            ByteArrayOutputStream out = new ByteArrayOutputStream();
                            ObjectOutputStream oos = new ObjectOutputStream(out);
                            oos.writeObject(this);
                            oos.flush();
                            return out.toByteArray();
                        } catch (Exception e) { throw new RuntimeException(e); }
                    }
                }
            """,
            "com/squareup/wire/Wire.java" to """
                package com.squareup.wire;
                import java.io.ByteArrayInputStream;
                import java.io.IOException;
                import java.io.ObjectInputStream;
                import java.io.ObjectStreamClass;
                import java.util.ArrayList;
                import java.util.Collections;
                import java.util.List;
                import tbclient.Agree;
                import tbclient.Error;
                import tbclient.Forum;
                import tbclient.Page;
                import tbclient.PbContent;
                import tbclient.PbPage.DataRes;
                import tbclient.PbPage.PbPageResIdl;
                import tbclient.PbPage.PbSortType;
                import tbclient.Post;
                import tbclient.SubPost;
                import tbclient.SubPostList;
                import tbclient.ThreadInfo;
                public class Wire {
                    public Wire(Class<?>[] classes) {}
                    public Message parseFrom(byte[] bytes, Class<?> type) throws IOException {
                        try {
                            ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(bytes)) {
                                @Override
                                protected Class<?> resolveClass(ObjectStreamClass desc) throws IOException, ClassNotFoundException {
                                    return Class.forName(desc.getName(), false, Wire.class.getClassLoader());
                                }
                            };
                            return (Message) ois.readObject();
                        } catch (ClassNotFoundException e) { throw new IOException(e); }
                    }
                    public static byte[] headerBytes(long tid, Long firstAuthorId, int sortType) {
                        PbContent.Builder textContent = new PbContent.Builder();
                        textContent.type = 0;
                        textContent.text = "hello";
                        Post.Builder first = new Post.Builder();
                        first.id = 1L;
                        first.tid = tid;
                        first.floor = 1;
                        first.time = 10;
                        first.author_id = firstAuthorId;
                        first.content = Collections.singletonList(textContent.build(false));
                        Post firstPost = first.build(false);
                        ThreadInfo.Builder ti = new ThreadInfo.Builder();
                        ti.id = tid;
                        ti.title = "t";
                        ti.fname = "f";
                        Page.Builder pg = new Page.Builder();
                        pg.has_more = 1;
                        pg.has_prev = 0;
                        pg.current_page = 1;
                        pg.total_page = 2;
                        pg.new_total_page = 2;
                        DataRes.Builder dr = new DataRes.Builder();
                        dr.thread = ti.build(false);
                        dr.forum = new Forum.Builder().build(false);
                        dr.page = pg.build(false);
                        dr.post_list = Collections.singletonList(firstPost);
                        dr.user_list = Collections.emptyList();
                        dr.first_floor = firstPost;
                        dr.first_floor_post = firstPost;
                        ${if (includeSortType) "dr.sort_type = sortType;" else ""}
                        dr.pb_sort_info = new ArrayList<>();
                        dr.pb_sort_info.add(new PbSortType(0, "saved ascending"));
                        dr.pb_sort_info.add(new PbSortType(1, "saved descending"));
                        dr.pb_sort_info.add(new PbSortType(2, "saved hot"));
                        Error.Builder err = new Error.Builder();
                        err.errorno = 0;
                        PbPageResIdl.Builder env = new PbPageResIdl.Builder();
                        env.data = dr.build(false);
                        env.error = err.build(false);
                        return env.build(false).toByteArray();
                    }
                    public static byte[] postBytes(long id, int floor, int time, Long authorId, long agreeNum) {
                        PbContent.Builder textContent = new PbContent.Builder();
                        textContent.type = 0;
                        textContent.text = "reply-" + id;
                        Post.Builder pb = new Post.Builder();
                        pb.id = id;
                        pb.tid = 555L;
                        pb.floor = floor;
                        pb.time = time;
                        pb.author_id = authorId;
                        pb.agree = new Agree(agreeNum);
                        pb.content = Collections.singletonList(textContent.build(false));
                        return pb.build(false).toByteArray();
                    }
                    public static Post replyPost(long id, int floor, int time, Long authorId, long agreeNum) {
                        PbContent.Builder textContent = new PbContent.Builder();
                        textContent.type = 0;
                        textContent.text = "reply-" + id;
                        Post.Builder pb = new Post.Builder();
                        pb.id = id;
                        pb.tid = 555L;
                        pb.floor = floor;
                        pb.time = time;
                        pb.author_id = authorId;
                        pb.agree = new Agree(agreeNum);
                        pb.content = Collections.singletonList(textContent.build(false));
                        return pb.build(false);
                    }
                    public static byte[] postWithBody(int floor, String text) {
                        Post post = replyPost(7L, floor, 70, 100L, 5L);
                        if (text == null) post.content = Collections.emptyList();
                        else post.content.get(0).text = text;
                        return post.toByteArray();
                    }
                    public static byte[] postWithInlinePreview(long[] replyIds) {
                        return postWithInlinePreview(replyIds, 0L);
                    }
                    public static byte[] postWithInlinePreview(long[] replyIds, long emptyChild) {
                        Post post = replyPost(7L, 7, 70, 100L, 5L);
                        SubPost.Builder preview = new SubPost.Builder();
                        preview.pid = 7L;
                        preview.sub_post_list = new ArrayList<>();
                        for (long id : replyIds) {
                            PbContent.Builder text = new PbContent.Builder();
                            text.type = 0;
                            text.text = "child-" + id;
                            SubPostList.Builder reply = new SubPostList.Builder();
                            reply.id = id;
                            reply.content = id == emptyChild ? Collections.emptyList() : Collections.singletonList(text.build(false));
                            preview.sub_post_list.add(reply.build(false));
                        }
                        post.sub_post_list = preview.build(false);
                        return post.toByteArray();
                    }
                    public static long[] inlinePreviewIds(byte[] bytes) throws IOException {
                        Post post = (Post) new Wire(new Class<?>[0]).parseFrom(bytes, Post.class);
                        return post.sub_post_list.sub_post_list.stream().mapToLong(reply -> reply.id).toArray();
                    }
                    public static byte[] hotPageBytes(int currentPage, int sortType, boolean includeFirstFloor, long[] replyIds) {
                        Post first = replyPost(1L, 1, 10, 100L, 0L);
                        List<Post> pagePosts = new ArrayList<>();
                        if (includeFirstFloor) pagePosts.add(first);
                        for (long id : replyIds) pagePosts.add(replyPost(id, (int) id, (int) (id * 10), 100L, id));
                        ThreadInfo.Builder ti = new ThreadInfo.Builder();
                        ti.id = 555L;
                        ti.title = "t";
                        ti.fname = "f";
                        Page.Builder pg = new Page.Builder();
                        pg.has_more = 1;
                        pg.has_prev = currentPage > 1 ? 1 : 0;
                        pg.current_page = currentPage;
                        pg.total_page = 3;
                        pg.new_total_page = 3;
                        DataRes.Builder dr = new DataRes.Builder();
                        dr.thread = ti.build(false);
                        dr.forum = new Forum.Builder().build(false);
                        dr.page = pg.build(false);
                        dr.post_list = pagePosts;
                        dr.user_list = Collections.emptyList();
                        dr.first_floor = first;
                        dr.first_floor_post = first;
                        ${if (includeSortType) "dr.sort_type = sortType;" else ""}
                        Error.Builder err = new Error.Builder();
                        err.errorno = 0;
                        PbPageResIdl.Builder env = new PbPageResIdl.Builder();
                        env.data = dr.build(false);
                        env.error = err.build(false);
                        return env.build(false).toByteArray();
                    }
                    public static Object responseFromBytes(byte[] bytes) throws IOException {
                        return new Wire(new Class<?>[0]).parseFrom(bytes, PbPageResIdl.class);
                    }
                    public static List<Long> responsePostIds(Object resp) {
                        PbPageResIdl env = (PbPageResIdl) resp;
                        List<Long> ids = new ArrayList<>();
                        for (Post p : env.data.post_list) ids.add(p.id);
                        return ids;
                    }
                    public static Integer responseSortType(Object resp) {
                        return ${if (includeSortType) "((PbPageResIdl) resp).data.sort_type" else "null"};
                    }
                    public static List<String> responseSortOptions(Object resp) {
                        List<String> options = new ArrayList<>();
                        List<PbSortType> savedOptions = ((PbPageResIdl) resp).data.pb_sort_info;
                        if (savedOptions == null) return options;
                        for (PbSortType item : savedOptions) {
                            options.add(item.sort_type + ":" + item.sort_name);
                        }
                        return options;
                    }
                    public static Integer responseHasMore(Object resp) {
                        return ((PbPageResIdl) resp).data.page.has_more;
                    }
                }
            """,
            "tbclient/Error.java" to messageSource("tbclient/Error.java", "Integer errorno"),
            "tbclient/ThreadInfo.java" to messageSource("tbclient/ThreadInfo.java", "Long id;String title;String fname"),
            "tbclient/Forum.java" to messageSource("tbclient/Forum.java", "String name"),
            "tbclient/Page.java" to messageSource("tbclient/Page.java", "Integer has_more;Integer has_prev;Integer current_page;Integer total_page;Integer new_total_page"),
            "tbclient/Agree.java" to """
                package tbclient;
                import java.io.Serializable;
                public class Agree implements Serializable {
                    public Long agree_num;
                    public Agree(Long agree_num) { this.agree_num = agree_num; }
                }
            """,
            "tbclient/User.java" to messageSource("tbclient/User.java", "Long id;String name;String name_show;String portrait;String portraith;String avatar_url"),
            "tbclient/PbContent.java" to messageSource("tbclient/PbContent.java", "Integer type;String text" + imageFields),
            "tbclient/SubPost.java" to messageSource("tbclient/SubPost.java", "Long pid;List<SubPostList> sub_post_list"),
            "tbclient/SubPostList.java" to messageSource("tbclient/SubPostList.java", "Long id;Integer time;Long author_id;User author;List<PbContent> content"),
            "tbclient/Post.java" to messageSource("tbclient/Post.java", "Long id;Long tid;Integer floor;Integer time;List<PbContent> content;Integer is_ad_thread_post;Long author_id;User author;Agree agree;Integer sub_post_number;SubPost sub_post_list;String floor_schema"),
            "tbclient/PbPage/PbSortType.java" to """
                package tbclient.PbPage;
                import com.squareup.wire.Message;
                public class PbSortType extends Message {
                    public Integer sort_type;
                    public String sort_name;
                    public PbSortType(Integer sortType, String sortName) {
                        this.sort_type = sortType; this.sort_name = sortName;
                    }
                    ${if (includeSortMenuBuilder) """
                    public static class Builder {
                        public Integer sort_type;
                        public String sort_name;
                        public Builder() {}
                        public Builder(PbSortType source) {
                            this.sort_type = source.sort_type; this.sort_name = source.sort_name;
                        }
                        public PbSortType build(boolean fill) { return new PbSortType(this.sort_type, this.sort_name); }
                    }
                    """ else ""}
                }
            """,
            "tbclient/PbPage/DataRes.java" to messageSource("tbclient/PbPage/DataRes.java", "ThreadInfo thread;Forum forum;Page page;List<Post> post_list;List<User> user_list;Post first_floor;Post first_floor_post;List<PbSortType> pb_sort_info" + if (includeSortType) ";Integer sort_type" else ""),
            "tbclient/PbPage/PbPageResIdl.java" to messageSource("tbclient/PbPage/PbPageResIdl.java", "DataRes data;Error error"),
        )
        return CompiledHostFixture.compile(sources, javaClass.classLoader,
            isolatedPackages = listOf("tbclient.", "com.squareup.wire."))
    }
}
