package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.model.*
import com.forbidad4tieba.hook.symbol.scan.HookSymbolScanSession
import com.forbidad4tieba.hook.symbol.scan.ScanReflection
import com.forbidad4tieba.hook.symbol.scan.scanSubStep
import com.forbidad4tieba.hook.symbol.status.HookPointStatus
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object AbTestOptContract : SymbolContract("AbTestOpt") {
    private const val OWNER = StableTiebaHookPoints.UBS_AB_TEST_HELPER_CLASS
    private const val METHOD_NAME = "isExistSid"

    val isExistSidMethod = text("abTestOptIsExistSid")
    private val required = SymbolDependencies(isExistSidMethod)

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) {
        val resolved = scan.runScanStep("AbTestOpt", scan.logger, scan.scanErrors, null as String?) {
            val paths = listOfNotNull(scan.context.applicationInfo?.sourceDir) +
                scan.context.applicationInfo?.splitSourceDirs.orEmpty()
            HookSymbolScanSession.withDexKitBridge(paths, scan.logger) { source ->
                val helper = ScanReflection.safeFindClass(OWNER, scan.cl) ?: return@withDexKitBridge null
                val candidates = source.bridge.getClassData(OWNER)?.methods.orEmpty().filter {
                    it.methodName == METHOD_NAME &&
                        Modifier.isStatic(it.modifiers) &&
                        it.paramTypeNames == listOf(String::class.java.name) &&
                        it.returnTypeName == "boolean"
                }
                val candidate = candidates.singleOrNull()
                val hasConsumer = candidate?.callers.orEmpty().any { it.declaredClassName != OWNER }
                val reflected = runCatching { helper.getDeclaredMethod(METHOD_NAME, String::class.java) }.getOrNull()
                if (candidate == null || !hasConsumer || reflected == null || !isValidMethod(reflected)) {
                    HookSymbolScanDiagnostics.log(
                        scan.logger,
                        "AbTestOpt.$METHOD_NAME: unavailable candidates=${candidates.size} consumer=$hasConsumer",
                    )
                    null
                } else {
                    METHOD_NAME
                }
            }
        }
        output[isExistSidMethod] = resolved
    }

    fun resolve(cl: ClassLoader, symbols: HookSymbols): Method? {
        val name = symbols[isExistSidMethod] ?: return null
        return restore(cl, name)
    }

    internal fun restore(cl: ClassLoader, name: String?): Method? =
        restore(cl, OWNER, name)

    internal fun restore(cl: ClassLoader, ownerClassName: String, name: String?): Method? {
        if (name != METHOD_NAME) return null
        return scanSubStep("AbTestOpt.Restore", null, null as Method?) {
            val helper = ScanReflection.safeFindClass(ownerClassName, cl) ?: return@scanSubStep null
            val method = helper.getDeclaredMethod(METHOD_NAME, String::class.java)
            check(isValidMethod(method)) { "invalid AB test method signature: $ownerClassName#$METHOD_NAME" }
            method.apply { isAccessible = true }
        }
    }

    internal fun isValidMethod(method: Method): Boolean =
        Modifier.isPublic(method.modifiers) &&
            Modifier.isStatic(method.modifiers) &&
            method.parameterTypes.size == 1 &&
            method.parameterTypes[0] == String::class.java &&
            method.returnType == Boolean::class.javaPrimitiveType

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        val cached = symbols[isExistSidMethod] ?: return true
        return restore(cl, cached) != null
    }

    internal override fun capabilities(symbols: HookSymbols): Map<String, HookFeatureStatus> =
        mapOf(HookFeatureKey.OPTIMIZE_AB_FLAGS to required.requiredStatus(symbols))

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        add(
            "AbTestOpt.IsExistSid",
            symbols[isExistSidMethod]?.let { "$OWNER#$it(String)" } ?: "$OWNER#$METHOD_NAME(String)",
            required.checks(symbols),
        )
    }.build()

    internal override val pointOwners = listOf(
        PointOwner("AbTestOpt.", true, listOf(HookFeatureKey.OPTIMIZE_AB_FLAGS)),
    )
}
