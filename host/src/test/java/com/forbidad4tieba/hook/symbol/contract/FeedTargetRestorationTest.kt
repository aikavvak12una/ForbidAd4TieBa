package com.forbidad4tieba.hook.symbol.contract

import android.os.Bundle
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.buildHookSymbols
import com.forbidad4tieba.hook.symbol.scan.ForumTabBundleSymbolScanner
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import org.junit.Assert.*
import org.junit.Test

class FeedTargetRestorationTest {
    @Test fun missingBothScopesDisablesCustomRulesWithoutChangingTheAdCapability() {
        val symbols = buildHookSymbols {
            this[FeedContract.feedTemplateKeyMethod] = "key"
            this[FeedContract.feedTemplatePayloadMethod] = "payload"
            this[FeedContract.feedTemplateLoadMoreMethod] = "append"
            this[FeedContract.feedCardDataListField] = "items"
            this[FeedContract.feedCardBindMethodSpec] = "bind"
        }
        val custom = FeedContract.capabilities(symbols).getValue(HookFeatureKey.ENABLE_CUSTOM_POST_FILTER)
        assertEquals(HookFeatureState.DISABLED, custom.state)
        assertEquals(
            listOf(
                FeedContract.feedCustomPostAdapterClass.cacheKey,
                FeedContract.feedCustomPostForumAdapterClass.cacheKey,
                FeedContract.feedForumTabBundleSpec.cacheKey,
            ),
            custom.missingCritical,
        )
        assertTrue(FeedContract.templateAdapterCapability(symbols).isSupported())
    }

    @Test fun forumTabBundleChainRequiresUniqueInterfaceFieldAndBundleSlot() {
        val loader = javaClass.classLoader!!
        val validSpec = "listener|${ValidBundleHolder::class.java.name}|args"
        val restored = ForumTabBundleSymbolScanner.restore(ValidTemplateAdapter::class.java, loader, validSpec)
        assertNotNull(restored)
        assertEquals("listener", restored!!.listenerField.name)
        assertEquals(ValidBundleHolder::class.java, restored.holderClass)
        assertEquals("args", restored.bundleField.name)

        for (invalidSpec in listOf(
            null,
            "",
            "missing|${ValidBundleHolder::class.java.name}|args",
            "listener|${UnrelatedBundleHolder::class.java.name}|args",
            "listener|${ValidBundleHolder::class.java.name}|missing",
            "listener|${NonBundleHolder::class.java.name}|args",
            "listener|${DuplicateBundleHolder::class.java.name}|args",
        )) {
            assertNull(invalidSpec.toString(), ForumTabBundleSymbolScanner.restore(ValidTemplateAdapter::class.java, loader, invalidSpec))
        }
        assertNull(ForumTabBundleSymbolScanner.restore(AmbiguousTemplateAdapter::class.java, loader, validSpec))
        assertFalse(FeedContract.isCacheValid(buildHookSymbols { this[FeedContract.feedForumTabBundleSpec] = validSpec }, loader))
    }

    @Test fun cachedScopeCannotBeReplacedWithAnUnrelatedClass() {
        val loader = javaClass.classLoader!!
        val symbols = buildHookSymbols { this[FeedContract.feedCustomPostAdapterClass] = "java.lang.String" }
        assertNull(FeedTargetRestoration.customPostAdapter(loader, "java.lang.String"))
        assertFalse(FeedContract.isCacheValid(symbols, loader))
        val forum = buildHookSymbols { this[FeedContract.feedCustomPostForumAdapterClass] = "java.lang.String" }
        assertFalse(FeedContract.isCacheValid(forum, loader))
        assertNull(FeedTargetRestoration.customPostAdapter(
            loader, StableTiebaHookPoints.HOME_TEMPLATE_ADAPTER_CLASS, StableTiebaHookPoints.FORUM_TEMPLATE_ADAPTER_CLASS,
        ))
        assertNull(FeedTargetRestoration.customPostAdapter(loader, StableTiebaHookPoints.FORUM_TEMPLATE_ADAPTER_CLASS))
    }

    @Test fun payloadRequiresTheCachedInterfaceMemberAndAnObjectReturn() {
        val key = Template::class.java.getMethod("key")
        assertEquals(Template::class.java.getMethod("payload"), FeedTargetRestoration.payload(key, "payload"))
        for (name in listOf(null, "", "missing", "scalar", "key")) assertNull(FeedTargetRestoration.payload(key, name))
    }

    @Test fun fieldsRequireTheExpectedOwnerTypeAndUniqueInstanceSlot() {
        val field = FeedTargetRestoration.instanceField(Child::class.java, "items", List::class.java)!!
        assertEquals(Base::class.java, field.declaringClass)
        assertEquals(listOf("kept"), field.get(Child()))
        assertNull(FeedTargetRestoration.instanceField(Child::class.java, "items", Map::class.java))
        assertNull(FeedTargetRestoration.instanceField(Child::class.java, "missing", List::class.java))
        assertNull(FeedTargetRestoration.instanceField(Shadow::class.java, "items", List::class.java))
        assertNull(FeedTargetRestoration.instanceField(StaticOnly::class.java, "items", List::class.java))
    }

    interface Template { fun key(): String; fun payload(): Any; fun scalar(): Int }
    open class Base { private val items = listOf("kept") }
    class Child : Base()
    class Shadow : Base() { @JvmField val items = emptyList<String>() }
    class StaticOnly { companion object { @JvmField val items = emptyList<String>() } }

    interface ClickListener
    class ValidTemplateAdapter { @JvmField val listener: ClickListener? = null }
    class AmbiguousTemplateAdapter {
        @JvmField val listener: ClickListener? = null
        @JvmField val otherListener: ClickListener? = null
    }
    class ValidBundleHolder(@JvmField val args: Bundle?) : ClickListener
    class UnrelatedBundleHolder(@JvmField val args: Bundle?)
    class NonBundleHolder(@JvmField val args: String?) : ClickListener
    class DuplicateBundleHolder(@JvmField val args: Bundle?, @JvmField val extra: Bundle?) : ClickListener
}
