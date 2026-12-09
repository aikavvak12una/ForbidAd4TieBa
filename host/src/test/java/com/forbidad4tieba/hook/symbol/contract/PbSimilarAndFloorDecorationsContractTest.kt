package com.forbidad4tieba.hook.symbol.contract

import android.app.Activity
import android.content.Context
import com.forbidad4tieba.hook.symbol.model.CompiledHostFixture
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.buildHookSymbols
import com.forbidad4tieba.hook.symbol.scan.PbFloorDecorationsSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.PbSimilarRecommendSymbolScanner
import com.forbidad4tieba.hook.symbol.status.HookPointState
import com.forbidad4tieba.hook.symbol.textSymbols
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("UNUSED_PARAMETER")
class PbSimilarAndFloorDecorationsContractTest {
    private val loader = javaClass.classLoader!!

    @Test
    fun similarRecommendContractRoundTripsValidatesAndFailsClosed() {
        val empty = buildHookSymbols {}
        assertTrue(PbSimilarRecommendContract.isCacheValid(empty, loader))
        assertNull(PbSimilarRecommendContract.resolve(loader, empty))
        assertEquals(
            HookFeatureState.DISABLED,
            PbSimilarRecommendContract.capabilities(empty).getValue(HookFeatureKey.FILTER_PB_SIMILAR_RECOMMEND).state,
        )
        assertEquals(HookPointState.MISSING, PbSimilarRecommendContract.points(empty).single().state)

        val valid = buildHookSymbols {
            this[PbSimilarRecommendContract.insert] = "${SimilarFixture::class.java.name}#insertSimilar"
        }
        assertEquals(valid, HookSymbols.fromJson(valid.toJson()))
        assertTrue(PbSimilarRecommendContract.isCacheValid(valid, loader))
        assertEquals("insertSimilar", PbSimilarRecommendContract.resolve(loader, valid)?.name)
        assertEquals(
            HookFeatureState.FULL,
            PbSimilarRecommendContract.capabilities(valid).getValue(HookFeatureKey.FILTER_PB_SIMILAR_RECOMMEND).state,
        )
        assertEquals(HookPointState.FOUND, PbSimilarRecommendContract.points(valid).single().state)

        val wrongShape = buildHookSymbols {
            this[PbSimilarRecommendContract.insert] = "${SimilarFixture::class.java.name}#wrongReturn"
        }
        assertFalse(PbSimilarRecommendContract.isCacheValid(wrongShape, loader))
        assertNull(PbSimilarRecommendContract.resolve(loader, wrongShape))
        assertFalse(PbSimilarRecommendContract.isCacheValid(textSymbols(listOf("pbSimilarRecommendInsert")), loader))
    }

