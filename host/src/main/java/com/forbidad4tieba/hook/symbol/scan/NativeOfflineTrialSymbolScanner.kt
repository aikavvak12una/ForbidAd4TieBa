package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.symbol.contract.NativeOfflineTrialCodec
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Modifier
import org.json.JSONArray
import org.json.JSONObject
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.MethodData

internal object NativeOfflineTrialSymbolScanner {
    private const val TAG = "NativeOfflineTrial"
    private const val INTENT = "android.content.Intent"

    fun scan(cl: ClassLoader, logger: ScanLogger?): String? = ScanDexQueries.query(TAG, logger) { bridge ->
        fun <T> one(label: String, candidates: List<T>): T = requireNotNull(
            uniqueSemanticCandidate("$TAG.$label", candidates.distinct(), logger),
        ) { "Missing or ambiguous native offline $label" }
        fun instance(method: MethodData, result: String): Boolean = !method.isConstructor &&
            !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) && method.returnTypeName == result
        fun readFields(method: MethodData, owner: String): List<FieldData> = method.usingFields
            .filter { it.usingType.isRead() }.map { it.field }
            .filter { it.declaredClassName == owner && !Modifier.isStatic(it.modifiers) }.distinctBy { it.descriptor }
        fun writes(method: MethodData, field: FieldData): Boolean = method.usingFields.any {
            it.usingType.isWrite() && it.field.descriptor == field.descriptor
        }
        val publish = one("Publish", bridge.findMethod(FindMethod.create().searchPackages("com.baidu.tieba")
            .matcher(MethodMatcher.create().addEqString("PbRequestModelManager notifyNewResult mState:"))).filter {
                !it.isConstructor && !Modifier.isStatic(it.modifiers) && !Modifier.isAbstract(it.modifiers) &&
                    it.returnTypeName in setOf("void", "long") && it.paramTypeNames.isEmpty()
            })
        val owner = publish.declaredClassName
        val methods = requireNotNull(bridge.getClassData(owner)).methods.toList()
        val observer = one("Observer", publish.invokes.filter {
            !Modifier.isStatic(it.modifiers) && it.returnTypeName == "void" &&
                it.paramTypeNames == listOf("int", "int", NativeOfflineTrialCodec.RESPONSE) &&
                Modifier.isInterface(requireNotNull(bridge.getClassData(it.declaredClassName)).modifiers)
        }.distinctBy { it.descriptor })
        val register = one("Register", methods.filter {
            instance(it, "void") && it.paramTypeNames == listOf(observer.declaredClassName) &&
                it.calls("android.os.Handler", "post") && it.calls("android.os.Looper", "getMainLooper")
        })
        val publishedFields = readFields(publish, owner)
        val registeredFields = readFields(register, owner).map { it.descriptor }.toSet()
        val stage = one("Stage", publishedFields.filter { it.typeName == "int" && it.descriptor in registeredFields })
        one("RequestType", publishedFields.filter { it.typeName == "int" && it.descriptor != stage.descriptor })
        val response = one("Response", publishedFields.filter {
            it.typeName == NativeOfflineTrialCodec.RESPONSE && it.descriptor in registeredFields
        })
        val request = one("Request", methods.filter {
            instance(it, "boolean") && it.paramTypeNames.size == 2 && it.paramTypeNames[0] == INTENT &&
                "model.tid" in it.usingStrings &&
                Modifier.isInterface(requireNotNull(bridge.getClassData(it.paramTypeNames[1])).modifiers)
        })
        val threadId = one("ThreadId", request.usingFields.filter { it.usingType.isWrite() }.map { it.field }
            .filter { it.declaredClassName == owner && it.typeName == "java.lang.String" && !Modifier.isStatic(it.modifiers) }
            .distinctBy { it.descriptor })
        val dispatch = one("Dispatch", request.invokes.filter { candidate ->
            candidate.declaredClassName == owner && instance(candidate, "void") && candidate.paramTypeNames.isEmpty() &&
                readFields(candidate, owner).any { it.typeName == "boolean" && writes(candidate, it) } &&
                readFields(candidate, owner).count { field -> field.typeName.startsWith("com.baidu.tieba.") &&
                    candidate.invokes.any { invocation -> instance(invocation, "void") && invocation.paramTypeNames.isEmpty() &&
                        generateSequence(bridge.getClassData(field.typeName)) { it.superClass }
                            .any { it.name == invocation.declaredClassName } }
                } >= 3
        }.distinctBy { it.descriptor })
        val started = one("Started", readFields(dispatch, owner).filter {
            it.typeName == "boolean" && writes(dispatch, it)
        })
        val prime = one("Prime", bridge.findMethod(FindMethod.create().searchPackages("com.baidu.tieba")
            .matcher(MethodMatcher.create().paramTypes(INTENT).addEqString("thread_id").addEqString("pb_page_id"))).filter {
                Modifier.isStatic(it.modifiers) && !it.isConstructor && it.returnTypeName in setOf("void", "boolean") &&
                    it.invokes.any { call -> call.descriptor == request.descriptor } &&
                    it.invokes.any { call -> call.isConstructor && call.declaredClassName == owner }
            })
        fun method(method: MethodData) = JSONObject().put("owner", method.declaredClassName).put("name", method.methodName)
            .put("params", JSONArray(method.paramTypeNames)).put("return", method.returnTypeName)
            .put("static", Modifier.isStatic(method.modifiers))
        fun field(field: FieldData) = JSONObject().put("owner", field.declaredClassName)
            .put("name", field.fieldName).put("type", field.typeName)
        JSONObject().put("v", 1).put("methods", JSONObject().apply {
            listOf("request" to request, "dispatch" to dispatch, "publish" to publish,
                "prime" to prime, "register" to register, "observer" to observer).forEach { (key, value) -> put(key, method(value)) }
        }).put("fields", JSONObject().apply {
            listOf("threadId" to threadId, "stage" to stage, "response" to response, "started" to started)
                .forEach { (key, value) -> put(key, field(value)) }
        }).toString().also { NativeOfflineTrialCodec.restore(it, cl) }
    }
}
