package com.forbidad4tieba.hook.symbol.contract

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import android.widget.TextView
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.buildHookSymbols
import com.forbidad4tieba.hook.symbol.scan.PbScrollPoolSymbolScanner
import com.forbidad4tieba.hook.symbol.status.HookPointState
import com.forbidad4tieba.hook.symbol.textSymbols
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

@Suppress("UNUSED_PARAMETER")
class PbScrollPoolContractTest {
    private val loader = javaClass.classLoader!!

    @Test
    fun contractRoundTripsSupportsPartialCapabilitiesAndFailsClosed() {
        val empty = buildHookSymbols {}
        assertTrue(PbScrollPoolContract.isCacheValid(empty, loader))
        assertNull(PbScrollPoolContract.resolve(loader, empty))
        assertEquals(
            HookFeatureState.DISABLED,
            PbScrollPoolContract.capabilities(empty).getValue(HookFeatureKey.OPTIMIZE_PB_SCROLL_POOL).state,
        )
        assertTrue(PbScrollPoolContract.points(empty).all { it.state == HookPointState.MISSING })

        val textOnly = buildHookSymbols {
            this[PbScrollPoolContract.tbListTextViewSetText] = "${FakeListTextView::class.java.name}#setText"
        }
        assertEquals(textOnly, HookSymbols.fromJson(textOnly.toJson()))
        assertTrue(PbScrollPoolContract.isCacheValid(textOnly, loader))
        assertEquals(
            HookFeatureState.PARTIAL,
            PbScrollPoolContract.capabilities(textOnly).getValue(HookFeatureKey.OPTIMIZE_PB_SCROLL_POOL).state,
        )
        val textTargets = PbScrollPoolContract.resolve(loader, textOnly)
        assertNotNull(textTargets)
        assertEquals("setText", textTargets!!.tbListTextViewSetText?.name)
        assertNull(textTargets.floorPool)

        val incompleteFloorPair = buildHookSymbols {
            this[PbScrollPoolContract.commentFloorInit] = "${FakeCommentFloorView::class.java.name}#<init>"
        }
        assertTrue(PbScrollPoolContract.isCacheValid(incompleteFloorPair, loader))
        assertEquals(
            HookFeatureState.DISABLED,
            PbScrollPoolContract.capabilities(incompleteFloorPair).getValue(HookFeatureKey.OPTIMIZE_PB_SCROLL_POOL).state,
        )
        assertNull(PbScrollPoolContract.resolve(loader, incompleteFloorPair))

        val allKeys = listOf(
            "pbScrollPoolTextViewSetText",
            "pbScrollPoolCommentFloorInit",
            "pbScrollPoolTemplateViewTypeLookup",
        )
        val fullDescriptors = textSymbols(allKeys)
        assertEquals(
            HookFeatureState.FULL,
            PbScrollPoolContract.capabilities(fullDescriptors).getValue(HookFeatureKey.OPTIMIZE_PB_SCROLL_POOL).state,
        )
        assertFalse(PbScrollPoolContract.isCacheValid(fullDescriptors, loader))
        for (key in allKeys) {
            assertFalse(key, PbScrollPoolContract.isCacheValid(textSymbols(listOf(key)), loader))
        }

        val wrongTextView = buildHookSymbols {
            this[PbScrollPoolContract.tbListTextViewSetText] = "${NonTextViewFixture::class.java.name}#setText"
        }
        assertFalse(PbScrollPoolContract.isCacheValid(wrongTextView, loader))
        assertNull(PbScrollPoolContract.resolve(loader, wrongTextView))

        assertEquals(
            listOf(HookFeatureKey.OPTIMIZE_PB_SCROLL_POOL),
            SymbolContracts.featuresForPoint("PbScrollPool.TbListTextViewSetText"),
        )
        assertEquals(
            listOf(HookFeatureKey.OPTIMIZE_PB_SCROLL_POOL),
            SymbolContracts.featuresForPoint("PbScrollPool.TemplateViewTypeLookup"),
        )
    }

    @Test
    fun scannerShapePredicatesAndRestorersValidateExactSignatures() {
        assertTrue(
            PbScrollPoolSymbolScanner.isTextViewSetTextShape(
                Modifier.PUBLIC,
                "void",
                listOf("java.lang.CharSequence", "android.widget.TextView\$BufferType"),
            ),
        )
        assertFalse(
            PbScrollPoolSymbolScanner.isTextViewSetTextShape(
                Modifier.PUBLIC or Modifier.STATIC,
                "void",
                listOf("java.lang.CharSequence", "android.widget.TextView\$BufferType"),
            ),
        )
        assertTrue(
            PbScrollPoolSymbolScanner.isTemplateViewTypeLookupShape(
                Modifier.PUBLIC,
                "int",
                listOf("java.lang.String"),
            ),
        )
        assertFalse(
            PbScrollPoolSymbolScanner.isTemplateViewTypeLookupShape(
                Modifier.PUBLIC,
                "java.lang.Integer",
                listOf("java.lang.String"),
            ),
        )

        val ctor = PbScrollPoolSymbolScanner.restoreCommentFloorInit(
            loader,
            "${FakeCommentFloorView::class.java.name}#<init>",
        )
        assertEquals(2, ctor.parameterTypes.size)
        val lookup = PbScrollPoolSymbolScanner.restoreTemplateViewTypeLookup(
            loader,
            "${FakeTemplateAdapter::class.java.name}#resolveType",
        )
        assertEquals("resolveType", lookup.name)
    }

    class FakeListTextView(context: Context) : TextView(context) {
        override fun setText(text: CharSequence?, type: BufferType?) = Unit
    }

    class NonTextViewFixture {
        fun setText(text: CharSequence?, type: TextView.BufferType?) = Unit
    }

    class FakeCommentFloorView(context: Context, attrs: AttributeSet?) : ViewGroup(context, attrs) {
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) = Unit
    }

    class FakeTemplateAdapter {
        fun resolveType(name: String?): Int = if (name == "floor_user") 1 else -1
    }
}
