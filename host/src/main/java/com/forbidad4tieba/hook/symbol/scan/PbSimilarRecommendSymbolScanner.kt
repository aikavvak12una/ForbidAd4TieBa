package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object PbSimilarRecommendSymbolScanner {
    private val REQUIRED_STRINGS = listOf(
        "data",
        "list",
        "mPbFragment",
        "data.similarContent",
        "contentThreadData.similarThread.getTid()",
    )

    fun scan(cl: ClassLoader, logger: ScanLogger?): String? {
        val methods = ScanDexQueries.methods(StableTiebaHookPoints.PB_LEGACY_HEADER_BUSINESS_KT_CLASS, logger)
        val matched = uniqueSemanticCandidate(
            "PbSimilarRecommend.Insert",
            methods.filter { candidate ->
                isShape(candidate.modifiers, candidate.returnTypeName, candidate.paramTypeNames) &&
                    candidate.usingStrings.containsAll(REQUIRED_STRINGS)
            },
            logger,
        ) ?: return null
        val member = matched.getMethodInstance(cl)
        check(isShape(member.modifiers, member.returnType.name, member.parameterTypes.map { it.name }))
        return "${member.declaringClass.name}#${member.name}"
    }

    internal fun isShape(modifiers: Int, returnType: String, params: List<String>): Boolean =
        Modifier.isStatic(modifiers) &&
            !Modifier.isAbstract(modifiers) &&
            returnType == "int" &&
            params.size == 4 &&
            params[1] == "java.util.ArrayList" &&
            params[2] == "int"

    fun restore(cl: ClassLoader, descriptor: String): Method {
        val parts = descriptor.split('#')
        require(parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank())
        return Class.forName(parts[0], false, cl).declaredMethods.singleOrNull { method ->
            method.name == parts[1] &&
                isShape(method.modifiers, method.returnType.name, method.parameterTypes.map { it.name })
        }?.apply { isAccessible = true } ?: error("Invalid PB similar recommend target: $descriptor")
    }
}
