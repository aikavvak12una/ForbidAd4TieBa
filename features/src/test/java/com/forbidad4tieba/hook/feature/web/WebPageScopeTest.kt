package com.forbidad4tieba.hook.feature.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPageScopeTest {
    @Test fun exactPageAcceptsOrdinaryParametersAndCaseDifferences() {
        assertTrue(isWebPageUrl(" https://tieba.baidu.com/MO/Q/Page?loadingSignal=1#content ", "/mo/q/page"))
    }

    @Test fun nestedDestinationsAndPathExtensionsDoNotSelectThePage() {
        val path = "/mo/q/page"
        assertFalse(isWebPageUrl("https://tieba.baidu.com/other?next=$path", path))
        assertFalse(isWebPageUrl("https://tieba.baidu.com/other#$path", path))
        assertFalse(isWebPageUrl("https://tieba.baidu.com${path}Extra", path))
        assertFalse(isWebPageUrl("https://tieba.baidu.com$path/child", path))
    }

    @Test fun scopeRequiresOneExactQueryAssignment() {
        val url = "https://tieba.baidu.com/mo/q/page"
        val marker = "tbhook_from_home_top_tab=1"
        assertTrue(isWebPageUrl("$url?loading=1&$marker&other=2", "/mo/q/page", marker))
        for (suffix in listOf("#$marker", "?next=$marker", "?x_$marker", "?${marker}0", "?$marker&$marker", "?$marker&tbhook_from_home_top_tab=0")) {
            assertFalse(suffix, isWebPageUrl(url + suffix, "/mo/q/page", marker))
        }
    }

    @Test fun explicitRedirectKeepsItsPageWithoutAdmittingOtherSubpaths() {
        val path = "/mo/q/page"
        val redirect = "$path/hybrid"
        assertTrue(isWebPageUrl("https://tieba.baidu.com$redirect?loading=1", path, alternatePath = redirect))
        assertFalse(isWebPageUrl("https://tieba.baidu.com$path/other", path, alternatePath = redirect))
        assertFalse(isWebPageUrl("https://tieba.baidu.com${redirect}Extra", path, alternatePath = redirect))
    }

    @Test fun malformedAndNonWebUrlsDoNotSelectThePage() {
        for (url in listOf(null, "", "/mo/q/page", "https:/mo/q/page", "file:///mo/q/page", "https://tieba.baidu.com/mo/q/page?bad=%xx")) {
            assertFalse(isWebPageUrl(url, "/mo/q/page"))
        }
    }

    @Test fun normalizeWebUrlAndInjectionTrackerDeduplicatePerWebView() {
        assertEquals("https://tieba.baidu.com/mo/q/page", normalizeWebUrl("  HTTPS://Tieba.Baidu.Com/MO/Q/Page  "))
        assertNull(normalizeWebUrl("   "))
        assertNull(normalizeWebUrl(null))

        val tracker = WebViewInjectionTracker<Any>()
        val firstView = Any()
        val secondView = Any()
        assertTrue(tracker.tryMarkLogged(firstView, "u1"))
        assertFalse(tracker.tryMarkLogged(firstView, "u1"))
        assertTrue(tracker.tryMarkLogged(secondView, "u1"))
        assertTrue(tracker.tryMarkLogged(firstView, "u2"))
        tracker.clear(firstView)
        assertTrue(tracker.tryMarkLogged(firstView, "u2"))
    }
}
