package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.model.LzlStyleExperiment
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object LzlStyleSymbolScanner {
    const val OWNER = StableTiebaHookPoints.UBS_AB_TEST_HELPER_CLASS

    fun scan(cl: ClassLoader, logger: ScanLogger?): Map<LzlStyleExperiment, String> =
        ScanDexQueries.query("LzlStyle", logger) { bridge ->
            val helper = Class.forName(OWNER, false, cl)
            val methods = bridge.getClassData(OWNER)?.methods.orEmpty()
            val selected = LzlStyleExperiment.entries.mapNotNull { role ->
                val method = uniqueSemanticCandidate("LzlStyle.$role", methods.filter {
                    it.methodName == role.methodName && Modifier.isPublic(it.modifiers) &&
                        Modifier.isStatic(it.modifiers) && it.paramTypeNames.isEmpty() &&
                        it.returnTypeName == "boolean" && role.sid in it.usingStrings &&
                        it.calls(OWNER, "isExistSid")
                }, logger) ?: return@mapNotNull null
                restore(helper, role, method.methodName)
                role to method
            }.toMap()
            // All flags must still feed the same mode selection outside the AB helper.
            val consumers = selected.values.map { method ->
                method.callers.filter {
                    it.declaredClassName != OWNER && it.paramTypeNames.isEmpty() && it.returnTypeName == "int"
                }.map { it.descriptor }.toSet()
            }
            if (selected.size == LzlStyleExperiment.entries.size && consumers.reduce(Set<String>::intersect).isNotEmpty()) {
                selected.mapValues { it.value.methodName }
            } else {
                HookSymbolScanDiagnostics.log(logger, "LzlStyle: incomplete flags or missing common mode consumer")
                emptyMap()
            }
        }.orEmpty()

    fun restore(cl: ClassLoader, role: LzlStyleExperiment, name: String): Method =
        restore(Class.forName(OWNER, false, cl), role, name)

    private fun restore(owner: Class<*>, role: LzlStyleExperiment, name: String): Method {
        require(name == role.methodName) { "Unexpected comment style descriptor: $name" }
        return owner.getDeclaredMethod(name).apply {
            require(Modifier.isPublic(modifiers) && Modifier.isStatic(modifiers) &&
                parameterTypes.isEmpty() && returnType == Boolean::class.javaPrimitiveType)
            isAccessible = true
        }
    }
}
