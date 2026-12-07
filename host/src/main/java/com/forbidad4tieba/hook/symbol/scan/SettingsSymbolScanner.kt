package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.contract.SettingsContract
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger

internal object SettingsSymbolScanner {
    fun scan(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        val navClassName = StableTiebaHookPoints.NAVIGATION_BAR_CLASS
        val navClass = ScanReflection.safeFindClass(navClassName, cl)
        if (navClass == null) {
            recordScanIssue(logger, "SettingsMenuHook", "nav class not found: $navClassName")
            return
        }

        val match = ScanReflection.runRules(
            cl,
            listOf(SettingsLevel1Rule(navClass)),
            logger,
            "settings",
        ) ?: return

        output[SettingsContract.settingsClass] = match.className
        output[SettingsContract.settingsInitMethod] = match.methodName
        output[SettingsContract.settingsContainerField] = match.fieldName
    }

    private fun recordScanIssue(logger: ScanLogger?, tag: String, detail: String) {
        HookSymbolScanSession.get()?.scanErrors?.let { errors ->
            HookSymbolScanDiagnostics.recordScanIssue(logger, tag, errors, detail)
        } ?: HookSymbolScanDiagnostics.log(logger, "$tag scan issue: $detail")
    }
}
