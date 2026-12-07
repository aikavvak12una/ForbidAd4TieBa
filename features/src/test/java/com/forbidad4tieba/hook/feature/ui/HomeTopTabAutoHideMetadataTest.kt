package com.forbidad4tieba.hook.feature.ui
import androidx.coordinatorlayout.widget.CoordinatorLayout
import com.google.android.material.appbar.AppBarLayout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
class HomeTopTabAutoHideMetadataTest {
    private val owner = HomeTopTabAutoHideHook
    private val loader = checkNotNull(javaClass.classLoader)
    private val groups = listOf(
        Triple("expandedMethod", owner.expandedCache, AppBarLayout::class.java),
        Triple("totalScrollRangeMethod", owner.totalScrollRangeCache, AppBarLayout::class.java),
        Triple("offsetChangedMethod", owner.offsetChangedCache, AppBarLayout::class.java),
        Triple("offsetMethods", owner.offsetCache, AppBarLayout.Behavior::class.java),
        Triple("dependentDispatchMethod", owner.dependentDispatchCache, CoordinatorLayout::class.java),
        Triple("behaviorMethods", owner.behaviorCache, CoordinatorLayout.LayoutParams::class.java),
        Triple("scrollFlagMethods", owner.scrollFlagCache, AppBarLayout.LayoutParams::class.java),
    )
    @Before fun clear() {
        groups.forEach { (_, cache, _) -> cache.clear() }
    }
    @Test fun installationPreparesEveryLookupBeforeRuntimeUse() {
        owner.prepareFrameworkMethods(loader)
        groups.forEach { (accessor, cache, type) ->
            val prepared = cache.cached(type)
            assertNotNull(accessor, prepared)
            assertSame(accessor, prepared, lookup(accessor, type))
        }
    }
    @Test fun missingFrameworkApisUseTheDedicatedNegativeCache() {
        owner.prepareFrameworkMethods(loader)
        groups.forEach { (accessor, cache, _) ->
            assertNull(lookup(accessor, MissingApis::class.java))
            assertTrue(cache.isMissed(MissingApis::class.java))
            assertNull(lookup(accessor, MissingApis::class.java))
            assertNull(cache.cached(MissingApis::class.java))
        }
    }
    private fun lookup(name: String, type: Class<*>): Any? =
        owner.javaClass.getDeclaredMethod(name, Class::class.java).apply { isAccessible = true }.invoke(owner, type)
    private class MissingApis
}
