package com.forbidad4tieba.hook.symbol.model

import com.forbidad4tieba.hook.symbol.contract.CacheTargetValidation
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.CountDownLatch
import org.json.JSONArray
import org.json.JSONObject

object NativeOfflineTrialReloadTargets {
    enum class Family { MODERN, LEGACY }

    enum class Kind {
        FULL,
        ADX,
    }

    data class ReloadRequest(
        val kind: Kind,
        val threadId: String,
        val pageTag: Any?,
        val sortMode: NativeOfflineTrialTargets.SortMode,
        val onlyAuthor: Boolean,
        val isExplicitPagination: Boolean,
        val pageNumber: Int = 1,
    ) {
        val replayPageNumber: Int get() = if (isExplicitPagination || pageNumber > 1) pageNumber else 1
    }

    internal data class MethodSpec(
        val owner: String,
        val name: String,
        val params: List<String>,
        val returnType: String,
        val isStatic: Boolean,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("owner", owner)
            .put("name", name)
            .put("params", JSONArray(params))
            .put("return", returnType)
            .put("static", isStatic)
    }

    internal data class FieldSpec(
        val owner: String,
        val name: String,
        val type: String,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("owner", owner)
            .put("name", name)
            .put("type", type)
    }

    private class Descriptor(
        private val cl: ClassLoader,
        value: String,
        family: Family,
        methodKeys: Set<String>,
        fieldKeys: Set<String>,
    ) {
        private val root = JSONObject(value)
        private val classes = root.getJSONObject("classes")
        private val methods = root.getJSONObject("methods")
        private val fields = root.getJSONObject("fields")

        init {
            require(root.getInt("v") == 3 && root.getString("family") == family.name &&
                keys(root) == setOf("v", "family", "classes", "methods", "fields"))
            require(keys(classes) == setOf("full", "adx") && keys(methods) == methodKeys && keys(fields) == fieldKeys)
        }

        private fun resolveType(name: String): Class<*> = if (name == "void") {
            Void.TYPE
        } else {
            requireNotNull(CacheTargetValidation.resolveCachedParameterClass(name, cl)) {
                "Missing native offline reload type: $name"
            }
        }

        fun models(base: Class<*>): ModelPair = ModelPair(
            resolveType(classes.getString("full")), resolveType(classes.getString("adx")),
        ).also { pair ->
            require(pair.full != pair.adx && listOf(pair.full, pair.adx).all { model ->
                model != base && base.isAssignableFrom(model) && !Modifier.isAbstract(model.modifiers)
            })
        }

        fun method(key: String): Method {
            val spec = methods.getJSONObject(key)
            require(keys(spec) == setOf("owner", "name", "params", "return", "static"))
            val params = spec.getJSONArray("params")
            return resolveType(spec.getString("owner")).getDeclaredMethod(
                spec.getString("name"),
                *Array(params.length()) { resolveType(params.getString(it)) },
            ).apply {
                require(
                    returnType == resolveType(spec.getString("return")) &&
                        Modifier.isStatic(modifiers) == spec.getBoolean("static") &&
                        !isBridge &&
                        !Modifier.isAbstract(modifiers),
                )
                isAccessible = true
            }
        }

        fun field(key: String, expectedFinal: Boolean = false): Field {
            val spec = fields.getJSONObject(key)
            require(keys(spec) == setOf("owner", "name", "type"))
            return resolveType(spec.getString("owner")).getDeclaredField(spec.getString("name")).apply {
                require(
                    this.type == resolveType(spec.getString("type")) &&
                        !Modifier.isStatic(modifiers) &&
                        Modifier.isFinal(modifiers) == expectedFinal,
                )
                isAccessible = true
            }
        }

    }

    private data class ModelPair(val full: Class<*>, val adx: Class<*>) {
        fun kind(model: Any?): Kind? = when {
            full.isInstance(model) -> Kind.FULL
            adx.isInstance(model) -> Kind.ADX
            else -> null
        }
    }

