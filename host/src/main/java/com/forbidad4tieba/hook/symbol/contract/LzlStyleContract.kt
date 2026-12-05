package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.contracts.Diagnostics
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.LzlStyleExperiment
import com.forbidad4tieba.hook.symbol.model.LzlStyleTargets
import com.forbidad4tieba.hook.symbol.scan.LzlStyleSymbolScanner
import com.forbidad4tieba.hook.symbol.status.HookPointStatus

object LzlStyleContract : SymbolContract("LzlStyle") {
    internal val descriptors = LzlStyleExperiment.entries.associateWith { text("lzlStyle.${it.name}") }
    private val required = SymbolDependencies(*descriptors.values.toTypedArray())

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) = with(scan) {
        val result = runScanStep("LzlStyle", logger, scanErrors, emptyMap<LzlStyleExperiment, String>()) {
            LzlStyleSymbolScanner.scan(cl, logger)
        }
        descriptors.forEach { (role, key) -> output[key] = result[role] }
    }

    fun resolve(cl: ClassLoader, symbols: HookSymbols): LzlStyleTargets? {
        if (required.missing(symbols).isNotEmpty()) return null
        return try {
            LzlStyleTargets(descriptors.mapValues { (role, key) ->
                LzlStyleSymbolScanner.restore(cl, role, requireNotNull(symbols[key]))
            })
        } catch (failure: Throwable) {
            Diagnostics.log("[LzlStyle] invalid cached group: ${failure.message}")
            Diagnostics.log(failure)
            null
        }
    }

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean = try {
        descriptors.forEach { (role, key) -> symbols[key]?.let { LzlStyleSymbolScanner.restore(cl, role, it) } }
        true
    } catch (failure: Throwable) {
        Diagnostics.log("[LzlStyle] cache restoration failed: ${failure.message}")
        false
    }

    internal override fun capabilities(symbols: HookSymbols): Map<String, HookFeatureStatus> =
        mapOf(HookFeatureKey.LZL_STYLE to required.requiredStatus(symbols))

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        descriptors.forEach { (role, key) ->
            add("LzlStyle.$role", "${LzlStyleSymbolScanner.OWNER}.${symbols[key] ?: "-"}()", listOf(key.check(symbols)))
        }
    }.build()

    internal override val pointOwners = listOf(PointOwner("LzlStyle.", true, listOf(HookFeatureKey.LZL_STYLE)))
}
