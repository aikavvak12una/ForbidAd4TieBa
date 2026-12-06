package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.buildHookSymbols
import org.junit.Assert.*
import org.junit.Test

class FeedTargetRestorationTest {
    @Test fun missingHomeScopeDisablesCustomRulesWithoutChangingTheAdCapability() {
        val symbols = buildHookSymbols {
            this[FeedContract.feedTemplateKeyMethod] = "key"
            this[FeedContract.feedTemplatePayloadMethod] = "payload"
            this[FeedContract.feedTemplateLoadMoreMethod] = "append"
            this[FeedContract.feedCardDataListField] = "items"
            this[FeedContract.feedCardBindMethodSpec] = "bind"
        }
        val custom = FeedContract.capabilities(symbols).getValue(HookFeatureKey.ENABLE_CUSTOM_POST_FILTER)
        assertEquals(HookFeatureState.DISABLED, custom.state)
        assertEquals(listOf(FeedContract.feedCustomPostAdapterClass.cacheKey), custom.missingCritical)
        assertTrue(FeedContract.templateAdapterCapability(symbols).isSupported())
    }

    @Test fun cachedScopeCannotBeReplacedWithAnUnrelatedClass() {
        val symbols = buildHookSymbols { this[FeedContract.feedCustomPostAdapterClass] = "java.lang.String" }
        assertNull(FeedTargetRestoration.customPostAdapter(javaClass.classLoader, "java.lang.String"))
        assertFalse(FeedContract.isCacheValid(symbols, javaClass.classLoader))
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
}