    class Modern internal constructor(cl: ClassLoader, descriptor: String) {
        private val parser = RequestParser(cl, Family.MODERN)
        private val base = cl.loadClass(BASE_REQUEST_MODEL_CLASS)
        private val spec = Descriptor(
            cl, descriptor, Family.MODERN, setOf("request", "notify"),
            setOf("message", "requestType", "result", "continuation", "latch"),
        )
        private val models = spec.models(base)
        val request = spec.method("request")
        val completion = spec.method("notify")
        private val message = spec.field("message")
        private val requestType = spec.field("requestType")
        private val result = spec.field("result")
        private val continuation = spec.field("continuation")
        private val latch = spec.field("latch", expectedFinal = true)
        private val cancellableContinuation = cl.loadClass(CANCELLABLE_CONTINUATION_CLASS)
        private val continuationActive = requiredMethod(cancellableContinuation, "isActive", Boolean::class.javaPrimitiveType)

        init {
            require(request.declaringClass == base && !Modifier.isStatic(request.modifiers) &&
                request.parameterTypes.contentEquals(arrayOf(cl.loadClass(CONTINUATION_CLASS))) && request.returnType == Any::class.java)
            require(finalVoid(completion, base, Int::class.javaPrimitiveType!!, Throwable::class.java))
            require(message.declaringClass == base && message.type == parser.httpMessageClass)
            require(requestType.declaringClass == base && requestType.type == Int::class.javaPrimitiveType && !Modifier.isVolatile(requestType.modifiers))
            require(result.declaringClass == base && result.type == Any::class.java && Modifier.isVolatile(result.modifiers))
            require(continuation.declaringClass == base && continuation.type == cancellableContinuation)
            require(latch.declaringClass == base && latch.type == CountDownLatch::class.java)
        }

        fun classify(model: Any?): ReloadRequest? {
            val kind = models.kind(model) ?: return null
            val httpMessage = runCatching { message.get(model) }.getOrNull() ?: return null
            val fallbackType = runCatching { requestType.getInt(model) }.getOrDefault(0)
            return parser.extractRequest(kind, httpMessage, fallbackType)
        }

        fun carrier(model: Any?): Any? {
            if (models.kind(model) == null) return null
            val httpMessage = runCatching { message.get(model) }.getOrNull() ?: return null
            return parser.modernCarrier(httpMessage)
        }

        fun result(model: Any): Any? = readResult(base, result, model)

        fun awaitingResult(model: Any): Boolean = isAwaiting(base, latch, model)

        fun canStartCapture(model: Any): Boolean = awaitingResult(model) &&
            runCatching { continuation.get(model) == null }.getOrDefault(false)

        fun continuationActive(model: Any): Boolean {
            if (!base.isInstance(model)) return false
            val active = runCatching { continuation.get(model) }.getOrNull() ?: return false
            return runCatching { continuationActive.invoke(active) as? Boolean }.getOrNull() == true
        }
    }

    class Legacy internal constructor(cl: ClassLoader, descriptor: String) {
        private val parser = RequestParser(cl, Family.LEGACY)
        private val base = cl.loadClass(COMMON_REQUEST_MODEL_CLASS)
        private val spec = Descriptor(
            cl, descriptor, Family.LEGACY, setOf("request", "requestSuper", "notify"),
            setOf("fullMessage", "adxMessage", "requestType", "result", "latch"),
        )
        private val models = spec.models(base)
        val requests = listOf(spec.method("request"), spec.method("requestSuper"))
        val completion = spec.method("notify")
        private val fullMessage = spec.field("fullMessage")
        private val adxMessage = spec.field("adxMessage")
        private val requestType = spec.field("requestType")
        private val result = spec.field("result")
        private val latch = spec.field("latch", expectedFinal = true)

        init {
            require(requests.distinct().size == requests.size && requests.all { finalVoid(it, base) })
            require(finalVoid(completion, base, Int::class.javaPrimitiveType!!))
            require(result.declaringClass == base && result.type == Any::class.java && Modifier.isVolatile(result.modifiers))
            require(latch.declaringClass == base && latch.type == CountDownLatch::class.java)
            require(messageField(fullMessage, models.full, parser.httpMessageClass))
            require(messageField(adxMessage, models.adx, parser.httpMessageClass))
            require(messageField(requestType, models.full, Int::class.javaPrimitiveType!!))
        }

