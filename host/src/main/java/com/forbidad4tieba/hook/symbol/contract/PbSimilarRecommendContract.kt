package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.scan.PbSimilarRecommendSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.scanSubStep
import com.forbidad4tieba.hook.symbol.status.HookPointStatus
import java.lang.reflect.Method

/** Owns the PB first-floor similar/related recommendation card insertion symbol. */
object PbSimilarRecommendContract : SymbolContract("PbSimilarRecommend") {
    val insert = text("pbSimilarRecommendInsert")
    private val required = SymbolDependencies(insert)

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) {
        output[insert] = scan.runScanStep("PbSimilarRecommend", scan.logger, scan.scanErrors, null) {
            PbSimilarRecommendSymbolScanner.scan(scan.cl, scan.logger)
        }
    }

    fun resolve(cl: ClassLoader, symbols: HookSymbols): Method? {
        val descriptor = symbols[insert] ?: return null
        return scanSubStep("PbSimilarRecommend.Restore", null, null) {
            PbSimilarRecommendSymbolScanner.restore(cl, descriptor)
        }
    }

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        val descriptor = symbols[insert] ?: return true
        return scanSubStep("PbSimilarRecommend.Cache", null, false) {
            PbSimilarRecommendSymbolScanner.restore(cl, descriptor)
            true
        }
    }

    internal override fun capabilities(symbols: HookSymbols) =
        mapOf(HookFeatureKey.FILTER_PB_SIMILAR_RECOMMEND to required.requiredStatus(symbols))

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        add("PbSimilarRecommend.Insert", symbols[insert] ?: "similar recommend insert", required.checks(symbols))
    }.build()

    internal override val pointOwners = listOf(
        PointOwner("PbSimilarRecommend.", true, listOf(HookFeatureKey.FILTER_PB_SIMILAR_RECOMMEND)),
    )
}
