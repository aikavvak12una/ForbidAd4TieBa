package com.forbidad4tieba.hook.symbol.contract

import android.content.Context
import android.os.Bundle
import com.forbidad4tieba.hook.symbol.model.*
import com.forbidad4tieba.hook.symbol.scan.SwanPreloadSymbolScanner
import org.junit.Assert.*
import org.junit.Test

class BackgroundPreloadContractTest {
    private val loader = javaClass.classLoader!!
    private fun yy(names: List<String> = YyBackgroundTarget.entries.map { it.name }, ready: String? = "renamedReadiness") = buildHookSymbols {
        this[YyBackgroundContract.targets] = names
        this[YyBackgroundContract.readiness] = ready
    }

    @Test fun yyRoundTripRestoresRenamedPrivateReadinessWithoutInitializingTheHost() {
        val original = yy()
        val copy = requireNotNull(HookSymbols.fromJson(original.toJson()))
        val targets = requireNotNull(YyBackgroundContract.resolve(loader, copy))
        assertEquals("renamedReadiness", targets.readiness.name)
        assertEquals(YyBackgroundTarget.entries.toSet(), targets.members.keys)
        assertTrue(YyBackgroundContract.isCacheValid(copy, loader))
        assertEquals(HookFeatureState.FULL, YyBackgroundContract.capabilities(copy).getValue(HookFeatureKey.DISABLE_YY_BACKGROUND).state)
        for (missing in YyBackgroundTarget.entries) {
            val partial = yy(YyBackgroundTarget.entries.filter { it != missing }.map { it.name })
            assertNull(YyBackgroundContract.resolve(loader, partial))
            assertTrue(YyBackgroundContract.isCacheValid(partial, loader))
            assertEquals(HookFeatureState.DISABLED, YyBackgroundContract.capabilities(partial).getValue(HookFeatureKey.DISABLE_YY_BACKGROUND).state)
        }
        assertNull(YyBackgroundContract.resolve(loader, yy(ready = null)))
        assertFalse(YyBackgroundContract.isCacheValid(yy(ready = "missing"), loader))
        assertFalse(YyBackgroundContract.isCacheValid(yy(listOf("CONSTRUCTOR", "CONSTRUCTOR")), loader))
        assertFalse(YyBackgroundContract.isCacheValid(yy(listOf("UNKNOWN")), loader))
    }

    @Test fun swanRestoresOnlyExactCachedSignaturesAndKeepsMissingEvidence() {
        val owner = SwanFixture::class.java.name
        val symbols = buildHookSymbols {
            this[SwanPreloadContract.dispatch] = "$owner#renamedDispatch"
            this[SwanPreloadContract.schedule] = "$owner#renamedSchedule"
        }
        val copy = requireNotNull(HookSymbols.fromJson(symbols.toJson()))
        assertEquals(listOf("renamedDispatch", "renamedSchedule"), SwanPreloadContract.resolve(loader, copy)!!.map { it.name })
        assertTrue(SwanPreloadContract.isCacheValid(copy, loader))
        for (field in listOf(SwanPreloadContract.dispatch, SwanPreloadContract.schedule)) {
            val missing = buildHookSymbols {
                this[SwanPreloadContract.dispatch] = if (field == SwanPreloadContract.dispatch) null else "$owner#renamedDispatch"
                this[SwanPreloadContract.schedule] = if (field == SwanPreloadContract.schedule) null else "$owner#renamedSchedule"
            }
            assertNull(SwanPreloadContract.resolve(loader, missing))
            assertTrue(SwanPreloadContract.isCacheValid(missing, loader))
        }
        assertThrows(IllegalStateException::class.java) { SwanPreloadSymbolScanner.restore(loader, "$owner#wrongReturn", false) }
        assertThrows(IllegalStateException::class.java) { SwanPreloadSymbolScanner.restore(loader, "$owner#instanceDispatch", false) }
        val crossedOwners = buildHookSymbols {
            this[SwanPreloadContract.dispatch] = "$owner#renamedDispatch"
            this[SwanPreloadContract.schedule] = "${OtherSwanFixture::class.java.name}#schedule"
        }
        assertFalse(SwanPreloadContract.isCacheValid(crossedOwners, loader))
        assertNull(SwanPreloadContract.resolve(loader, crossedOwners))
    }