        private fun messageField(field: Field, model: Class<*>, type: Class<*>): Boolean = field.type == type &&
            field.declaringClass != base && base.isAssignableFrom(field.declaringClass) && field.declaringClass.isAssignableFrom(model)

        fun classify(model: Any?): ReloadRequest? {
            val kind = models.kind(model) ?: return null
            val httpMessage = runCatching { (if (kind == Kind.FULL) fullMessage else adxMessage).get(model) }.getOrNull()
                ?: return null
            val fallbackType = if (kind == Kind.FULL) runCatching { requestType.getInt(model) }.getOrDefault(0) else 0
            return parser.extractRequest(kind, httpMessage, fallbackType)
        }

        fun supplyResult(model: Any, response: Any?) {
            require(base.isInstance(model))
            result.set(model, response)
            completion.invoke(model, if (response != null) 0 else -2)
        }

        fun result(model: Any): Any? = readResult(base, result, model)

        fun awaitingResult(model: Any): Boolean = isAwaiting(base, latch, model)

        fun canStartCapture(model: Any): Boolean = awaitingResult(model) &&
            runCatching { result.get(model) == null }.getOrDefault(false)
    }

    private fun finalVoid(method: Method, owner: Class<*>, vararg params: Class<*>): Boolean =
        method.declaringClass == owner && !Modifier.isStatic(method.modifiers) && Modifier.isPublic(method.modifiers) &&
            Modifier.isFinal(method.modifiers) && method.returnType == Void.TYPE && method.parameterTypes.contentEquals(params)

    private fun readResult(base: Class<*>, field: Field, model: Any): Any? = if (base.isInstance(model)) {
        runCatching { field.get(model) }.getOrNull()
    } else null

    private fun isAwaiting(base: Class<*>, latch: Field, model: Any): Boolean = base.isInstance(model) &&
        runCatching { (latch.get(model) as CountDownLatch).count > 0L }.getOrDefault(false)

    private class RequestParser(cl: ClassLoader, family: Family) {
        val httpMessageClass = cl.loadClass(HTTP_MESSAGE_CLASS)
        private val httpExtraMethod = requiredMethod(httpMessageClass, "getExtra")
        private val httpTagMethod = requiredMethod(httpMessageClass, "getTag")
        private val httpHeadersMethod = requiredMethod(httpMessageClass, "getHeaders")
        private val httpParamsMethod = requiredMethod(httpMessageClass, "getParams")
        private val pageBrowserMessageClass = if (family == Family.MODERN) optionalClass(cl, PAGE_BROWSER_REQUEST_MESSAGE_CLASS) else null
        private val pageBrowserSortTypeMethod = pageBrowserMessageClass?.let { requiredMethod(it, "getSortType") }
        private val pageBrowserIsHostMethod = pageBrowserMessageClass?.let { requiredMethod(it, "isHost", Boolean::class.javaPrimitiveType) }
        private val pageBrowserRequestTypeMethod = pageBrowserMessageClass?.let { requiredMethod(it, "getRequestType") }
        private val pageBrowserPnMethod = pageBrowserMessageClass?.let { requiredMethod(it, "getPn") }
        private val pbPageMessageClass = if (family == Family.LEGACY) optionalClass(cl, PB_PAGE_REQUEST_MESSAGE_CLASS) else null
        private val pbPageKzMethod = pbPageMessageClass?.let { requiredMethod(it, "get_kz") }
        private val pbPageRMethod = pbPageMessageClass?.let { requiredMethod(it, "getR") }
        private val pbPagePnMethod = pbPageMessageClass?.let { requiredMethod(it, "getPn") }
        private val pbPageUpdateTypeMethod = pbPageMessageClass?.let { requiredMethod(it, "getUpdateType") }
        private val pbListReqSchema = runCatching { ProtoDataReqSchema(cl, PB_LIST_REQ_IDL_CLASS) }.getOrNull()
        private val pbPageReqSchema = runCatching { ProtoDataReqSchema(cl, PB_PAGE_REQ_IDL_CLASS) }.getOrNull()

