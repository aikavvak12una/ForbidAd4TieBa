package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.LzlStyleExperiment
import com.forbidad4tieba.hook.symbol.model.buildHookSymbols
import org.junit.Assert.*
import org.junit.Test

class LzlStyleContractTest {
    @Test fun cacheRestorationRequiresAllFlagsAndRejectsSwappedRolesWithoutExecutingHostCode() {
        val complete = buildHookSymbols {
            LzlStyleContract.descriptors.forEach { (role, key) -> this[key] = role.methodName }
        }
        val loader = javaClass.classLoader!!
        assertTrue(LzlStyleContract.isCacheValid(complete, loader))
        assertNotNull(LzlStyleContract.resolve(loader, complete))
        assertTrue(LzlStyleContract.capabilities(complete).getValue(HookFeatureKey.LZL_STYLE).isSupported())
        val partial = buildHookSymbols {
            this[LzlStyleContract.descriptors.getValue(LzlStyleExperiment.C)] = LzlStyleExperiment.C.methodName
        }
        assertTrue(LzlStyleContract.isCacheValid(partial, loader))
        assertNull(LzlStyleContract.resolve(loader, partial))
        assertFalse(LzlStyleContract.capabilities(partial).getValue(HookFeatureKey.LZL_STYLE).isSupported())
        val swapped = buildHookSymbols {
            LzlStyleContract.descriptors.forEach { (role, key) -> this[key] = role.methodName }
            this[LzlStyleContract.descriptors.getValue(LzlStyleExperiment.C)] = LzlStyleExperiment.D.methodName
        }
        assertFalse(LzlStyleContract.isCacheValid(swapped, loader))
        assertNull(LzlStyleContract.resolve(loader, swapped))
    }
}
