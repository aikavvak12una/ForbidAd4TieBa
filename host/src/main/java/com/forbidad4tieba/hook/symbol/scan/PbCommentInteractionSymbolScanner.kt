package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.symbol.contract.PbGestureScaleContract
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger

internal object PbCommentInteractionSymbolScanner {
    fun scan(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        scanSubStepInto("PbDisableGestureFontScaleHook", logger, output) { staged ->
            val match = ScanReflection.runRules(
                cl,
                listOf(PbGestureScaleRule()),
                logger,
                "pbGestureScale",
            ) ?: return@scanSubStepInto
            val methods = unpackScanParts(match.methodName, 3)
            staged[PbGestureScaleContract.pbGestureScaleManagerClass] = match.className
            staged[PbGestureScaleContract.pbGestureScaleDispatchMethod] = methods[0]
            staged[PbGestureScaleContract.pbGestureScaleListenerSetterMethod] = methods[1]
            staged[PbGestureScaleContract.pbGestureScaleListenerClass] = match.fieldName.ifBlank { null }
            staged[PbGestureScaleContract.pbGestureScaleListenerOnScaleMethod] = methods[2]
        }
    }
}
