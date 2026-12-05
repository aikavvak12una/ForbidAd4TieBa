package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.symbol.model.NativeOfflineFavoriteArchiveTargets
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import org.json.JSONObject
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Modifier

internal object NativeOfflineFavoriteArchiveSymbolScanner {
    private const val TAG = "NativeOfflineFavoriteArchive"

    fun scan(cl: ClassLoader, logger: ScanLogger?): String? = ScanDexQueries.query(TAG, logger) { bridge ->
        val modelClass = NativeOfflineFavoriteArchiveTargets.MODEL_CLASS
        val resultClass = NativeOfflineFavoriteArchiveTargets.RESULT_CLASS
        val callbacks = bridge.findMethod(
            FindMethod.create().searchPackages("com.baidu.tieba").matcher(
                MethodMatcher.create().returnType("void").paramTypes(
                    resultClass,
                ).usingStrings(listOf("add_collection_thread"), StringMatchType.Equals),
            ),
        ).filter { method ->
            !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
                method.invokes.any {
                    it.declaredClassName == resultClass && it.methodName == "isSuccess" &&
                        it.paramTypeNames.isEmpty() && it.returnTypeName == "boolean"
                } && method.getMethodInstance(cl).let { !it.isBridge && it.declaringClass.enclosingClass?.name == modelClass }
        }
        val callback = requireNotNull(uniqueSemanticCandidate("$TAG.CollectResult", callbacks, logger)) {
            "Collection model result callback missing or ambiguous"
        }
        val owner = callback.declaredClassName
        val usedFields = callback.usingFields.map { it.field }.distinctBy { it.descriptor }
        fun callbackField(type: String) = requireNotNull(uniqueSemanticCandidate(
            "$TAG.ResultField.$type",
            usedFields.filter { it.declaredClassName == owner && it.typeName == type && !Modifier.isStatic(it.modifiers) },
            logger,
        )) { "Result field missing or ambiguous: $type" }
        val modelFields = requireNotNull(bridge.getClassData(modelClass)).fields
        fun modelField(type: String) = requireNotNull(uniqueSemanticCandidate(
            "$TAG.ModelField.$type",
            modelFields.filter { it.typeName == type && !Modifier.isStatic(it.modifiers) },
            logger,
        )) { "Model field missing or ambiguous: $type" }
        JSONObject().put("owner", owner).put("name", callback.methodName)
            .put("collect", callbackField("boolean").fieldName)
            .put("model", callbackField(modelClass).fieldName)
            .put("data", modelField(NativeOfflineFavoriteArchiveTargets.DATA_CLASS).fieldName)
            .put("currentTask", modelField(owner).fieldName).toString()
            .also { NativeOfflineFavoriteArchiveTargets(cl, it) }
    }

    fun restore(descriptor: String, cl: ClassLoader): NativeOfflineFavoriteArchiveTargets =
        NativeOfflineFavoriteArchiveTargets(cl, descriptor)
}