    @Test
    fun floorDecorationsContractSupportsPartialCapabilitiesAndRejectsMalformedCache() {
        val empty = buildHookSymbols {}
        assertTrue(PbFloorDecorationsContract.isCacheValid(empty, loader))
        assertNull(PbFloorDecorationsContract.resolve(loader, empty))
        assertEquals(
            HookFeatureState.DISABLED,
            PbFloorDecorationsContract.capabilities(empty).getValue(HookFeatureKey.DISABLE_PB_FLOOR_DECORATIONS).state,
        )

        val partial = buildHookSymbols {
            this[PbFloorDecorationsContract.pendantDynamic] = "${FloorFixture::class.java.name}#loadDynamic"
            this[PbFloorDecorationsContract.liveRingLottie] = "${FloorFixture::class.java.name}#toggleLive"
            this[PbFloorDecorationsContract.customHeadInit] = "${FloorFixture::class.java.name}#initHead"
        }
        assertEquals(partial, HookSymbols.fromJson(partial.toJson()))
        assertFalse(PbFloorDecorationsContract.isCacheValid(partial, loader))
        assertNull(PbFloorDecorationsContract.resolve(loader, partial))
        assertEquals(
            HookFeatureState.PARTIAL,
            PbFloorDecorationsContract.capabilities(partial).getValue(HookFeatureKey.DISABLE_PB_FLOOR_DECORATIONS).state,
        )
        val allKeys = listOf(
            "pbFloorPendantDispatch", "pbFloorPendantDynamic", "pbFloorPendantStatic", "pbFloorPendantLayer",
            "pbFloorLiveRingLottie", "pbFloorCustomHeadInit", "pbFloorThemeBubbleV2", "pbFloorCommentBubble", "pbFloorThreadSkin",
        )
        val fullSymbols = textSymbols(allKeys)
        CompiledHostFixture.compile(mapOf("com/baidu/tieba/pb/pb/main/PbActivity.java" to
            "package com.baidu.tieba.pb.pb.main; public class PbActivity extends android.app.Activity {}"),
            loader, dependencies = listOf(Activity::class.java)).use { pages ->
            assertTrue(PbFloorDecorationsContract.isCacheValid(partial, pages))
            val targets = requireNotNull(PbFloorDecorationsContract.resolve(pages, partial))
            assertEquals("loadDynamic", targets.pendantDynamic?.name)
            assertEquals("toggleLive", targets.liveRingLottie?.name)
            assertEquals("initHead", targets.customHeadInit?.name)
            assertNull(targets.pendantDispatch)
            val getterOnly = buildHookSymbols { this[PbFloorDecorationsContract.themeBubbleV2] = "${FloorFixture::class.java.name}#getBubbleV2" }
            assertTrue(PbFloorDecorationsContract.isCacheValid(getterOnly, pages))
            assertNull(PbFloorDecorationsContract.resolve(pages, getterOnly))
            assertEquals(HookFeatureState.DISABLED, PbFloorDecorationsContract.capabilities(getterOnly).getValue(HookFeatureKey.DISABLE_PB_FLOOR_DECORATIONS).state)
            assertFalse(PbFloorDecorationsContract.isCacheValid(fullSymbols, pages))
            for (key in allKeys) {
                assertFalse(key, PbFloorDecorationsContract.isCacheValid(textSymbols(listOf(key)), pages))
            }
        }

        assertEquals(
            HookFeatureState.FULL,
            PbFloorDecorationsContract.capabilities(fullSymbols).getValue(HookFeatureKey.DISABLE_PB_FLOOR_DECORATIONS).state,
        )
        assertEquals(
            listOf(HookFeatureKey.DISABLE_PB_FLOOR_DECORATIONS),
            SymbolContracts.featuresForPoint("PbFloorDecorations.LiveRingLottie"),
        )
        assertEquals(
            listOf(HookFeatureKey.DISABLE_PB_FLOOR_DECORATIONS),
            SymbolContracts.featuresForPoint("PbFloorDecorations.CommentFloorBubble"),
        )
        assertEquals(
            listOf(HookFeatureKey.FILTER_PB_SIMILAR_RECOMMEND),
            SymbolContracts.featuresForPoint("PbSimilarRecommend.Insert"),
        )
    }

    @Test
    fun scannerShapePredicatesRequireExactSemantics() {
        assertTrue(
            PbSimilarRecommendSymbolScanner.isShape(
                java.lang.reflect.Modifier.PUBLIC or java.lang.reflect.Modifier.STATIC,
                "int",
                listOf("com.example.Data", "java.util.ArrayList", "int", "com.example.Frag"),
            ),
        )
        assertFalse(
            PbSimilarRecommendSymbolScanner.isShape(
                java.lang.reflect.Modifier.PUBLIC,
                "int",
                listOf("com.example.Data", "java.util.ArrayList", "int", "com.example.Frag"),
            ),
        )
        assertTrue(
            PbFloorDecorationsSymbolScanner.isPendantDispatchShape(
                java.lang.reflect.Modifier.PUBLIC or java.lang.reflect.Modifier.STATIC,
                "void",
                listOf(
                    "com.baidu.tbadk.core.view.HeadImageView",
                    "com.baidu.tbadk.core.view.HeadPendantView",
                    "com.baidu.tbadk.core.data.MetaData",
                    "java.lang.String",
                ),
            ),
        )
        assertFalse(
            PbFloorDecorationsSymbolScanner.isPendantDispatchShape(
                java.lang.reflect.Modifier.PUBLIC or java.lang.reflect.Modifier.STATIC,
                "void",
                listOf("java.lang.Object", "java.lang.Object", "java.lang.Object"),
            ),
        )
    }

    class SimilarFixture {
        companion object {
            @JvmStatic
            fun insertSimilar(data: Any, list: ArrayList<Any>, index: Int, frag: Any): Int = index + 1

            @JvmStatic
            fun wrongReturn(data: Any, list: ArrayList<Any>, index: Int, frag: Any): Unit = Unit
        }
    }

    class FloorFixture {
        fun getBubbleV2(): Any? = null
        fun loadDynamic(url: String?) = Unit
        fun toggleLive(active: Boolean) = Unit
        fun initHead(context: Context) = Unit
    }
}
