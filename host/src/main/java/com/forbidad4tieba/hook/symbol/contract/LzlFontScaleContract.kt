package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.contracts.Diagnostics
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.LzlFontScaleTargets
import com.forbidad4tieba.hook.symbol.scan.LzlFontScaleSymbolScanner
import com.forbidad4tieba.hook.symbol.status.HookPointStatus

/** Owns the cached descriptors and host rules for proportional LZL font scaling. */
object LzlFontScaleContract : SymbolContract("LzlFontScale") {
    val tbConfigClass = text("lzlFontScale.tbConfigClass")
    val fullViewBindMethod = text("lzlFontScale.fullViewBindMethod")
    val oldViewBindMethod = text("lzlFontScale.oldViewBindMethod")
    val subUseCaseOldSizeMethod = text("lzlFontScale.subUseCaseOldSizeMethod")
    val subUseCaseNewSizeMethod = text("lzlFontScale.subUseCaseNewSizeMethod")
    val subPbItemHolderClass = text("lzlFontScale.subPbItemHolderClass")

    private val required = SymbolDependencies(
        tbConfigClass,
        fullViewBindMethod,
        oldViewBindMethod,
        subUseCaseOldSizeMethod,
        subUseCaseNewSizeMethod,
    )

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) = with(scan) {
        val result = runScanStep(
            "LzlFontScale",
            logger,
            scanErrors,
            LzlFontScaleSymbolScanner.ScanResult(),
        ) {
            LzlFontScaleSymbolScanner.scan(cl, logger)
        }
        output[tbConfigClass] = result.tbConfigClass
        output[fullViewBindMethod] = result.fullViewBindMethod
        output[oldViewBindMethod] = result.oldViewBindMethod
        output[subUseCaseOldSizeMethod] = result.subUseCaseOldSizeMethod
        output[subUseCaseNewSizeMethod] = result.subUseCaseNewSizeMethod
        output[subPbItemHolderClass] = result.subPbItemHolderClass
    }

    fun resolve(cl: ClassLoader, symbols: HookSymbols?): LzlFontScaleTargets? {
        if (symbols == null || required.missing(symbols).isNotEmpty()) return null
        return try {
            LzlFontScaleSymbolScanner.restore(
                cl = cl,
                tbConfigClass = requireNotNull(symbols[tbConfigClass]),
                fullViewBindMethod = requireNotNull(symbols[fullViewBindMethod]),
                oldViewBindMethod = requireNotNull(symbols[oldViewBindMethod]),
                subUseCaseOldSizeMethod = requireNotNull(symbols[subUseCaseOldSizeMethod]),
                subUseCaseNewSizeMethod = requireNotNull(symbols[subUseCaseNewSizeMethod]),
                subPbItemHolderClass = symbols[subPbItemHolderClass],
            )
        } catch (failure: Throwable) {
            Diagnostics.log("[LzlFontScale] symbol restore failed: ${failure.message}")
            Diagnostics.log(failure)
            null
        }
    }

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        val hasAny = listOf(
            symbols[tbConfigClass],
            symbols[fullViewBindMethod],
            symbols[oldViewBindMethod],
            symbols[subUseCaseOldSizeMethod],
            symbols[subUseCaseNewSizeMethod],
            symbols[subPbItemHolderClass],
        ).any { !it.isNullOrBlank() }
        if (!hasAny) return true
        if (required.missing(symbols).isNotEmpty()) return false
        return try {
            LzlFontScaleSymbolScanner.restore(
                cl = cl,
                tbConfigClass = requireNotNull(symbols[tbConfigClass]),
                fullViewBindMethod = requireNotNull(symbols[fullViewBindMethod]),
                oldViewBindMethod = requireNotNull(symbols[oldViewBindMethod]),
                subUseCaseOldSizeMethod = requireNotNull(symbols[subUseCaseOldSizeMethod]),
                subUseCaseNewSizeMethod = requireNotNull(symbols[subUseCaseNewSizeMethod]),
                subPbItemHolderClass = symbols[subPbItemHolderClass],
            )
            true
        } catch (failure: Throwable) {
            Diagnostics.log("[LzlFontScale] cache validation failed: ${failure.message}")
            false
        }
    }

    internal override fun capabilities(symbols: HookSymbols): Map<String, HookFeatureStatus> {
        val missingCritical = required.missing(symbols)
        val missingOptional = if (symbols[subPbItemHolderClass].isNullOrBlank()) {
            listOf(subPbItemHolderClass.cacheKey)
        } else {
            emptyList()
        }
        val status = when {
            missingCritical.isNotEmpty() -> HookFeatureStatus(
                state = HookFeatureState.DISABLED,
                missingCritical = missingCritical,
                missingOptional = missingOptional,
            )
            missingOptional.isNotEmpty() -> HookFeatureStatus(
                state = HookFeatureState.PARTIAL,
                missingOptional = missingOptional,
            )
            else -> HookFeatureStatus(state = HookFeatureState.FULL)
        }
        return mapOf(HookFeatureKey.LZL_FONT_SCALE to status)
    }

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        add(
            "LzlFontScale.TbConfig",
            symbols[tbConfigClass] ?: "-",
            listOf(tbConfigClass.check(symbols)),
        )
        add(
            "LzlFontScale.FullViewBind",
            "${LzlFontScaleSymbolScanner.SUB_FLOOR_FULL_VIEW_CLASS}.${symbols[fullViewBindMethod] ?: "-"}",
            listOf(fullViewBindMethod.check(symbols)),
        )
        add(
            "LzlFontScale.OldViewBind",
            "${LzlFontScaleSymbolScanner.SUB_FLOOR_VIEW_CLASS}.${symbols[oldViewBindMethod] ?: "-"}",
            listOf(oldViewBindMethod.check(symbols)),
        )
        add(
            "LzlFontScale.SubUseCaseSize",
            "${LzlFontScaleSymbolScanner.SUB_USE_CASE_CLASS}.${symbols[subUseCaseOldSizeMethod] ?: "-"}/${symbols[subUseCaseNewSizeMethod] ?: "-"}",
            listOf(subUseCaseOldSizeMethod.check(symbols), subUseCaseNewSizeMethod.check(symbols)),
        )
        addOptional(
            "LzlFontScale.SubPbItemHolder",
            symbols[subPbItemHolderClass] ?: "-",
            listOf(subPbItemHolderClass.check(symbols)),
        )
    }.build()

    internal override val pointOwners = listOf(
        PointOwner("LzlFontScale.", true, listOf(HookFeatureKey.LZL_FONT_SCALE)),
    )
}
