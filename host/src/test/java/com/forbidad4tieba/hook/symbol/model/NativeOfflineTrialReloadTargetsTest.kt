package com.forbidad4tieba.hook.symbol.model

import com.forbidad4tieba.hook.symbol.contract.NativeOfflineTrialContract
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets.Family
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets.FieldSpec
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets.Kind
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets.Legacy
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets.MethodSpec
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets.Modern
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.SortMode
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.json.JSONObject
import org.junit.Test

class NativeOfflineTrialReloadTargetsTest {
    @Test
    fun rejectsRequestsWithUnknownSortModes() {
        val fixture = compileFixture()
        try {
            val loader = fixture.loader
            val targets = Modern(loader, modernDescriptor())
            val httpClass = loader.loadClass("com.baidu.adp.framework.message.HttpMessage")
            val messageClass = loader.loadClass("com.baidu.tieba.pb.pagebrowser.net.PageBrowserRequestMessage")
            val modelClass = loader.loadClass("com.baidu.tieba.testfixture.ModernFullModel")
            val message = messageClass.getConstructor(
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            ).newInstance(99, false, 4, 1)
            val http = httpClass.getConstructor(Any::class.java, Map::class.java, Map::class.java).newInstance(
                message,
                mapOf("thread_id" to "987654"),
                emptyMap<String, Any>(),
            )
            val model = modelClass.getConstructor(httpClass, Int::class.javaPrimitiveType).newInstance(http, 4)

            assertNull(targets.classify(model))
        } finally {
            fixture.close()
        }
    }

