package com.forbidad4tieba.hook.symbol.contract

import android.app.Activity
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.scan.PbFloorDecorationsScanResult
import com.forbidad4tieba.hook.symbol.scan.PbFloorDecorationsSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.ScanReflection
import com.forbidad4tieba.hook.symbol.scan.scanSubStep
import com.forbidad4tieba.hook.symbol.status.HookPointStatus
import java.lang.reflect.Method

data class PbFloorDecorationsTargets(
    val pendantDispatch: Pair<Method, Method>? = null,
    val pendantDynamic: Method? = null,
    val pendantStatic: Method? = null,
    val pendantLayer: Method? = null,
    val liveRingLottie: Method? = null,
    val customHeadInit: Method? = null,
    val themeBubbleV2: Method? = null,
    val commentFloorBubble: Method? = null,
    val threadSkin: Method? = null,
    val pbActivityClasses: List<Class<*>> = emptyList(),
) {
    val hasAnyTarget: Boolean
        get() = pbActivityClasses.isNotEmpty() && (pendantDispatch != null ||
            pendantDynamic != null ||
            pendantStatic != null ||
            pendantLayer != null ||
            liveRingLottie != null ||
            customHeadInit != null ||
            commentFloorBubble != null ||
            threadSkin != null)
}

/** Owns PB floor decoration suppression targets (pendants, bubbles, thread skin, live-ring Lottie, software-layer head). */
object PbFloorDecorationsContract : SymbolContract("PbFloorDecorations") {
    val pendantDispatch = text("pbFloorPendantDispatch")
    val pendantDynamic = text("pbFloorPendantDynamic")
    val pendantStatic = text("pbFloorPendantStatic")
    val pendantLayer = text("pbFloorPendantLayer")
    val liveRingLottie = text("pbFloorLiveRingLottie")
    val customHeadInit = text("pbFloorCustomHeadInit")
    val themeBubbleV2 = text("pbFloorThemeBubbleV2")
    val commentFloorBubble = text("pbFloorCommentBubble")
    val threadSkin = text("pbFloorThreadSkin")
    private val scopedBubbleV2 = SymbolDependencies(commentFloorBubble, themeBubbleV2)

