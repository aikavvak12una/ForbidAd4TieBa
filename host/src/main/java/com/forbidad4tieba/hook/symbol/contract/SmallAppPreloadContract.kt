package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.scan.SmallAppPreloadSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.scanSubStep
import com.forbidad4tieba.hook.symbol.status.HookPointStatus
import java.lang.reflect.Method

data class SmallAppPreloadTarget(val fillPool: Method, val commonHelperClass: Class<*>)

object SmallAppPreloadContract : SymbolContract("SmallAppPreload") {
    val commonPoolFill = text("smallAppCommonPoolFill")
    private val required = SymbolDependencies(commonPoolFill)

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) {
        val descriptor = scan.runScanStep("SmallAppPreload", scan.logger, scan.scanErrors, null as String?) {
            SmallAppPreloadSymbolScanner.scan(scan.cl, scan.logger)
        }
        output[commonPoolFill] = descriptor
    }

    fun resolve(cl: ClassLoader, symbols: HookSymbols): SmallAppPreloadTarget? =
        resolve(
            cl = cl,
            symbols = symbols,
            baseClassName = SmallAppPreloadSymbolScanner.BASE_HELPER_CLASS,
            commonClassName = SmallAppPreloadSymbolScanner.COMMON_HELPER_CLASS,
        )

    internal fun resolve(
        cl: ClassLoader,
        symbols: HookSymbols,
        baseClassName: String,
        commonClassName: String,
    ): SmallAppPreloadTarget? {
        val descriptor = symbols[commonPoolFill]?.takeIf { it.isNotBlank() } ?: return null
        return scanSubStep("SmallAppPreload.Restore", null, null) {
            SmallAppPreloadSymbolScanner.restore(cl, descriptor, baseClassName, commonClassName)
        }
    }

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean =
        isCacheValid(
            symbols = symbols,
            cl = cl,
            baseClassName = SmallAppPreloadSymbolScanner.BASE_HELPER_CLASS,
            commonClassName = SmallAppPreloadSymbolScanner.COMMON_HELPER_CLASS,
        )

    internal fun isCacheValid(
        symbols: HookSymbols,
        cl: ClassLoader,
        baseClassName: String,
        commonClassName: String,
    ): Boolean = scanSubStep("SmallAppPreload.Cache", null, false) {
        val descriptor = symbols[commonPoolFill]?.takeIf { it.isNotBlank() } ?: return@scanSubStep true
        SmallAppPreloadSymbolScanner.restore(cl, descriptor, baseClassName, commonClassName)
        true
    }

    internal override fun capabilities(symbols: HookSymbols) =
        mapOf(HookFeatureKey.DISABLE_SMALL_APP_PRELOAD to required.requiredStatus(symbols))

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        add(
            "SmallAppPreload.CommonPoolFill",
            symbols[commonPoolFill] ?: "common hybrid WebView pool fill",
            required.checks(symbols),
        )
    }.build()

    internal override val pointOwners = listOf(
        PointOwner("SmallAppPreload.", true, listOf(HookFeatureKey.DISABLE_SMALL_APP_PRELOAD)),
    )
}