    @Test
    fun keepsSortAndAuthorSelectionsIndependentForModernAndLegacyRequests() {
        val fixture = compileFixture()
        try {
            val loader = fixture.loader
            val modernTargets = Modern(loader, modernDescriptor())
            val legacyTargets = Legacy(loader, legacyDescriptor())
            val httpClass = loader.loadClass("com.baidu.adp.framework.message.HttpMessage")
            val httpConstructor = httpClass.getConstructor(Any::class.java, Map::class.java, Map::class.java)
            val modernMessageConstructor = loader.loadClass("com.baidu.tieba.pb.pagebrowser.net.PageBrowserRequestMessage")
                .getConstructor(Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            val modernModelConstructor = loader.loadClass("com.baidu.tieba.testfixture.ModernFullModel")
                .getConstructor(httpClass, Int::class.javaPrimitiveType)
            val legacyMessageConstructor = loader.loadClass("com.baidu.tieba.pb.PbPageRequestMessage")
                .getConstructor(Long::class.javaPrimitiveType, Integer::class.java, Integer::class.java, Integer::class.java, Int::class.javaPrimitiveType)
            val legacyModelConstructor = loader.loadClass("com.baidu.tieba.testfixture.LegacyFullModel")
                .getConstructor(httpClass, Int::class.javaPrimitiveType)
            val dataClass = loader.loadClass("tbclient.PbPage.DataReq")
            val dataConstructor = dataClass.getConstructor(java.lang.Long::class.java, Integer::class.java, Integer::class.java, Integer::class.java)
            val envelopeConstructor = loader.loadClass("tbclient.PbPage.PbPageReqIdl").getConstructor(dataClass)

            listOf(0 to SortMode.ASC, 1 to SortMode.DESC, 2 to SortMode.HOT).forEach { (rawSort, expectedSort) ->
                listOf(false, true).forEach { onlyAuthor ->
                    val modernMessage = modernMessageConstructor.newInstance(rawSort, onlyAuthor, 4, 1)
                    val modernHttp = httpConstructor.newInstance(modernMessage, mapOf("thread_id" to "987654"), emptyMap<String, Any>())
                    val modern = requireNotNull(modernTargets.classify(modernModelConstructor.newInstance(modernHttp, 4)))
                    assertEquals(expectedSort to onlyAuthor, modern.sortMode to modern.onlyAuthor)

                    val lz = if (onlyAuthor) 1 else 0
                    val legacyMessage = legacyMessageConstructor.newInstance(987654L, rawSort, lz, 1, 9)
                    val proto = envelopeConstructor.newInstance(dataConstructor.newInstance(987654L, rawSort, lz, 1))
                    val legacyHttp = httpConstructor.newInstance(legacyMessage, emptyMap<String, String>(), mapOf("data" to proto))
                    val legacy = requireNotNull(legacyTargets.classify(legacyModelConstructor.newInstance(legacyHttp, 9)))
                    assertEquals(expectedSort to onlyAuthor, legacy.sortMode to legacy.onlyAuthor)
                }
            }
        } finally {
            fixture.close()
        }
    }

    @Test
    fun classifiesModernAndLegacyRequestsAndSuppliesLegacyResult() {
        val fixture = compileFixture()
        val loader = fixture.loader
        val modernTargets = Modern(loader, modernDescriptor())
        val legacyTargets = Legacy(loader, legacyDescriptor())

        val httpClass = loader.loadClass("com.baidu.adp.framework.message.HttpMessage")
        val pbBrowserMsgClass = loader.loadClass("com.baidu.tieba.pb.pagebrowser.net.PageBrowserRequestMessage")
        val pbPageMsgClass = loader.loadClass("com.baidu.tieba.pb.PbPageRequestMessage")
        val listReqIdlClass = loader.loadClass("tbclient.PbList.PbListReqIdl")
        val listDataReqClass = loader.loadClass("tbclient.PbList.DataReq")

        val listDataReq = listDataReqClass.getConstructor(java.lang.Long::class.java, Integer::class.java, Integer::class.java, Integer::class.java)
            .newInstance(987654L, 0, 1, 1)
        val listIdl = listReqIdlClass.getConstructor(listDataReqClass).newInstance(listDataReq)
        val modernMsg = pbBrowserMsgClass.getConstructor(
            Int::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        ).newInstance(2, true, 4, 1)
        val modernHttp = httpClass.getConstructor(Any::class.java, Map::class.java, Map::class.java).newInstance(
            modernMsg,
            mapOf("thread_id" to "987654"),
            mapOf("data" to listIdl),
        )
        val modernFull = loader.loadClass("com.baidu.tieba.testfixture.ModernFullModel")
            .getConstructor(httpClass, Int::class.javaPrimitiveType)
            .newInstance(modernHttp, 4)
        val modernReq = modernTargets.classify(modernFull)
        assertNotNull(modernReq)
        assertEquals(Kind.FULL, modernReq!!.kind)
        assertEquals("987654", modernReq.threadId)
        assertEquals(SortMode.HOT, modernReq.sortMode)
        assertSame(modernMsg, modernReq.pageTag)
        assertTrue(modernReq.onlyAuthor)
        assertFalse(modernReq.isExplicitPagination)

        val modernAdx = loader.loadClass("com.baidu.tieba.testfixture.ModernAdxModel")
            .getConstructor(httpClass, Int::class.javaPrimitiveType)
            .newInstance(modernHttp, 1)
        val adxReq = modernTargets.classify(modernAdx)
        assertNotNull(adxReq)
        assertEquals(Kind.ADX, adxReq!!.kind)
        assertEquals("987654", adxReq.threadId)

        val modernPage2Msg = pbBrowserMsgClass.getConstructor(
            Int::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        ).newInstance(1, false, 1, 2)
        val modernPage2Http = httpClass.getConstructor(Any::class.java, Map::class.java, Map::class.java).newInstance(
            modernPage2Msg,
            mapOf("thread_id" to "987654"),
            emptyMap<String, Any>(),
        )
        val modernPage2Full = loader.loadClass("com.baidu.tieba.testfixture.ModernFullModel")
            .getConstructor(httpClass, Int::class.javaPrimitiveType)
            .newInstance(modernPage2Http, 1)
        val page2Req = modernTargets.classify(modernPage2Full)
        assertNotNull(page2Req)
        assertEquals(SortMode.DESC, page2Req!!.sortMode)
        assertSame(modernPage2Msg, page2Req.pageTag)
        assertFalse(page2Req.onlyAuthor)
        assertTrue(page2Req.isExplicitPagination)
        assertEquals(2, page2Req.replayPageNumber)

        val sortChangeMessage = pbBrowserMsgClass.getConstructor(
            Int::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        ).newInstance(1, false, 3, 3)
        val sortChangeHttp = httpClass.getConstructor(Any::class.java, Map::class.java, Map::class.java).newInstance(
            sortChangeMessage,
            mapOf("thread_id" to "987654"),
            emptyMap<String, Any>(),
        )
        val sortChangeModel = modernFull.javaClass.getConstructor(httpClass, Int::class.javaPrimitiveType)
            .newInstance(sortChangeHttp, 3)
        val sortChange = requireNotNull(modernTargets.classify(sortChangeModel))
        assertFalse(sortChange.isExplicitPagination)
        assertEquals(3, sortChange.pageNumber)
        assertEquals(3, sortChange.replayPageNumber)

        val legacyMsg = pbPageMsgClass.getConstructor(
            Long::class.javaPrimitiveType,
            Integer::class.java,
            Integer::class.java,
            Integer::class.java,
            Int::class.javaPrimitiveType,
        ).newInstance(112233L, 1, 1, 1, 9)
        val pageReqIdlClass = loader.loadClass("tbclient.PbPage.PbPageReqIdl")
        val pageDataReqClass = loader.loadClass("tbclient.PbPage.DataReq")
        val pageDataReq = pageDataReqClass.getConstructor(
            java.lang.Long::class.java,
            Integer::class.java,
            Integer::class.java,
            Integer::class.java,
        ).newInstance(112233L, 1, 1, 1)
        val pageIdl = pageReqIdlClass.getConstructor(pageDataReqClass).newInstance(pageDataReq)
        val legacyHttp = httpClass.getConstructor(Any::class.java, Map::class.java, Map::class.java).newInstance(
            legacyMsg,
            emptyMap<String, String>(),
            mapOf("data" to pageIdl),
        )
        val legacyFull = loader.loadClass("com.baidu.tieba.testfixture.LegacyFullModel")
            .getConstructor(httpClass, Int::class.javaPrimitiveType)
            .newInstance(legacyHttp, 9)
        val legacyReq = legacyTargets.classify(legacyFull)
        assertNotNull(legacyReq)
        assertEquals(Kind.FULL, legacyReq!!.kind)
        assertEquals("112233", legacyReq.threadId)
        assertEquals(SortMode.DESC, legacyReq.sortMode)
        assertSame(legacyMsg, legacyReq.pageTag)
        assertTrue(legacyReq.onlyAuthor)
        assertFalse(legacyReq.isExplicitPagination)

        val payload = Any()
        legacyTargets.supplyResult(legacyFull, payload)
        val commonClass = loader.loadClass(NativeOfflineTrialReloadTargets.COMMON_REQUEST_MODEL_CLASS)
        assertSame(payload, commonClass.getDeclaredField("result").get(legacyFull))
        assertEquals(0, commonClass.getDeclaredField("lastCode").getInt(legacyFull))

        legacyTargets.supplyResult(legacyFull, null)
        assertNull(commonClass.getDeclaredField("result").get(legacyFull))
        assertEquals(-2, commonClass.getDeclaredField("lastCode").getInt(legacyFull))

        fixture.close()
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDescriptorWithInvalidVersion() {
        val fixture = compileFixture()
        try {
            Modern(fixture.loader, JSONObject(modernDescriptor()).put("v", 2).toString())
        } finally {
            fixture.close()
        }
    }

    @Test
    fun modernRestoreDoesNotRequireLegacyClassesOrAValidLegacyDescriptor() = compileFixture().use { fixture ->
        val loader = withoutClasses(fixture.loader, NativeOfflineTrialReloadTargets.COMMON_REQUEST_MODEL_CLASS,
            "com.baidu.tieba.pb.PbPageRequestMessage")
        for (unavailable in listOf(null, modernDescriptor())) {
            val symbols = buildHookSymbols {
                this[NativeOfflineTrialContract.modernReloadDescriptor] = modernDescriptor()
                this[NativeOfflineTrialContract.legacyReloadDescriptor] = unavailable
            }
            assertNotNull(NativeOfflineTrialContract.restoreModernReload(loader, symbols))
            assertNull(NativeOfflineTrialContract.restoreLegacyReload(fixture.loader, symbols))
        }
    }

    @Test
    fun legacyRestoreDoesNotRequireModernClassesOrAValidModernDescriptor() = compileFixture().use { fixture ->
        val loader = withoutClasses(fixture.loader, NativeOfflineTrialReloadTargets.BASE_REQUEST_MODEL_CLASS,
            NativeOfflineTrialReloadTargets.CANCELLABLE_CONTINUATION_CLASS, NativeOfflineTrialReloadTargets.PAGE_BROWSER_REQUEST_MESSAGE_CLASS)
        for (unavailable in listOf(null, legacyDescriptor())) {
            val symbols = buildHookSymbols {
                this[NativeOfflineTrialContract.modernReloadDescriptor] = unavailable
                this[NativeOfflineTrialContract.legacyReloadDescriptor] = legacyDescriptor()
            }
            assertNull(NativeOfflineTrialContract.restoreModernReload(fixture.loader, symbols))
            assertNotNull(NativeOfflineTrialContract.restoreLegacyReload(loader, symbols))
        }
    }

    @Test
    fun rejectsMissingCompletionDescriptors() {
        val fixture = compileFixture()
        try {
            listOf(
                Family.MODERN to listOf("methods" to "notify", "fields" to "result", "fields" to "continuation", "fields" to "latch"),
                Family.LEGACY to listOf("methods" to "notify", "fields" to "latch"),
            ).forEach { (family, missing) ->
                missing.forEach { (group, key) ->
                    rejectInvalid(fixture.loader, family) { it.getJSONObject(group).remove(key) }
                }
            }
        } finally {
            fixture.close()
        }
    }

    @Test
    fun rejectsInvalidCompletionSignaturesAndFields() {
        val fixture = compileFixture()
        try {
            Family.entries.forEach { family ->
                rejectInvalid(fixture.loader, family) { descriptor ->
                    val methods = descriptor.getJSONObject("methods")
                    methods.put("notify", methods.getJSONObject("request"))
                }
            }
            listOf(
                Triple(Family.MODERN, "result", FieldSpec(MODERN_BASE, "requestType", "int")),
                Triple(Family.MODERN, "result", FieldSpec(MODERN_BASE, "ordinaryResult", "java.lang.Object")),
                Triple(Family.LEGACY, "result", FieldSpec(LEGACY_BASE, "ordinaryResult", "java.lang.Object")),
                Triple(Family.MODERN, "continuation", FieldSpec(MODERN_BASE, "ordinaryResult", "java.lang.Object")),
                Triple(Family.MODERN, "latch", FieldSpec(MODERN_BASE, "finalObject", "java.lang.Object")),
                Triple(Family.LEGACY, "latch", FieldSpec(LEGACY_BASE, "mutableLatch", "java.util.concurrent.CountDownLatch")),
            ).forEach { (family, key, invalidField) ->
                rejectInvalid(fixture.loader, family) { descriptor ->
                    descriptor.getJSONObject("fields").put(key, invalidField.toJson())
                }
            }
        } finally {
            fixture.close()
        }
    }

    @Test
    fun readsResultsFromTheSuppliedModelWithoutChangingNotificationState() {
        val fixture = compileFixture()
        try {
            val loader = fixture.loader
            val modernTargets = Modern(loader, modernDescriptor())
            val legacyTargets = Legacy(loader, legacyDescriptor())
            val httpClass = loader.loadClass(NativeOfflineTrialReloadTargets.HTTP_MESSAGE_CLASS)
            val modernConstructor = loader.loadClass("com.baidu.tieba.testfixture.ModernFullModel")
                .getConstructor(httpClass, Int::class.javaPrimitiveType)
            val modern = modernConstructor.newInstance(null, 4)
            val otherModern = modernConstructor.newInstance(null, 4)
            val legacy = loader.loadClass("com.baidu.tieba.testfixture.LegacyFullModel")
                .getConstructor(httpClass, Int::class.javaPrimitiveType).newInstance(null, 4)
            val modernPayload = Any()
            val legacyPayload = Any()
            val baseClass = loader.loadClass(NativeOfflineTrialReloadTargets.BASE_REQUEST_MODEL_CLASS)
            val commonClass = loader.loadClass(NativeOfflineTrialReloadTargets.COMMON_REQUEST_MODEL_CLASS)
            baseClass.getDeclaredField("result").set(modern, modernPayload)
            commonClass.getDeclaredField("result").set(legacy, legacyPayload)

            assertSame(modernPayload, modernTargets.result(modern))
            assertNull(modernTargets.result(otherModern))
            assertSame(legacyPayload, legacyTargets.result(legacy))
            assertNull(modernTargets.result(legacy))
            assertNull(legacyTargets.result(modern))
            assertEquals(-1, baseClass.getDeclaredField("resultCode").getInt(modern))
            assertEquals(-1, commonClass.getDeclaredField("lastCode").getInt(legacy))
            assertEquals(baseClass, modernTargets.completion.declaringClass)
            assertEquals(commonClass, legacyTargets.completion.declaringClass)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun readsModernContinuationActivityWithoutResumingIt() {
        val fixture = compileFixture()
        try {
            val loader = fixture.loader
            val targets = Modern(loader, modernDescriptor())
            val modern = loader.loadClass("com.baidu.tieba.testfixture.ModernFullModel")
                .getConstructor(loader.loadClass(NativeOfflineTrialReloadTargets.HTTP_MESSAGE_CLASS), Int::class.javaPrimitiveType)
                .newInstance(null, 4)
            assertFalse(targets.continuationActive(modern))
            assertFalse(targets.continuationActive(Any()))
            var active = true
            val continuation = Proxy.newProxyInstance(
                loader,
                arrayOf(loader.loadClass(NativeOfflineTrialReloadTargets.CANCELLABLE_CONTINUATION_CLASS)),
            ) { _, method, _ ->
                check(method.name == "isActive")
                active
            }
            loader.loadClass(NativeOfflineTrialReloadTargets.BASE_REQUEST_MODEL_CLASS)
                .getDeclaredField("cont").set(modern, continuation)
            assertTrue(targets.continuationActive(modern))
            active = false
            assertFalse(targets.continuationActive(modern))
        } finally {
            fixture.close()
        }
    }

    @Test
    fun acceptsOnlyUnstartedModelsAndKeepsCompletedLatchesTerminal() {
        val fixture = compileFixture()
        try {
            val loader = fixture.loader
            val modernTargets = Modern(loader, modernDescriptor())
            val legacyTargets = Legacy(loader, legacyDescriptor())
            val httpClass = loader.loadClass(NativeOfflineTrialReloadTargets.HTTP_MESSAGE_CLASS)
            val modern = loader.loadClass("com.baidu.tieba.testfixture.ModernFullModel")
                .getConstructor(httpClass, Int::class.javaPrimitiveType).newInstance(null, 4)
            val legacy = loader.loadClass("com.baidu.tieba.testfixture.LegacyFullModel")
                .getConstructor(httpClass, Int::class.javaPrimitiveType).newInstance(null, 4)
            val baseClass = loader.loadClass(NativeOfflineTrialReloadTargets.BASE_REQUEST_MODEL_CLASS)
            val commonClass = loader.loadClass(NativeOfflineTrialReloadTargets.COMMON_REQUEST_MODEL_CLASS)
            val continuation = Proxy.newProxyInstance(
                loader,
                arrayOf(loader.loadClass(NativeOfflineTrialReloadTargets.CANCELLABLE_CONTINUATION_CLASS)),
            ) { _, method, _ ->
                check(method.name == "isActive")
                true
            }

            assertTrue(modernTargets.canStartCapture(modern))
            assertTrue(legacyTargets.canStartCapture(legacy))
            assertTrue(modernTargets.awaitingResult(modern))
            assertTrue(legacyTargets.awaitingResult(legacy))

            baseClass.getDeclaredField("cont").set(modern, continuation)
            commonClass.getDeclaredField("result").set(legacy, Any())
            assertFalse(modernTargets.canStartCapture(modern))
            assertFalse(legacyTargets.canStartCapture(legacy))
            assertTrue(modernTargets.awaitingResult(modern))
            assertTrue(legacyTargets.awaitingResult(legacy))

            (baseClass.getDeclaredField("resultLatch").get(modern) as CountDownLatch).countDown()
            (commonClass.getDeclaredField("resultLatch").get(legacy) as CountDownLatch).countDown()
            baseClass.getDeclaredField("cont").set(modern, null)
            commonClass.getDeclaredField("result").set(legacy, null)
            assertFalse(modernTargets.canStartCapture(modern))
            assertFalse(legacyTargets.canStartCapture(legacy))
            assertFalse(modernTargets.awaitingResult(modern))
            assertFalse(legacyTargets.awaitingResult(legacy))

            assertFalse(modernTargets.canStartCapture(legacy))
            assertFalse(legacyTargets.canStartCapture(modern))
            assertFalse(modernTargets.awaitingResult(Any()))
            assertFalse(legacyTargets.awaitingResult(Any()))
        } finally {
            fixture.close()
        }
    }

    private fun rejectInvalid(loader: ClassLoader, family: Family, edit: (JSONObject) -> Unit) {
        val descriptor = JSONObject(if (family == Family.MODERN) modernDescriptor() else legacyDescriptor()).also(edit).toString()
        assertThrows(IllegalArgumentException::class.java) {
            when (family) {
                Family.MODERN -> Modern(loader, descriptor)
                Family.LEGACY -> Legacy(loader, descriptor)
            }
        }
    }

    private fun withoutClasses(parent: ClassLoader, vararg unavailable: String): ClassLoader = object : ClassLoader(parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            check(name !in unavailable) { "Unrelated family class requested: $name" }
            return super.loadClass(name, resolve)
        }
    }

    private fun modernDescriptor(): String = NativeOfflineTrialReloadTargets.encodeDescriptor(
        Family.MODERN,
        full = "com.baidu.tieba.testfixture.ModernFullModel",
        adx = "com.baidu.tieba.testfixture.ModernAdxModel",
        methods = mapOf(
            "request" to MethodSpec(MODERN_BASE, "requestData", listOf(NativeOfflineTrialReloadTargets.CONTINUATION_CLASS), "java.lang.Object", false),
            "notify" to MethodSpec(MODERN_BASE, "tryNotify", listOf("int", "java.lang.Throwable"), "void", false),
        ),
        fields = mapOf(
            "message" to FieldSpec(MODERN_BASE, "oldMessage", NativeOfflineTrialReloadTargets.HTTP_MESSAGE_CLASS),
            "requestType" to FieldSpec(MODERN_BASE, "requestType", "int"),
            "result" to FieldSpec(MODERN_BASE, "result", "java.lang.Object"),
            "continuation" to FieldSpec(MODERN_BASE, "cont", NativeOfflineTrialReloadTargets.CANCELLABLE_CONTINUATION_CLASS),
            "latch" to FieldSpec(MODERN_BASE, "resultLatch", "java.util.concurrent.CountDownLatch"),
        ),
    )

    private fun legacyDescriptor(): String = NativeOfflineTrialReloadTargets.encodeDescriptor(
        Family.LEGACY,
        full = "com.baidu.tieba.testfixture.LegacyFullModel",
        adx = "com.baidu.tieba.testfixture.LegacyAdxModel",
        methods = mapOf(
            "request" to MethodSpec(LEGACY_BASE, "requestData", emptyList(), "void", false),
            "requestSuper" to MethodSpec(LEGACY_BASE, "requestDataSuper", emptyList(), "void", false),
            "notify" to MethodSpec(LEGACY_BASE, "tryNotify", listOf("int"), "void", false),
        ),
        fields = mapOf(
            "result" to FieldSpec(LEGACY_BASE, "result", "java.lang.Object"),
            "latch" to FieldSpec(LEGACY_BASE, "resultLatch", "java.util.concurrent.CountDownLatch"),
            "fullMessage" to FieldSpec("com.baidu.tieba.testfixture.LegacyBaseModel", "oldMessage", NativeOfflineTrialReloadTargets.HTTP_MESSAGE_CLASS),
            "requestType" to FieldSpec("com.baidu.tieba.testfixture.LegacyBaseModel", "updateType", "int"),
            "adxMessage" to FieldSpec("com.baidu.tieba.testfixture.LegacyAdxModel", "oldMessage", NativeOfflineTrialReloadTargets.HTTP_MESSAGE_CLASS),
        ),
    )

    private companion object {
        const val MODERN_BASE = NativeOfflineTrialReloadTargets.BASE_REQUEST_MODEL_CLASS
        const val LEGACY_BASE = NativeOfflineTrialReloadTargets.COMMON_REQUEST_MODEL_CLASS
    }

    private fun compileFixture(): CompiledHostFixture {
        val sources = mapOf(
            "com/baidu/adp/framework/message/HttpMessage.java" to """
                package com.baidu.adp.framework.message;
                import java.util.Map;
                public class HttpMessage {
                    private final Object extra;
                    private final Map<String, String> headers;
                    private final Map<String, Object> params;
                    public HttpMessage(Object extra, Map<String, String> headers, Map<String, Object> params) {
                        this.extra = extra;
                        this.headers = headers;
                        this.params = params;
                    }
                    public Object getExtra() { return extra; }
                    public Object getTag() { return extra; }
                    public Map<String, String> getHeaders() { return headers; }
                    public Map<String, Object> getParams() { return params; }
                }
            """,
            "com/baidu/tieba/pb/pagebrowser/net/PageBrowserRequestMessage.java" to """
                package com.baidu.tieba.pb.pagebrowser.net;
                public class PageBrowserRequestMessage {
                    private final int sortType;
                    private final boolean host;
                    private final int requestType;
                    private final int pn;
                    public PageBrowserRequestMessage(int sortType, boolean host, int requestType, int pn) {
                        this.sortType = sortType;
                        this.host = host;
                        this.requestType = requestType;
                        this.pn = pn;
                    }
                    public int getSortType() { return sortType; }
                    public boolean isHost() { return host; }
                    public int getRequestType() { return requestType; }
                    public int getPn() { return pn; }
                }
            """,
            "com/baidu/tieba/pb/PbPageRequestMessage.java" to """
                package com.baidu.tieba.pb;
                public class PbPageRequestMessage {
                    private final long kz;
                    private final Integer r;
                    public Integer lz;
                    private final Integer pn;
                    private final int updateType;
                    public PbPageRequestMessage(long kz, Integer r, Integer lz, Integer pn, int updateType) {
                        this.kz = kz;
                        this.r = r;
                        this.lz = lz;
                        this.pn = pn;
                        this.updateType = updateType;
                    }
                    public long get_kz() { return kz; }
                    public Integer getR() { return r; }
                    public Integer getPn() { return pn; }
                    public int getUpdateType() { return updateType; }
                }
            """,
            "tbclient/PbList/DataReq.java" to """
                package tbclient.PbList;
                public class DataReq {
                    public Long kz;
                    public Integer r;
                    public Integer lz;
                    public Integer pn;
                    public DataReq(Long kz, Integer r, Integer lz, Integer pn) {
                        this.kz = kz;
                        this.r = r;
                        this.lz = lz;
                        this.pn = pn;
                    }
                }
            """,
            "tbclient/PbList/PbListReqIdl.java" to """
                package tbclient.PbList;
                public class PbListReqIdl {
                    public DataReq data;
                    public PbListReqIdl(DataReq data) { this.data = data; }
                }
            """,
            "tbclient/PbPage/DataReq.java" to """
                package tbclient.PbPage;
                public class DataReq {
                    public Long kz;
                    public Integer r;
                    public Integer lz;
                    public Integer pn;
                    public DataReq(Long kz, Integer r, Integer lz, Integer pn) {
                        this.kz = kz;
                        this.r = r;
                        this.lz = lz;
                        this.pn = pn;
                    }
                }
            """,
            "tbclient/PbPage/PbPageReqIdl.java" to """
                package tbclient.PbPage;
                public class PbPageReqIdl {
                    public DataReq data;
                    public PbPageReqIdl(DataReq data) { this.data = data; }
                }
            """,
            "com/baidu/tieba/pb/pagebrowser/model/BaseRequestModel.java" to """
                package com.baidu.tieba.pb.pagebrowser.model;
                import com.baidu.adp.framework.message.HttpMessage;
                import java.util.concurrent.CountDownLatch;
                import kotlin.coroutines.Continuation;
                import kotlinx.coroutines.CancellableContinuation;
                public abstract class BaseRequestModel<T> {
                    public HttpMessage oldMessage;
                    public int requestType;
                    public volatile int resultCode = -1;
                    public volatile Object result;
                    public Object ordinaryResult;
                    public final Object finalObject = new Object();
                    public final CountDownLatch resultLatch = new CountDownLatch(1);
                    public CancellableContinuation<? super T> cont;
                    public final Object requestData(Continuation<? super T> cont) { return null; }
                    public final void tryNotify(int code, Throwable error) { this.resultCode = code; }
                }
            """,
            "kotlinx/coroutines/CancellableContinuation.java" to """
                package kotlinx.coroutines;
                import kotlin.coroutines.Continuation;
                public interface CancellableContinuation<T> extends Continuation<T> {
                    boolean isActive();
                }
            """,
            "com/baidu/tieba/pb/pb/main/newmodel/CommonRequestModel.java" to """
                package com.baidu.tieba.pb.pb.main.newmodel;
                import java.util.concurrent.CountDownLatch;
                public abstract class CommonRequestModel<T> {
                    public volatile Object result;
                    public Object ordinaryResult;
                    public final CountDownLatch resultLatch = new CountDownLatch(1);
                    public CountDownLatch mutableLatch = new CountDownLatch(1);
                    public int lastCode = -1;
                    public final void requestData() {}
                    public final void requestDataSuper() {}
                    public final void tryNotify(int code) { this.lastCode = code; }
                }
            """,
            "com/baidu/tieba/testfixture/ModernFullModel.java" to """
                package com.baidu.tieba.testfixture;
                import com.baidu.adp.framework.message.HttpMessage;
                import com.baidu.tieba.pb.pagebrowser.model.BaseRequestModel;
                public final class ModernFullModel extends BaseRequestModel<Object> {
                    public ModernFullModel(HttpMessage msg, int reqType) {
                        this.oldMessage = msg;
                        this.requestType = reqType;
                    }
                }
            """,
            "com/baidu/tieba/testfixture/ModernAdxModel.java" to """
                package com.baidu.tieba.testfixture;
                import com.baidu.adp.framework.message.HttpMessage;
                import com.baidu.tieba.pb.pagebrowser.model.BaseRequestModel;
                public final class ModernAdxModel extends BaseRequestModel<Object> {
                    public ModernAdxModel(HttpMessage msg, int reqType) {
                        this.oldMessage = msg;
                        this.requestType = reqType;
                    }
                }
            """,
            "com/baidu/tieba/testfixture/LegacyBaseModel.java" to """
                package com.baidu.tieba.testfixture;
                import com.baidu.adp.framework.message.HttpMessage;
                import com.baidu.tieba.pb.pb.main.newmodel.CommonRequestModel;
                public abstract class LegacyBaseModel<T> extends CommonRequestModel<T> {
                    public HttpMessage oldMessage;
                    public int updateType;
                }
            """,
            "com/baidu/tieba/testfixture/LegacyFullModel.java" to """
                package com.baidu.tieba.testfixture;
                import com.baidu.adp.framework.message.HttpMessage;
                public final class LegacyFullModel extends LegacyBaseModel<Object> {
                    public LegacyFullModel(HttpMessage msg, int updateType) {
                        this.oldMessage = msg;
                        this.updateType = updateType;
                    }
                }
            """,
            "com/baidu/tieba/testfixture/LegacyAdxModel.java" to """
                package com.baidu.tieba.testfixture;
                import com.baidu.adp.framework.message.HttpMessage;
                import com.baidu.tieba.pb.pb.main.newmodel.CommonRequestModel;
                public final class LegacyAdxModel extends CommonRequestModel<Object> {
                    public HttpMessage oldMessage;
                    public LegacyAdxModel(HttpMessage msg) { this.oldMessage = msg; }
                }
            """,
        )
        return CompiledHostFixture.compile(sources, javaClass.classLoader)
    }
}
