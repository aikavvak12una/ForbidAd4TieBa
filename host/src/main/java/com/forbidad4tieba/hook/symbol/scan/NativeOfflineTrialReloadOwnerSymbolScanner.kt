package com.forbidad4tieba.hook.symbol.scan

import android.app.Activity
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadOwnerTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadOwnerTargets.Companion.NET_MESSAGE
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadOwnerTargets.Companion.RESUME
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadOwnerTargets.Companion.SUSPEND_LAMBDA
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadOwnerTargets.Companion.USE_CASE
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Modifier
import org.json.JSONArray
import org.json.JSONObject
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.MethodData

internal object NativeOfflineTrialReloadOwnerSymbolScanner {
    private const val TAG = "NativeOfflineTrial.ReloadOwner"
    private const val FLOW = "kotlinx.coroutines.flow.Flow"

    fun scan(cl: ClassLoader, logger: ScanLogger?): String? = ScanDexQueries.query(TAG, logger) { bridge ->
        val useCase = bridge.getClassData(USE_CASE) ?: return@query null
        val carrier = NativeOfflineTrialReloadTargets.PAGE_BROWSER_REQUEST_MESSAGE_CLASS
        val message = NativeOfflineTrialReloadTargets.HTTP_MESSAGE_CLASS
        val activity = uniqueSemanticCandidate("$TAG.Activity", useCase.fields.filter { field ->
            isFinalInstance(field) && ScanReflection.safeFindClass(field.typeName, cl)?.let(Activity::class.java::isAssignableFrom) == true &&
                useCase.methods.any { constructor ->
                    constructor.isConstructor && field.typeName in constructor.paramTypeNames && constructor.writes(field)
                }
        }, logger) ?: return@query null

        val callbacks = useCase.methods.filter { !it.isConstructor && it.returnTypeName == FLOW }.flatMap { entry ->
            entry.invokes.filter { it.isConstructor && USE_CASE in it.paramTypeNames }.mapNotNull {
                bridge.getClassData(it.declaredClassName)?.takeIf { candidate -> candidate.superClass?.name == SUSPEND_LAMBDA }
            }
        }.distinctBy { it.name }
        val scope = uniqueSemanticCandidate(TAG, callbacks.flatMap { callback ->
            callback.methods.filter { method ->
                method.methodName == RESUME && method.paramTypeNames == listOf("java.lang.Object") &&
                    method.returnTypeName == "java.lang.Object" && !Modifier.isStatic(method.modifiers) &&
                    method.invokes.any { it.isConstructor && it.declaredClassName == carrier } &&
                    method.invokes.any {
                        it.methodName == "getHttpMessage" && it.paramTypeNames.isEmpty() && it.returnTypeName == message &&
                            it.declaredClassName in setOf(carrier, NET_MESSAGE)
                    }
            }
        }, logger) ?: return@query null
        val callback = bridge.getClassData(scope.declaredClassName) ?: return@query null
        val owner = uniqueSemanticCandidate("$TAG.UseCase", callback.fields.filter { field ->
            field.typeName == USE_CASE && isFinalInstance(field) && scope.usingFields.any {
                it.usingType.isRead() && it.field.descriptor == field.descriptor
            }
        }, logger) ?: return@query null
        val constructor = uniqueSemanticCandidate("$TAG.Carrier", scope.invokes.filter {
            it.isConstructor && it.declaredClassName == carrier
        }.distinctBy { it.descriptor }, logger) ?: return@query null
        val descriptor = JSONObject().put("v", 1).put("coroutine", scope.declaredClassName)
            .put("useCase", owner.fieldName).put("activity", activity.fieldName)
            .put("params", JSONArray(constructor.paramTypeNames)).toString()
        NativeOfflineTrialReloadOwnerTargets(cl, descriptor)
        descriptor
    }

    private fun isFinalInstance(field: FieldData): Boolean = Modifier.isFinal(field.modifiers) && !Modifier.isStatic(field.modifiers)

    private fun MethodData.writes(field: FieldData): Boolean = usingFields.any {
        it.usingType.isWrite() && it.field.descriptor == field.descriptor
    }
}