        fun modernCarrier(httpMessage: Any): Any? = if (httpMessageClass.isInstance(httpMessage)) {
            runCatching { httpExtraMethod.invoke(httpMessage)?.takeIf { pageBrowserMessageClass?.isInstance(it) == true } }.getOrNull()
        } else null

        fun extractRequest(kind: Kind, httpMessage: Any, fallbackRequestType: Int): ReloadRequest? {
            if (!httpMessageClass.isInstance(httpMessage)) return null
            val extra = runCatching { httpExtraMethod.invoke(httpMessage) }.getOrNull()
            val headers = runCatching { httpHeadersMethod.invoke(httpMessage) as? Map<*, *> }.getOrNull()
            val params = runCatching { httpParamsMethod.invoke(httpMessage) as? Map<*, *> }.getOrNull()
            val rawData = params?.get("data")
            val protoData = pbListReqSchema?.read(rawData) ?: pbPageReqSchema?.read(rawData)

            var threadId: String? = null
            var rawSortType: Int? = null
            var onlyAuthor: Boolean? = null
            var requestType: Int? = null
            var pn: Int? = null

            if (extra != null && pageBrowserMessageClass?.isInstance(extra) == true) {
                rawSortType = runCatching { (pageBrowserSortTypeMethod?.invoke(extra) as? Number)?.toInt() }.getOrNull()
                onlyAuthor = runCatching { pageBrowserIsHostMethod?.invoke(extra) as? Boolean }.getOrNull()
                requestType = runCatching { (pageBrowserRequestTypeMethod?.invoke(extra) as? Number)?.toInt() }.getOrNull()
                pn = runCatching { (pageBrowserPnMethod?.invoke(extra) as? Number)?.toInt() }.getOrNull()
            } else if (extra != null && pbPageMessageClass?.isInstance(extra) == true) {
                threadId = runCatching { (pbPageKzMethod?.invoke(extra) as? Number)?.toLong() }
                    .getOrNull()?.takeIf { it > 0L }?.toString()
                rawSortType = runCatching { (pbPageRMethod?.invoke(extra) as? Number)?.toInt() }.getOrNull()
                pn = runCatching { (pbPagePnMethod?.invoke(extra) as? Number)?.toInt() }.getOrNull()
                requestType = runCatching { (pbPageUpdateTypeMethod?.invoke(extra) as? Number)?.toInt() }.getOrNull()
            }

            if (threadId == null) {
                threadId = protoData?.kz?.takeIf { it > 0L }?.toString()
                    ?: (headers?.get("thread_id") as? String)?.trim()?.takeIf { it.toLongOrNull()?.let { id -> id > 0L } == true }
            }
            val resolvedThreadId = threadId ?: return null
            if (rawSortType == null && protoData?.r == null) return null
            if (onlyAuthor == null && protoData?.lz == null) return null
            if (requestType == null && protoData == null) return null
            if (pn == null && protoData?.pn == null) return null
            val resolvedSort = rawSortType ?: protoData?.r
            val resolvedOnlyAuthor = onlyAuthor ?: (protoData?.lz == 1)
            val resolvedRequestType = requestType ?: fallbackRequestType
            val resolvedPn = pn ?: protoData?.pn ?: 1

            val sortMode = nativeOfflineTrialSortMode(resolvedSort) ?: return null
            val isExplicitPagination = resolvedRequestType == REQUEST_TYPE_LOAD_MORE ||
                resolvedRequestType == REQUEST_TYPE_LOAD_PREV

            return ReloadRequest(
                kind = kind,
                threadId = resolvedThreadId,
                pageTag = runCatching { httpTagMethod.invoke(httpMessage) }.getOrNull(),
                sortMode = sortMode,
                onlyAuthor = resolvedOnlyAuthor,
                isExplicitPagination = isExplicitPagination,
                pageNumber = resolvedPn,
            )
        }
    }

