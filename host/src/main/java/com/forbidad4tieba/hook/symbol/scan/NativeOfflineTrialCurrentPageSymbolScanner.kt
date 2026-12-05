package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialCurrentPageTargets
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Modifier
import org.json.JSONObject
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.result.FieldData

internal object NativeOfflineTrialCurrentPageSymbolScanner {
    private const val TAG = "NativeOfflineFavoriteArchive.CurrentPage"

    fun scan(cl: ClassLoader, logger: ScanLogger?): String? = ScanDexQueries.query(TAG, logger) { bridge ->
        val types = NativeOfflineTrialCurrentPageTargets
        fun field(owner: String, type: String, final: Boolean): String {
            val candidates = cl.loadClass(owner).declaredFields.filter {
                it.type.name == type && !Modifier.isStatic(it.modifiers) && Modifier.isFinal(it.modifiers) == final
            }
            return requireNotNull(uniqueSemanticCandidate("$TAG.$owner.$type", candidates, logger)) {
                "Current page field missing or ambiguous: $owner / $type"
            }.name
        }
        fun <T> one(label: String, values: List<T>): T = requireNotNull(
            uniqueSemanticCandidate("$TAG.$label", values.distinct(), logger),
        ) { "Current page $label missing or ambiguous" }
        fun instance(method: MethodData, result: String) = !Modifier.isStatic(method.modifiers) &&
            !Modifier.isAbstract(method.modifiers) && !method.isConstructor && method.returnTypeName == result
        fun reads(method: MethodData, owner: String, type: String): List<FieldData> = method.usingFields
            .filter { it.usingType.isRead() }.map { it.field }.filter {
                it.declaredClassName == owner && it.typeName == type && !Modifier.isStatic(it.modifiers)
            }.distinctBy { it.descriptor }
        val ownerClick = one("ownerClick", requireNotNull(bridge.getClassData(
            "com.baidu.tieba.pb.pagebrowser.ui.inner.PbInnerViewHolder",
        )).methods.filter { "pb_onlyowner_click" in it.usingStrings && it.paramTypeNames == listOf("boolean") })
        val comments = one("comments", ownerClick.invokes.filter {
            it.declaredClassName == types.VIEW_MODEL && instance(it, types.COMMENTS) && it.paramTypeNames.isEmpty()
        })
        val sessionLookup = one("existingCommentSession", comments.invokes.filter {
            it.paramTypeNames == listOf("com.baidu.tieba.pb.pagebrowser.comment.tab.PbTabSessionId") &&
                instance(it, "java.lang.Object") && "sessionId" in it.usingStrings &&
                it.calls("java.util.LinkedHashMap", "get") && !it.calls("java.util.LinkedHashMap", "put")
        })
        require(!sessionLookup.calls("androidx.lifecycle.ViewModelProvider", "get"))
        val commentMethods = requireNotNull(bridge.getClassData(types.COMMENTS)).methods
        val authorChange = one("authorChange", commentMethods.filter { method ->
            method.usingStrings.any { it.startsWith("切换只看楼主：") }
        })
        val sortChange = one("sortChange", commentMethods.filter { "key_pb_current_sort_type" in it.usingStrings })
        val stateOwner = one("viewStateOwner", authorChange.usingFields.filter { it.usingType.isRead() }.map { it.field }.filter {
            it.declaredClassName == types.COMMENTS && !Modifier.isStatic(it.modifiers) &&
                sortChange.usingFields.any { other -> other.usingType.isRead() && other.field.descriptor == it.descriptor }
        }.distinctBy { it.descriptor })
        val state = one("viewState", authorChange.invokes.filter {
            it.declaredClassName == stateOwner.typeName && it.paramTypeNames.isEmpty() && !Modifier.isStatic(it.modifiers)
        }.distinctBy { it.descriptor })
        val onlyAuthor = one("onlyAuthor", sortChange.invokes.filter {
            it.declaredClassName == state.returnTypeName && instance(it, "boolean") && it.paramTypeNames.isEmpty()
        }.distinctBy { it.descriptor })
        val sort = one("sort", authorChange.invokes.filter {
            it.declaredClassName == state.returnTypeName && instance(it, "int") && it.paramTypeNames.isEmpty()
        }.distinctBy { it.descriptor })
        val commit = one("canonicalCommit", commentMethods.filter { method ->
            method.usingStrings.any { it.startsWith("discard canonical list: tab=") } &&
                method.calls("java.util.HashSet", "contains") && method.calls(types.POST_DATA, "getId")
        })
        val list = one("canonicalList", commit.invokes.filter {
            it.declaredClassName == types.COMMENTS && instance(it, "java.util.List") && it.paramTypeNames.isEmpty()
        }.distinctBy { it.descriptor })
        val listOwner = one("listOwner", reads(list, types.COMMENTS, "kotlin.Lazy"))
        val post = one("rowPost", commit.invokes.filter {
            instance(it, types.POST_DATA) && it.paramTypeNames.isEmpty()
        }.distinctBy { it.descriptor })
        val row = one("rowData", commit.invokes.filter {
            instance(it, post.declaredClassName) && it.paramTypeNames.isEmpty()
        }.distinctBy { it.descriptor })
        val postMethods = requireNotNull(bridge.getClassData(types.POST_DATA)).methods
        val rich = one("richContent", postMethods.filter {
            instance(it, "void") && it.paramTypeNames == listOf(types.THREAD_DATA, "java.util.List") &&
                it.invokes.any { call -> call.declaredClassName == "com.baidu.tbadk.widget.richText.TbRichTextView" &&
                    call.paramTypeNames == listOf("java.util.List", "java.lang.String", "boolean", types.POST_DATA, types.THREAD_DATA, "int") }
        })
        val floor = one("floor", rich.invokes.filter {
            it.declaredClassName == types.POST_DATA && instance(it, "int") && it.paramTypeNames.isEmpty()
        }.distinctBy { it.descriptor })
        val tid = one("postThread", reads(rich, types.POST_DATA, "long"))
        val content = one("postContent", rich.callers.filter { caller ->
            caller.declaredClassName != types.POST_DATA && caller.paramTypeNames == listOf(types.POST_DATA, types.THREAD_DATA)
        }.flatMap { caller -> caller.usingFields.filter { it.usingType.isWrite() }.map { it.field }.filter {
            it.declaredClassName == types.POST_DATA && it.typeName == "java.util.List" && !Modifier.isStatic(it.modifiers)
        } }.distinctBy { it.descriptor })
        val time = one("postTime", bridge.findMethod(FindMethod.create().searchPackages("com.baidu")
            .matcher(MethodMatcher.create().addInvoke(MethodMatcher.create()
                .declaredClass("com.baidu.tbadk.core.util.StringHelper").name("getFormatTime"))))
            .flatMap { method -> method.invokes.filter {
                it.declaredClassName == types.POST_DATA && instance(it, "long") && it.paramTypeNames.isEmpty()
            } }.distinctBy { it.descriptor })
        val parser = one("postParser", postMethods.filter {
            instance(it, "void") && it.paramTypeNames == listOf("tbclient.Post", types.THREAD_DATA) &&
                it.calls(types.THREAD_DATA, "getTid")
        })
        val subposts = one("inlineSubposts", reads(parser, types.POST_DATA, "java.util.ArrayList").filter {
            (it.getFieldInstance(cl).genericType as? java.lang.reflect.ParameterizedType)
                ?.actualTypeArguments?.singleOrNull() == cl.loadClass(types.POST_DATA)
        })
        val agree = one("postAgree", reads(parser, types.POST_DATA, "com.baidu.tieba.tbadkcore.data.AgreeData"))
        val footer = one("subpostFooter", requireNotNull(bridge.getClassData(
            "com.baidu.tieba.pb.pagebrowser.comment.floor.sub.subfloor.CommentFloorSubFloorMoreView",
        )).methods.filter { method ->
            method.usingStrings.any { "sub_pb_load_all_more" in it } && method.calls("java.lang.String", "format")
        })
        val subpostCount = one("subpostCount", footer.invokes.filter {
            it.declaredClassName == types.POST_DATA && instance(it, "int") && it.paramTypeNames.isEmpty()
        }.distinctBy { it.descriptor })
        val parsed = one("parsedPage", requireNotNull(bridge.getClassData(types.REPOSITORY)).fields.filter { candidate ->
            !Modifier.isStatic(candidate.modifiers) &&
                bridge.getClassData(candidate.typeName)?.methods.orEmpty().any { m ->
                    m.paramTypeNames == listOf("tbclient.PbPage.DataRes") && m.returnTypeName == "void" &&
                        m.usingFields.any { it.field.declaredClassName == "tbclient.PbPage.DataRes" && it.field.fieldName == "first_floor_post" }
                }
        })
        val headerParser = one("headerParser", requireNotNull(bridge.getClassData(parsed.typeName)).methods.filter { m ->
            m.paramTypeNames == listOf("tbclient.PbPage.DataRes") && m.returnTypeName == "void" &&
                m.usingFields.any { it.field.declaredClassName == "tbclient.PbPage.DataRes" && it.field.fieldName == "first_floor_post" }
        })
        val openers = headerParser.usingFields.map { it.field }.filter {
            it.declaredClassName == parsed.typeName && it.typeName == types.POST_DATA && !Modifier.isStatic(it.modifiers)
        }.distinctBy { it.descriptor }
        require(openers.isNotEmpty())
        fun method(value: MethodData) = JSONObject().put("owner", value.declaredClassName)
            .put("name", value.methodName).put("return", value.returnTypeName)
        JSONObject().put("v", 3)
            .put("viewStateOwner", stateOwner.fieldName)
            .put("viewState", method(state)).put("onlyAuthor", method(onlyAuthor)).put("sort", method(sort))
            .put("load", field(types.VIEW_MODEL, types.USE_CASE, true))
            .put("repository", field(types.USE_CASE, types.REPOSITORY, true))
            .put("response", field(types.REPOSITORY, types.RESPONSE, false))
            .put("thread", field(types.VIEW_MODEL, types.THREAD_DATA, false))
            .put("comments", method(comments)).put("list", listOwner.fieldName)
            .put("row", method(row)).put("post", method(post)).put("floor", method(floor))
            .put("content", content.fieldName).put("time", method(time))
            .put("postThread", tid.fieldName).put("subposts", subposts.fieldName).put("agree", agree.fieldName)
            .put("subpostCount", method(subpostCount))
            .put("parsed", JSONObject().put("name", parsed.fieldName).put("type", parsed.typeName))
            .put("openers", org.json.JSONArray(openers.map { it.fieldName })).toString()
            .also { NativeOfflineTrialCurrentPageTargets(cl, it) }
    }

    fun restore(cl: ClassLoader, descriptor: String) = NativeOfflineTrialCurrentPageTargets(cl, descriptor)
}
