package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialCurrentPageTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialInlineTargets
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Modifier
import org.json.JSONObject
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher

internal object NativeOfflineTrialInlineSymbolScanner {
    private const val TAG = "NativeOfflineFavoriteArchive.InlineReplies"

    fun scan(cl: ClassLoader, logger: ScanLogger?): String? = ScanDexQueries.query(TAG, logger) { bridge ->
        fun <T> one(label: String, values: List<T>): T = requireNotNull(
            uniqueSemanticCandidate("$TAG.$label", values.distinct(), logger),
        ) { "Inline reply $label missing or ambiguous" }
        val scope = one("apply", bridge.findMethod(FindMethod.create()
            .searchPackages("com.baidu.tieba.pb.pagebrowser.comment")
            .matcher(MethodMatcher.create().addUsingString("getInst().getString(R.string.sub_pb_expand_fail)")))
            .filter { method ->
                !Modifier.isStatic(method.modifiers) && method.returnTypeName == "java.lang.Object" &&
                    method.paramTypeNames.size == 2 && method.paramTypeNames[1] == "kotlin.coroutines.Continuation" &&
                    method.calls("java.util.Map", "get") && method.calls("java.util.Map", "put")
            })
        val comments = NativeOfflineTrialCurrentPageTargets.COMMENTS
        val post = NativeOfflineTrialCurrentPageTargets.POST_DATA
        val outcome = scope.paramTypeNames[0]
        val success = one("success", scope.invokes.filter {
            it.declaredClassName == outcome && it.returnTypeName == "boolean" && it.paramTypeNames.isEmpty() &&
                !Modifier.isStatic(it.modifiers)
        }.distinctBy { it.descriptor })
        val state = one("nextState", scope.invokes.filter {
            it.declaredClassName == outcome && it.returnTypeName != "boolean" && it.paramTypeNames.isEmpty() &&
                !Modifier.isStatic(it.modifiers)
        }.distinctBy { it.descriptor })
        fun captured(type: String) = one(type, scope.usingFields.filter { it.usingType.isRead() }.map { it.field }.filter {
            it.declaredClassName == scope.declaredClassName && it.typeName == type &&
                !Modifier.isStatic(it.modifiers) && Modifier.isFinal(it.modifiers)
        }.distinctBy { it.descriptor })
        val mapGetter = one("statesAccessor", scope.invokes.filter {
            it.declaredClassName == comments && it.paramTypeNames == listOf(comments) &&
                Modifier.isStatic(it.modifiers) && Map::class.java.isAssignableFrom(it.getMethodInstance(cl).returnType)
        }.distinctBy { it.descriptor })
        val states = one("states", mapGetter.usingFields.filter { it.usingType.isRead() }.map { it.field }.filter {
            it.declaredClassName == comments && !Modifier.isStatic(it.modifiers) &&
                Map::class.java.isAssignableFrom(it.getFieldInstance(cl).type)
        }.distinctBy { it.descriptor })
        val result = cl.loadClass(outcome)
        val added = one("addedCount", result.declaredFields.filter {
            it.type == Int::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers) && Modifier.isFinal(it.modifiers)
        })
        JSONObject().put("v", 1).put("collector", scope.declaredClassName).put("result", outcome)
            .put("state", state.returnTypeName).put("apply", scope.methodName)
            .put("comments", captured(comments).fieldName).put("parent", captured(post).fieldName)
            .put("key", captured("java.lang.String").fieldName).put("request", captured(state.returnTypeName).fieldName)
            .put("states", states.fieldName).put("added", added.name)
            .put("success", success.methodName).put("nextState", state.methodName).toString()
            .also { NativeOfflineTrialInlineTargets(cl, it) }
    }
}
