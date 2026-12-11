package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.buildHookSymbols
import com.forbidad4tieba.hook.symbol.scan.LzlFontScaleSymbolScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LzlFontScaleContractTest {
    @Test
    fun capabilitiesDistinguishFullPartialAndDisabledAndRoundTripJson() {
        val full = buildHookSymbols {
            this[LzlFontScaleContract.tbConfigClass] = LzlFontScaleSymbolScanner.TB_CONFIG_CLASS
            this[LzlFontScaleContract.fullViewBindMethod] = "bindFull"
            this[LzlFontScaleContract.oldViewBindMethod] = "bindOld"
            this[LzlFontScaleContract.subUseCaseOldSizeMethod] = "oldSize"
            this[LzlFontScaleContract.subUseCaseNewSizeMethod] = "newSize"
            this[LzlFontScaleContract.subPbItemHolderClass] = "com.example.Holder"
        }
        val fullStatus = LzlFontScaleContract.capabilities(full).getValue(HookFeatureKey.LZL_FONT_SCALE)
        assertEquals(HookFeatureState.FULL, fullStatus.state)
        assertTrue(fullStatus.isSupported())

        val roundTripped = HookSymbols.fromJson(full.toJson())
        assertNotNull(roundTripped)
        assertEquals("bindFull", roundTripped!![LzlFontScaleContract.fullViewBindMethod])
        assertEquals("com.example.Holder", roundTripped[LzlFontScaleContract.subPbItemHolderClass])

        val partial = buildHookSymbols {
            this[LzlFontScaleContract.tbConfigClass] = LzlFontScaleSymbolScanner.TB_CONFIG_CLASS
            this[LzlFontScaleContract.fullViewBindMethod] = "bindFull"
            this[LzlFontScaleContract.oldViewBindMethod] = "bindOld"
            this[LzlFontScaleContract.subUseCaseOldSizeMethod] = "oldSize"
            this[LzlFontScaleContract.subUseCaseNewSizeMethod] = "newSize"
        }
        val partialStatus = LzlFontScaleContract.capabilities(partial).getValue(HookFeatureKey.LZL_FONT_SCALE)
        assertEquals(HookFeatureState.PARTIAL, partialStatus.state)
        assertTrue(partialStatus.isSupported())

        val missingRequired = buildHookSymbols {
            this[LzlFontScaleContract.tbConfigClass] = LzlFontScaleSymbolScanner.TB_CONFIG_CLASS
            this[LzlFontScaleContract.fullViewBindMethod] = "bindFull"
        }
        val disabledStatus = LzlFontScaleContract.capabilities(missingRequired).getValue(HookFeatureKey.LZL_FONT_SCALE)
        assertEquals(HookFeatureState.DISABLED, disabledStatus.state)
        assertFalse(disabledStatus.isSupported())
    }
}
