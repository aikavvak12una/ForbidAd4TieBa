package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.scan.PbScrollPoolScanResult
import com.forbidad4tieba.hook.symbol.scan.PbScrollPoolSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.scanSubStep
import com.forbidad4tieba.hook.symbol.status.HookPointStatus
import java.lang.reflect.Constructor
import java.lang.reflect.Method

data class PbFloorPoolApi(
    val commentFloorCtor: Constructor<*>,
    val recyclerViewClass: Class<*>,
    val getRecycledViewPool: Method,
    val getAdapter: Method,
    val setMaxRecycledViews: Method,
    val templateAdapterClass: Class<*>,
    val resolveViewType: Method,
)

data class PbScrollPoolTargets(
    val tbListTextViewSetText: Method? = null,
    val floorPool: PbFloorPoolApi? = null,
) {
    val hasAnyTarget: Boolean
        get() = tbListTextViewSetText != null || floorPool != null
}

/** Owns PB scroll pooling fixes (TbListTextView null-reset NPE guard and floor RecycledViewPool caps). */
object PbScrollPoolContract : SymbolContract("PbScrollPool") {
    val tbListTextViewSetText = text("pbScrollPoolTextViewSetText")
    val commentFloorInit = text("pbScrollPoolCommentFloorInit")
    val templateViewTypeLookup = text("pbScrollPoolTemplateViewTypeLookup")

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) {
        val result = scan.runScanStep(
            "PbScrollPool",
            scan.logger,
            scan.scanErrors,
            PbScrollPoolScanResult(),
        ) {
            PbScrollPoolSymbolScanner.scan(scan.cl, scan.logger)
        }
        output[tbListTextViewSetText] = result.tbListTextViewSetText
        output[commentFloorInit] = result.commentFloorInit
        output[templateViewTypeLookup] = result.templateViewTypeLookup
    }

    fun resolve(cl: ClassLoader, symbols: HookSymbols): PbScrollPoolTargets? {
        val textViewSetText = symbols[tbListTextViewSetText]?.let { descriptor ->
            scanSubStep("PbScrollPool.TbListTextViewSetText.Restore", null, null) {
                PbScrollPoolSymbolScanner.restoreTbListTextViewSetText(cl, descriptor)
            }
        }
        val floorInitDesc = symbols[commentFloorInit]
        val templateLookupDesc = symbols[templateViewTypeLookup]
        val floorPool = if (floorInitDesc != null && templateLookupDesc != null) {
            scanSubStep("PbScrollPool.FloorPool.Restore", null, null) {
                PbScrollPoolSymbolScanner.restoreFloorPoolApi(cl, floorInitDesc, templateLookupDesc)
            }
        } else {
            null
        }
        val targets = PbScrollPoolTargets(
            tbListTextViewSetText = textViewSetText,
            floorPool = floorPool,
        )
        return targets.takeIf { it.hasAnyTarget }
    }

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean =
        scanSubStep("PbScrollPool.Cache", null, false) {
            symbols[tbListTextViewSetText]?.let {
                PbScrollPoolSymbolScanner.restoreTbListTextViewSetText(cl, it)
            }
            val floorInitDesc = symbols[commentFloorInit]
            val templateLookupDesc = symbols[templateViewTypeLookup]
            if (floorInitDesc != null && templateLookupDesc != null) {
                PbScrollPoolSymbolScanner.restoreFloorPoolApi(cl, floorInitDesc, templateLookupDesc)
            } else {
                floorInitDesc?.let { PbScrollPoolSymbolScanner.restoreCommentFloorInit(cl, it) }
                templateLookupDesc?.let { PbScrollPoolSymbolScanner.restoreTemplateViewTypeLookup(cl, it) }
            }
            true
        }

    internal override fun capabilities(symbols: HookSymbols) = mapOf(
        HookFeatureKey.OPTIMIZE_PB_SCROLL_POOL to CapabilityPolicy.combineSubFeatureStatuses(
            listOf(
                SymbolDependencies(tbListTextViewSetText).requiredStatus(symbols),
                SymbolDependencies(commentFloorInit, templateViewTypeLookup).requiredStatus(symbols),
            ),
        ),
    )

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        add(
            "PbScrollPool.TbListTextViewSetText",
            symbols[tbListTextViewSetText] ?: "TbListTextView.setText(CharSequence, BufferType) null-reset guard",
            SymbolDependencies(tbListTextViewSetText).checks(symbols),
        )
        add(
            "PbScrollPool.CommentFloorInit",
            symbols[commentFloorInit] ?: "CommentFloorView(Context, AttributeSet) shared pool owner",
            SymbolDependencies(commentFloorInit).checks(symbols),
        )
        add(
            "PbScrollPool.TemplateViewTypeLookup",
            symbols[templateViewTypeLookup] ?: "TemplateAdapter(String) -> Int view-type lookup",
            SymbolDependencies(templateViewTypeLookup).checks(symbols),
        )
    }.build()

    internal override val pointOwners = listOf(
        PointOwner("PbScrollPool.", true, listOf(HookFeatureKey.OPTIMIZE_PB_SCROLL_POOL)),
    )
}