    private data class ProtoReqValues(
        val kz: Long?,
        val r: Int?,
        val lz: Int?,
        val pn: Int?,
    )

    private class ProtoDataReqSchema(cl: ClassLoader, idlClassName: String) {
        private val idlClass = cl.loadClass(idlClassName)
        private val dataField = idlClass.getDeclaredField("data").apply {
            require(!Modifier.isStatic(modifiers))
            isAccessible = true
        }
        private val dataClass = dataField.type
        private val kzField = protocolField(dataClass, "kz", java.lang.Long::class.java)
        private val rField = protocolField(dataClass, "r", Integer::class.java)
        private val lzField = protocolField(dataClass, "lz", Integer::class.java)
        private val pnField = protocolField(dataClass, "pn", Integer::class.java)

        fun read(envelope: Any?): ProtoReqValues? {
            if (envelope == null || !idlClass.isInstance(envelope)) return null
            val data = dataField.get(envelope) ?: return null
            return ProtoReqValues(
                kz = (kzField?.get(data) as? Number)?.toLong(),
                r = (rField?.get(data) as? Number)?.toInt(),
                lz = (lzField?.get(data) as? Number)?.toInt(),
                pn = (pnField?.get(data) as? Number)?.toInt(),
            )
        }

        private fun protocolField(owner: Class<*>, schemaMember: String, boxedType: Class<*>): Field {
            require(owner.name.startsWith("tbclient."))
            return owner.getDeclaredField(schemaMember).apply {
                require(!Modifier.isStatic(modifiers) && type == boxedType)
                isAccessible = true
            }
        }
    }

    private fun requiredMethod(owner: Class<*>, name: String, expectedReturnType: Class<*>? = null): Method =
        owner.getMethod(name).apply {
            require(!Modifier.isStatic(modifiers) && parameterCount == 0 &&
                (expectedReturnType == null || returnType == expectedReturnType)) {
                "Invalid native offline reload accessor: ${owner.name}.$name"
            }
        }

    private fun keys(value: JSONObject): Set<String> = value.keys().asSequence().toSet()

    private fun optionalClass(cl: ClassLoader, name: String): Class<*>? = try {
        cl.loadClass(name)
    } catch (_: ClassNotFoundException) {
        null
    }

    internal const val HTTP_MESSAGE_CLASS = "com.baidu.adp.framework.message.HttpMessage"
    internal const val BASE_REQUEST_MODEL_CLASS = "com.baidu.tieba.pb.pagebrowser.model.BaseRequestModel"
    internal const val COMMON_REQUEST_MODEL_CLASS = "com.baidu.tieba.pb.pb.main.newmodel.CommonRequestModel"
    internal const val CONTINUATION_CLASS = "kotlin.coroutines.Continuation"
    internal const val CANCELLABLE_CONTINUATION_CLASS = "kotlinx.coroutines.CancellableContinuation"
    internal const val PAGE_BROWSER_REQUEST_MESSAGE_CLASS = "com.baidu.tieba.pb.pagebrowser.net.PageBrowserRequestMessage"
    private const val PB_PAGE_REQUEST_MESSAGE_CLASS = "com.baidu.tieba.pb.PbPageRequestMessage"
    private const val PB_LIST_REQ_IDL_CLASS = "tbclient.PbList.PbListReqIdl"
    private const val PB_PAGE_REQ_IDL_CLASS = "tbclient.PbPage.PbPageReqIdl"
    private const val REQUEST_TYPE_LOAD_MORE = 1
    private const val REQUEST_TYPE_LOAD_PREV = 2

    internal fun encodeDescriptor(
        family: Family,
        full: String,
        adx: String,
        methods: Map<String, MethodSpec>,
        fields: Map<String, FieldSpec>,
    ): String = JSONObject()
        .put("v", 3)
        .put("family", family.name)
        .put("classes", JSONObject().put("full", full).put("adx", adx))
        .put("methods", JSONObject(methods.mapValues { it.value.toJson() }))
        .put("fields", JSONObject(fields.mapValues { it.value.toJson() }))
        .toString()
}
