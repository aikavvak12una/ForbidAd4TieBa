package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.symbol.contract.PbFallingContract
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger

internal object PbFallingSymbolScanner {
    fun scan(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        val match = ScanReflection.runRules(cl, listOf(PbFallingViewRule()), logger, "pbFalling") ?: return
        output[PbFallingContract.pbFallingViewClass] = match.className
        val parts = match.methodName.split(",")
        if (parts.size < 3) return
        output[PbFallingContract.pbFallingInitMethod] = parts[0]
        output[PbFallingContract.pbFallingShowMethod] = parts[1]
        output[PbFallingContract.pbFallingClearMethod] = parts[2]
    }
}
