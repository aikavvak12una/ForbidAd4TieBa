package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.symbol.model.buildHookSymbols
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.scan.PbDoubleClickLikeSymbolScanner
import com.forbidad4tieba.hook.symbol.status.HookPointState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PbDoubleClickLikeContractTest {
    private class RestorableTarget {
        @Suppress("unused")
        fun nativeDoubleClick(x: Int, y: Int, confirmed: Boolean) = Unit

        @Suppress("unused")
        fun pageBrowserImageDoubleClick(view: android.view.View, event: android.view.MotionEvent): Boolean = true
    }

    @Test
    fun negativeCacheWithoutAnyTargetsRemainsValid() {
        val symbols = buildHookSymbols {}

        assertTrue(PbDoubleClickLikeContract.isCacheValid(symbols, javaClass.classLoader!!))
        assertNull(PbDoubleClickLikeContract.resolvePbDoubleClickLikeSymbols(javaClass.classLoader!!, symbols))
    }

    @Test
    fun oneUnrestorableDescriptorInvalidatesTheWholeFeatureCache() {
        val owner = RestorableTarget::class.java.name
        val symbols = buildHookSymbols {
            this[PbDoubleClickLikeContract.pbDoubleClickNativeMethods] =
                listOf(PbDoubleClickLikeSymbolScanner.encode(owner, "nativeDoubleClick"))
            this[PbDoubleClickLikeContract.pbDoubleClickLegacyMethods] =
                listOf(PbDoubleClickLikeSymbolScanner.encode(owner, "missingMethod"))
        }

        assertFalse(PbDoubleClickLikeContract.isCacheValid(symbols, javaClass.classLoader!!))
        assertNull(PbDoubleClickLikeContract.resolvePbDoubleClickLikeSymbols(javaClass.classLoader!!, symbols))
    }

    @Test
    fun orphanListenerInvalidatesCacheInsteadOfRestoringAnUnscopedHook() {
        val symbols = buildHookSymbols {
            this[PbDoubleClickLikeContract.pbDoubleClickWebListenerClass] = RestorableTarget::class.java.name
        }

        assertFalse(PbDoubleClickLikeContract.isCacheValid(symbols, javaClass.classLoader!!))
    }

    @Test
    fun pageFinishedAloneDoesNotCoverPreloadedDocuments() {
        val symbols = buildHookSymbols {
            this[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedClass] = "webView"
            this[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedMethod] = "pageFinished"
        }

        val status = PbDoubleClickLikeContract.capabilities(symbols)
            .getValue(HookFeatureKey.DISABLE_PB_DOUBLE_CLICK_LIKE)
        assertEquals(HookFeatureState.PARTIAL, status.state)
        assertTrue("webListenerBinding" in status.missingOptional)
    }

    @Test
    fun partialPageBrowserCoverageDoesNotReportFullCapability() {
        val symbols = buildHookSymbols {
            this[PbDoubleClickLikeContract.pbDoubleClickNativeMethods] = listOf("native#doubleClick")
            this[PbDoubleClickLikeContract.pbDoubleClickLegacyMethods] = listOf("legacy#doubleClick")
            this[PbDoubleClickLikeContract.pbDoubleClickPageBrowserMethods] = listOf("pageBrowser#onDoubleTap")
            this[PbDoubleClickLikeContract.pbDoubleClickPageBrowserImageMethods] = listOf(
                PbDoubleClickLikeSymbolScanner.encode(
                    "${StableTiebaHookPoints.PB_COMMENT_FLOOR_CONTENT_VIEW_CLASS}\$c",
                    "c",
                ),
            )
            this[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedClass] = "webView"
            this[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedMethod] = "pageFinished"
            this[PbDoubleClickLikeContract.pbDoubleClickWebListenerClass] = "listener"
        }

        val status = PbDoubleClickLikeContract.capabilities(symbols)
            .getValue(HookFeatureKey.DISABLE_PB_DOUBLE_CLICK_LIKE)
        assertEquals(HookFeatureState.PARTIAL, status.state)
        assertEquals(listOf("pageBrowserDoubleClickMethods"), status.missingOptional)
    }

    @Test
    fun duplicatePageBrowserOwnersDoNotReportFullCapability() {
        val repeatedOwner = StableTiebaHookPoints.PB_PAGE_BROWSER_DOUBLE_CLICK_OWNERS.first()
        val symbols = buildHookSymbols {
            this[PbDoubleClickLikeContract.pbDoubleClickNativeMethods] = listOf("native#doubleClick")
            this[PbDoubleClickLikeContract.pbDoubleClickLegacyMethods] = listOf("legacy#doubleClick")
            this[PbDoubleClickLikeContract.pbDoubleClickPageBrowserMethods] =
                List(StableTiebaHookPoints.PB_PAGE_BROWSER_DOUBLE_CLICK_OWNERS.size) { index ->
                    PbDoubleClickLikeSymbolScanner.encode("$repeatedOwner\$inner$index", "onDoubleTap")
                }
            this[PbDoubleClickLikeContract.pbDoubleClickPageBrowserImageMethods] = listOf(
                PbDoubleClickLikeSymbolScanner.encode(
                    "${StableTiebaHookPoints.PB_COMMENT_FLOOR_CONTENT_VIEW_CLASS}\$c",
                    "c",
                ),
            )
            this[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedClass] = "webView"
            this[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedMethod] = "pageFinished"
            this[PbDoubleClickLikeContract.pbDoubleClickWebListenerClass] = "listener"
        }

        val status = PbDoubleClickLikeContract.capabilities(symbols)
            .getValue(HookFeatureKey.DISABLE_PB_DOUBLE_CLICK_LIKE)
        assertEquals(HookFeatureState.PARTIAL, status.state)
        assertEquals(listOf("pageBrowserDoubleClickMethods"), status.missingOptional)
    }

    @Test
    fun innerListenerClassesForAllPageBrowserOwnersReportFullCapabilityAndHealthyPoints() {
        val pageBrowserInnerMethods = listOf(
            PbDoubleClickLikeSymbolScanner.encode(
                "${StableTiebaHookPoints.PB_COMMENT_FLOOR_VIEW_CLASS}\$gestureDetector\$2\$a",
                "onDoubleTap",
            ),
            PbDoubleClickLikeSymbolScanner.encode(
                "${StableTiebaHookPoints.PB_COMMENT_FLOOR_CONTENT_VIEW_CLASS}\$gestureDetector\$2\$a",
                "onDoubleTap",
            ),
            PbDoubleClickLikeSymbolScanner.encode(
                "${StableTiebaHookPoints.PB_COMMENT_FLOOR_SUB_FULL_VIEW_CLASS}\$b",
                "onDoubleTap",
            ),
        )
        val pageBrowserImageMethods = listOf(
            PbDoubleClickLikeSymbolScanner.encode(
                "${StableTiebaHookPoints.PB_COMMENT_FLOOR_CONTENT_VIEW_CLASS}\$c",
                "c",
            ),
        )
        val symbols = buildHookSymbols {
            this[PbDoubleClickLikeContract.pbDoubleClickNativeMethods] = listOf("native#doubleClick")
            this[PbDoubleClickLikeContract.pbDoubleClickLegacyMethods] = listOf("legacy#doubleClick")
            this[PbDoubleClickLikeContract.pbDoubleClickPageBrowserMethods] = pageBrowserInnerMethods
            this[PbDoubleClickLikeContract.pbDoubleClickPageBrowserImageMethods] = pageBrowserImageMethods
            this[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedClass] = "webView"
            this[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedMethod] = "pageFinished"
            this[PbDoubleClickLikeContract.pbDoubleClickWebListenerClass] = "listener"
        }

        val status = PbDoubleClickLikeContract.capabilities(symbols)
            .getValue(HookFeatureKey.DISABLE_PB_DOUBLE_CLICK_LIKE)
        assertEquals(HookFeatureState.FULL, status.state)
        assertTrue(status.missingOptional.isEmpty())
        assertTrue(status.missingCritical.isEmpty())
        assertTrue(PbDoubleClickLikeContract.points(symbols).all { it.state == HookPointState.FOUND })
    }

    @Test
    fun prefixCollisionClassDoesNotSatisfyPageBrowserCoverage() {
        val symbols = buildHookSymbols {
            this[PbDoubleClickLikeContract.pbDoubleClickNativeMethods] = listOf("native#doubleClick")
            this[PbDoubleClickLikeContract.pbDoubleClickLegacyMethods] = listOf("legacy#doubleClick")
            this[PbDoubleClickLikeContract.pbDoubleClickPageBrowserMethods] = listOf(
                PbDoubleClickLikeSymbolScanner.encode(
                    "${StableTiebaHookPoints.PB_COMMENT_FLOOR_VIEW_CLASS}Extra\$a",
                    "onDoubleTap",
                ),
                PbDoubleClickLikeSymbolScanner.encode(
                    "${StableTiebaHookPoints.PB_COMMENT_FLOOR_CONTENT_VIEW_CLASS}\$gestureDetector\$2\$a",
                    "onDoubleTap",
                ),
                PbDoubleClickLikeSymbolScanner.encode(
                    "${StableTiebaHookPoints.PB_COMMENT_FLOOR_SUB_FULL_VIEW_CLASS}\$b",
                    "onDoubleTap",
                ),
            )
            this[PbDoubleClickLikeContract.pbDoubleClickPageBrowserImageMethods] = listOf(
                PbDoubleClickLikeSymbolScanner.encode(
                    "${StableTiebaHookPoints.PB_COMMENT_FLOOR_CONTENT_VIEW_CLASS}Extra\$c",
                    "c",
                ),
            )
            this[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedClass] = "webView"
            this[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedMethod] = "pageFinished"
            this[PbDoubleClickLikeContract.pbDoubleClickWebListenerClass] = "listener"
        }

        val status = PbDoubleClickLikeContract.capabilities(symbols)
            .getValue(HookFeatureKey.DISABLE_PB_DOUBLE_CLICK_LIKE)
        assertEquals(HookFeatureState.PARTIAL, status.state)
        assertEquals(
            listOf("pageBrowserDoubleClickMethods", "pageBrowserImageDoubleClickMethods"),
            status.missingOptional,
        )
    }

    @Test
    fun pageBrowserImageDescriptorRestoresWhenSignatureMatches() {
        val owner = RestorableTarget::class.java.name
        val symbols = buildHookSymbols {
            this[PbDoubleClickLikeContract.pbDoubleClickPageBrowserImageMethods] =
                listOf(PbDoubleClickLikeSymbolScanner.encode(owner, "pageBrowserImageDoubleClick"))
        }

        assertTrue(PbDoubleClickLikeContract.isCacheValid(symbols, javaClass.classLoader!!))
        val resolved = PbDoubleClickLikeContract.resolvePbDoubleClickLikeSymbols(javaClass.classLoader!!, symbols)
        assertEquals(1, resolved?.pageBrowserImageDoubleClickMethods?.size)
        assertEquals("pageBrowserImageDoubleClick", resolved?.pageBrowserImageDoubleClickMethods?.single()?.name)
    }
}
