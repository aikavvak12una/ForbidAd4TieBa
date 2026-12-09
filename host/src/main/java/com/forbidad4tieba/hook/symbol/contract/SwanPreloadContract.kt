package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.symbol.model.*
import com.forbidad4tieba.hook.symbol.scan.SwanPreloadSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.scanSubStep
import com.forbidad4tieba.hook.symbol.status.HookPointStatus
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object SwanPreloadContract : SymbolContract("SwanPreload") {
    private const val INIT_SWAN_APP_TASK_CLASS = "com.baidu.searchbox.task.async.appcreate.InitSwanAppTask"
    private const val INIT_SWAN_APP_TASK_METHOD = "execute"

    val dispatch = text("swanPreloadDispatch")
    val schedule = text("swanPreloadSchedule")
    private val required = SymbolDependencies(dispatch, schedule)

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) {
        val result = scan.runScanStep("SwanPreload", scan.logger, scan.scanErrors, null as String? to null) {
            SwanPreloadSymbolScanner.scan(scan.cl, scan.logger)
        }
        output[dispatch] = result.first
        output[schedule] = result.second
    }

    fun resolve(cl: ClassLoader, symbols: HookSymbols): List<Method>? {
        if (required.missing(symbols).isNotEmpty()) return null
        return scanSubStep("SwanPreload.Restore", null, null) {
            listOf(SwanPreloadSymbolScanner.restore(cl, symbols[dispatch]!!, false),
                SwanPreloadSymbolScanner.restore(cl, symbols[schedule]!!, true)).also {
                check(it[0].declaringClass == it[1].declaringClass)
            }
        }
    }

    /**
     * Public unobfuscated startup task that eagerly initializes Swan SDK on cold start
     * (main-thread init stall + background BCP/core pre-downloads). Explicit mini-program
     * launches initialize on demand via SwanEntryActivity. Fails closed when absent or changed.
     */
    fun resolveStartupTask(cl: ClassLoader): Method? =
        resolveStartupTask(cl, INIT_SWAN_APP_TASK_CLASS)

    internal fun resolveStartupTask(cl: ClassLoader, className: String): Method? =
        scanSubStep("SwanPreload.StartupTask", null, null) {
            val taskClass = Class.forName(className, false, cl)
            val execute = taskClass.getDeclaredMethod(INIT_SWAN_APP_TASK_METHOD)
            val modifiers = execute.modifiers
            check(!Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && execute.returnType == Void.TYPE) {
                "Invalid startup task method signature: ${taskClass.name}#${execute.name}"
            }
            execute
        }

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean =
        scanSubStep("SwanPreload.Cache", null, false) {
            val first = symbols[dispatch]?.let { SwanPreloadSymbolScanner.restore(cl, it, false) }
            val second = symbols[schedule]?.let { SwanPreloadSymbolScanner.restore(cl, it, true) }
            check(first == null || second == null || first.declaringClass == second.declaringClass)
            true
        }

    internal override fun capabilities(symbols: HookSymbols) =
        mapOf(HookFeatureKey.DISABLE_SWAN_PRELOAD to required.requiredStatus(symbols))

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        add("SwanPreload.Dispatch", symbols[dispatch] ?: "preload next service", SymbolDependencies(dispatch).checks(symbols))
        add("SwanPreload.Schedule", symbols[schedule] ?: "preload before client binding", SymbolDependencies(schedule).checks(symbols))
    }.build()

    internal override val pointOwners = listOf(PointOwner("SwanPreload.", true, listOf(HookFeatureKey.DISABLE_SWAN_PRELOAD)))
}
