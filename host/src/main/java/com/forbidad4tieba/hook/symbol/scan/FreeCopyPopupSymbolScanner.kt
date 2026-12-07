package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.symbol.contract.FreeCopyContract
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger

internal object FreeCopyPopupSymbolScanner {
    fun scan(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        val match = ScanReflection.runRules(cl, listOf(FreeCopyPopupRule()), logger, "freeCopyPopup")
            ?: return
        output[FreeCopyContract.freeCopyPopupMenuClass] = match.className
        output[FreeCopyContract.freeCopyPopupContentViewMethod] = match.methodName
        output[FreeCopyContract.freeCopyPopupTextField] = match.fieldName
    }
}