    @Test fun swanStartupTaskResolvesExactInstanceVoidExecuteAndFailsClosedOtherwise() {
        val valid = requireNotNull(SwanPreloadContract.resolveStartupTask(loader, ValidStartupTaskFixture::class.java.name))
        assertEquals("execute", valid.name)
        assertNull(SwanPreloadContract.resolveStartupTask(loader, "com.example.MissingInitSwanAppTask"))
        assertNull(SwanPreloadContract.resolveStartupTask(loader, StaticStartupTaskFixture::class.java.name))
        assertNull(SwanPreloadContract.resolveStartupTask(loader, NonVoidStartupTaskFixture::class.java.name))
        assertNull(SwanPreloadContract.resolveStartupTask(loader, AbstractStartupTaskFixture::class.java.name))
    }

    @Test fun smallAppPreloadRestoresBasePoolFillWithCommonReceiverAndRejectsEnableGates() {
        val baseName = BasePreloadHelperFixture::class.java.name
        val commonName = CommonPreloadHelperFixture::class.java.name
        val symbols = buildHookSymbols {
            this[SmallAppPreloadContract.commonPoolFill] = "$baseName#renamedFill"
        }
        val copy = requireNotNull(HookSymbols.fromJson(symbols.toJson()))
        val resolved = requireNotNull(SmallAppPreloadContract.resolve(loader, copy, baseName, commonName))
        assertEquals(BasePreloadHelperFixture::class.java.getDeclaredMethod("renamedFill"), resolved.fillPool)
        assertEquals(CommonPreloadHelperFixture::class.java, resolved.commonHelperClass)
        assertTrue(SmallAppPreloadContract.isCacheValid(copy, loader, baseName, commonName))
        assertEquals(
            HookFeatureState.FULL,
            SmallAppPreloadContract.capabilities(copy).getValue(HookFeatureKey.DISABLE_SMALL_APP_PRELOAD).state,
        )

        val empty = buildHookSymbols {}
        assertNull(SmallAppPreloadContract.resolve(loader, empty, baseName, commonName))
        assertTrue(SmallAppPreloadContract.isCacheValid(empty, loader, baseName, commonName))
        assertEquals(
            HookFeatureState.DISABLED,
            SmallAppPreloadContract.capabilities(empty).getValue(HookFeatureKey.DISABLE_SMALL_APP_PRELOAD).state,
        )

        for (descriptor in listOf("$commonName#renamedEnable", "$baseName#renamedEnable", "$baseName#wrongReturn")) {
            val invalid = buildHookSymbols { this[SmallAppPreloadContract.commonPoolFill] = descriptor }
            assertNull(SmallAppPreloadContract.resolve(loader, invalid, baseName, commonName))
            assertFalse(SmallAppPreloadContract.isCacheValid(invalid, loader, baseName, commonName))
        }
        val unrelated = String::class.java.name
        assertNull(SmallAppPreloadContract.resolve(loader, copy, baseName, unrelated))
        assertFalse(SmallAppPreloadContract.isCacheValid(copy, loader, baseName, unrelated))
    }

    abstract class BasePreloadHelperFixture {
        abstract fun renamedEnable(): Boolean
        fun renamedFill(): Boolean = true
        fun wrongReturn() = Unit
    }

    class CommonPreloadHelperFixture : BasePreloadHelperFixture() {
        override fun renamedEnable(): Boolean = true
    }

    class ValidStartupTaskFixture {
        fun execute() = Unit
    }

    class StaticStartupTaskFixture {
        companion object {
            @JvmStatic fun execute() = Unit
        }
    }

    class NonVoidStartupTaskFixture {
        fun execute(): Boolean = true
    }

    abstract class AbstractStartupTaskFixture {
        abstract fun execute()
    }

    class SwanFixture {
        fun instanceDispatch(context: Context, bundle: Bundle) = Unit
        companion object {
            @JvmStatic fun renamedDispatch(context: Context, bundle: Bundle) = Unit
            @JvmStatic fun renamedSchedule(context: Context, client: Any, bundle: Bundle) = Unit
            @JvmStatic fun wrongReturn(context: Context, bundle: Bundle) = true
        }
    }

    class OtherSwanFixture {
        companion object {
            @JvmStatic fun schedule(context: Context, client: Any, bundle: Bundle) = Unit
        }
    }
}
