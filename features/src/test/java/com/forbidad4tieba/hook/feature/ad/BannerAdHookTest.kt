package com.forbidad4tieba.hook.feature.ad

import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.symbol.model.BannerAdSymbols
import com.forbidad4tieba.hook.testing.setTestSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BannerAdHookTest {
    private val conversion = Converter::class.java.getDeclaredMethod("convert", Layout::class.java)
    private val targets = BannerAdSymbols(
        conversionMethod = conversion,
        layoutField = Layout::class.java.getField("layout"),
        bannerCardField = Layout::class.java.getField("banner_card"),
        componentsField = BannerCard::class.java.getField("components"),
        componentField = Component::class.java.getField("component"),
        feedBannerField = Component::class.java.getField("feed_banner"),
        logParamField = BannerCard::class.java.getField("log_param"),
        logKeyField = LogParam::class.java.getField("key"),
        logValueField = LogParam::class.java.getField("value"),
    )

    @Test
    fun exactPopulatedMarkerIsRequiredAndNullPayloadsFailOpen() {
        val marker = LogParam("card_type", "homeBanner")
        val valid = homeBanner()
        assertTrue(BannerAdHook.shouldBlock(valid, targets))
        listOf(
            Layout("feed_card", valid.banner_card),
            Layout("banner_card", BannerCard(listOf(Component("feed_banner", null)), listOf(marker))),
            Layout("banner_card", BannerCard(listOf(Component("feed_banner", Any())), listOf(marker, LogParam("card_type", "ordinaryBanner")))),
            Layout("banner_card", BannerCard(listOf(Component("feed_banner", Any())), listOf(LogParam("card_type", "homebanner")))),
        ).forEach { assertFalse(BannerAdHook.shouldBlock(it, targets)) }
    }

    @Test
    fun closedCallbackDoesNotReadArgumentsAndReleasedCallbackFailsOpen() = withAdRuntime(BannerAdHook) { api ->
        setEnabled(true)
        BannerAdHook.hook(targets)
        val callback = api.callbacks.getValue(conversion)
        assertNull(callback.call(listOf(homeBanner())) { "host" })

        setEnabled(false)
        assertSame("host", callback.call(null) { "host" })
        releaseAdHooks(BannerAdHook)
        setEnabled(true)
        assertSame("host", callback.call(null) { "host" })
    }

    private fun homeBanner() = Layout(
        "banner_card",
        BannerCard(
            listOf(Component("feed_banner", Any())),
            listOf(LogParam("card_type", "homeBanner")),
        ),
    )

    private fun setEnabled(value: Boolean) {
        setTestSettings(SettingsSnapshot.bootstrap().copy(isFeedAdBlockEnabled = value))
    }

    class Layout(@JvmField val layout: String?, @JvmField val banner_card: BannerCard?)
    class BannerCard(@JvmField val components: List<Any?>?, @JvmField val log_param: List<Any?>?)
    class Component(@JvmField val component: String?, @JvmField val feed_banner: Any?)
    class LogParam(@JvmField val key: String?, @JvmField val value: String?)
    class Converter {
        companion object {
            @JvmStatic fun convert(layout: Layout): Any? = null
        }
    }
}