    private val PB_ACTIVITY_CLASS_NAMES = listOf(
        StableTiebaHookPoints.PB_ABS_ACTIVITY_CLASS,
        StableTiebaHookPoints.PB_ACTIVITY_CLASS,
        StableTiebaHookPoints.NEW_SUB_PB_ACTIVITY_CLASS,
        StableTiebaHookPoints.PB_COMMENT_FLOAT_ACTIVITY_CLASS,
    )

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) {
        if (pageActivities(scan.cl).isEmpty()) {
            scan.logger?.log("[PbFloorDecorations] No supported post Activity found")
            return
        }
        val result = scan.runScanStep(
            "PbFloorDecorations",
            scan.logger,
            scan.scanErrors,
            PbFloorDecorationsScanResult(),
        ) {
            PbFloorDecorationsSymbolScanner.scan(scan.cl, scan.logger)
        }
        output[pendantDispatch] = result.pendantDispatch
        output[pendantDynamic] = result.pendantDynamic
        output[pendantStatic] = result.pendantStatic
        output[pendantLayer] = result.pendantLayer
        output[liveRingLottie] = result.liveRingLottie
        output[customHeadInit] = result.customHeadInit
        output[themeBubbleV2] = result.themeBubbleV2
        output[commentFloorBubble] = result.commentFloorBubble
        output[threadSkin] = result.threadSkin
    }

    fun resolve(cl: ClassLoader, symbols: HookSymbols): PbFloorDecorationsTargets? {
        val pbActivities = pageActivities(cl)
        if (pbActivities.isEmpty()) return null
        val dispatchPair = symbols[pendantDispatch]?.let { descriptor ->
            scanSubStep("PbFloorDecorations.PendantDispatch.Restore", null, null) {
                val dispatch = PbFloorDecorationsSymbolScanner.restorePendantDispatch(cl, descriptor)
                val getter = PbFloorDecorationsSymbolScanner.restoreMetaDataPendantGetter(cl)
                dispatch to getter
            }
        }
        val dynamic = symbols[pendantDynamic]?.let { descriptor ->
            scanSubStep("PbFloorDecorations.PendantDynamic.Restore", null, null) {
                PbFloorDecorationsSymbolScanner.restoreInstanceSingleParam(cl, descriptor, "java.lang.String")
            }
        }
        val staticLoader = symbols[pendantStatic]?.let { descriptor ->
            scanSubStep("PbFloorDecorations.PendantStatic.Restore", null, null) {
                PbFloorDecorationsSymbolScanner.restoreInstanceSingleParam(cl, descriptor, "java.lang.String")
            }
        }
        val layer = symbols[pendantLayer]?.let { descriptor ->
            scanSubStep("PbFloorDecorations.PendantLayer.Restore", null, null) {
                PbFloorDecorationsSymbolScanner.restoreInstanceSingleParam(cl, descriptor, "java.util.List")
            }
        }
        val liveRing = symbols[liveRingLottie]?.let { descriptor ->
            scanSubStep("PbFloorDecorations.LiveRingLottie.Restore", null, null) {
                PbFloorDecorationsSymbolScanner.restoreInstanceSingleParam(cl, descriptor, "boolean")
            }
        }
        val customHead = symbols[customHeadInit]?.let { descriptor ->
            scanSubStep("PbFloorDecorations.CustomHeadInit.Restore", null, null) {
                PbFloorDecorationsSymbolScanner.restoreInstanceSingleParam(cl, descriptor, "android.content.Context")
            }
        }
        val bubbleV2 = symbols[themeBubbleV2]?.let { descriptor ->
            scanSubStep("PbFloorDecorations.ThemeBubbleV2.Restore", null, null) {
                PbFloorDecorationsSymbolScanner.restoreThemeBubbleV2(cl, descriptor)
            }
        }
        val floorBubble = symbols[commentFloorBubble]?.let { descriptor ->
            scanSubStep("PbFloorDecorations.CommentFloorBubble.Restore", null, null) {
                PbFloorDecorationsSymbolScanner.restoreCommentFloorBubble(cl, descriptor)
            }
        }
        val skin = symbols[threadSkin]?.let { descriptor ->
            scanSubStep("PbFloorDecorations.ThreadSkin.Restore", null, null) {
                PbFloorDecorationsSymbolScanner.restoreThreadSkin(cl, descriptor)
            }
        }
        val targets = PbFloorDecorationsTargets(
            pendantDispatch = dispatchPair,
            pendantDynamic = dynamic,
            pendantStatic = staticLoader,
            pendantLayer = layer,
            liveRingLottie = liveRing,
            customHeadInit = customHead,
            themeBubbleV2 = bubbleV2.takeIf { floorBubble != null },
            commentFloorBubble = floorBubble,
            threadSkin = skin,
            pbActivityClasses = pbActivities,
        )
        return targets.takeIf { it.hasAnyTarget }
    }

    private fun pageActivities(cl: ClassLoader) = PB_ACTIVITY_CLASS_NAMES.mapNotNull { ScanReflection.safeFindClass(it, cl) }
        .filter(Activity::class.java::isAssignableFrom)

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean =
        scanSubStep("PbFloorDecorations.Cache", null, false) {
            if (fields.any { it.check(symbols).second } && pageActivities(cl).isEmpty()) return@scanSubStep false
            symbols[pendantDispatch]?.let {
                PbFloorDecorationsSymbolScanner.restorePendantDispatch(cl, it)
                PbFloorDecorationsSymbolScanner.restoreMetaDataPendantGetter(cl)
            }
            symbols[pendantDynamic]?.let {
                PbFloorDecorationsSymbolScanner.restoreInstanceSingleParam(cl, it, "java.lang.String")
            }
            symbols[pendantStatic]?.let {
                PbFloorDecorationsSymbolScanner.restoreInstanceSingleParam(cl, it, "java.lang.String")
            }
            symbols[pendantLayer]?.let {
                PbFloorDecorationsSymbolScanner.restoreInstanceSingleParam(cl, it, "java.util.List")
            }
            symbols[liveRingLottie]?.let {
                PbFloorDecorationsSymbolScanner.restoreInstanceSingleParam(cl, it, "boolean")
            }
            symbols[customHeadInit]?.let {
                PbFloorDecorationsSymbolScanner.restoreInstanceSingleParam(cl, it, "android.content.Context")
            }
            symbols[themeBubbleV2]?.let {
                PbFloorDecorationsSymbolScanner.restoreThemeBubbleV2(cl, it)
            }
            symbols[commentFloorBubble]?.let {
                PbFloorDecorationsSymbolScanner.restoreCommentFloorBubble(cl, it)
            }
            symbols[threadSkin]?.let {
                PbFloorDecorationsSymbolScanner.restoreThreadSkin(cl, it)
            }
            true
        }

    internal override fun capabilities(symbols: HookSymbols) = mapOf(
        HookFeatureKey.DISABLE_PB_FLOOR_DECORATIONS to CapabilityPolicy.combineSubFeatureStatuses(
            listOf(
                SymbolDependencies(pendantDispatch).requiredStatus(symbols),
                SymbolDependencies(pendantDynamic).requiredStatus(symbols),
                SymbolDependencies(pendantStatic).requiredStatus(symbols),
                SymbolDependencies(pendantLayer).requiredStatus(symbols),
                SymbolDependencies(liveRingLottie).requiredStatus(symbols),
                SymbolDependencies(customHeadInit).requiredStatus(symbols),
                scopedBubbleV2.requiredStatus(symbols),
                SymbolDependencies(commentFloorBubble).requiredStatus(symbols),
                SymbolDependencies(threadSkin).requiredStatus(symbols),
            ),
        ),
    )

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        add(
            "PbFloorDecorations.PendantDispatch",
            symbols[pendantDispatch] ?: "comment floor avatar pendant dispatch",
            SymbolDependencies(pendantDispatch).checks(symbols),
        )
        add(
            "PbFloorDecorations.PendantDynamic",
            symbols[pendantDynamic] ?: "HeadPendantView dynamic pendant",
            SymbolDependencies(pendantDynamic).checks(symbols),
        )
        add(
            "PbFloorDecorations.PendantStatic",
            symbols[pendantStatic] ?: "HeadPendantView static pendant",
            SymbolDependencies(pendantStatic).checks(symbols),
        )
        add(
            "PbFloorDecorations.PendantLayer",
            symbols[pendantLayer] ?: "HeadPendantView layered pendant",
            SymbolDependencies(pendantLayer).checks(symbols),
        )
        add(
            "PbFloorDecorations.LiveRingLottie",
            symbols[liveRingLottie] ?: "CommentFloorUserView live ring lottie",
            SymbolDependencies(liveRingLottie).checks(symbols),
        )
        add(
            "PbFloorDecorations.CustomHeadInit",
            symbols[customHeadInit] ?: "HeadCustomImageView software layer init",
            SymbolDependencies(customHeadInit).checks(symbols),
        )
        add(
            "PbFloorDecorations.ThemeBubbleV2",
            symbols[themeBubbleV2] ?: "ThemeBubbleData.getBubbleV2 floor bubble",
            scopedBubbleV2.checks(symbols),
        )
        add(
            "PbFloorDecorations.CommentFloorBubble",
            symbols[commentFloorBubble] ?: "CommentFloorContentView legacy bubble/alpha video",
            SymbolDependencies(commentFloorBubble).checks(symbols),
        )
        add(
            "PbFloorDecorations.ThreadSkin",
            symbols[threadSkin] ?: "ThreadSkinView.setData floor skin",
            SymbolDependencies(threadSkin).checks(symbols),
        )
    }.build()

    internal override val pointOwners = listOf(
        PointOwner("PbFloorDecorations.", true, listOf(HookFeatureKey.DISABLE_PB_FLOOR_DECORATIONS)),
    )
}
