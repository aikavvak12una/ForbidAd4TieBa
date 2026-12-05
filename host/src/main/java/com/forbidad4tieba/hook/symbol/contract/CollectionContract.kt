package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.contracts.Diagnostics
import com.forbidad4tieba.hook.symbol.contract.SymbolPointCollector.Companion.has
import com.forbidad4tieba.hook.symbol.model.CollectionSearchScanSymbols
import com.forbidad4tieba.hook.symbol.model.CollectionSearchSymbols
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.scan.CollectionSearchSymbolScanner
import com.forbidad4tieba.hook.symbol.status.HookPointStatus

/** Owns the cached descriptors and host rules for this capability. */
object CollectionContract : SymbolContract("Collection") {
    val collectionPresenterField = text("collectionPresenterField")
    val collectionPresenterListSetterMethod = text("collectionPresenterListSetterMethod")
    val collectionPresenterListSetterMethodSpec = text("collectionPresenterListSetterMethodSpec")
    val collectionPresenterAdapterField = text("collectionPresenterAdapterField")
    val collectionModelField = text("collectionModelField")
    val collectionModelListGetterMethod = text("collectionModelListGetterMethod")
    val collectionModelListGetterMethodSpec = text("collectionModelListGetterMethodSpec")
    val collectionModelParseMethod = text("collectionModelParseMethod")
    val collectionModelParseMethodSpec = text("collectionModelParseMethodSpec")
    val collectionModelListField = text("collectionModelListField")
    val collectionFragmentDisplayListField = text("collectionFragmentDisplayListField")
    val collectionActivityNavControllerField = text("collectionActivityNavControllerField")
    val collectionNavBarField = text("collectionNavBarField")
    val collectionAdapterShowFooterMethod = text("collectionAdapterShowFooterMethod")
    val collectionAdapterLoadingMethod = text("collectionAdapterLoadingMethod")
    val collectionAdapterHasMoreMethod = text("collectionAdapterHasMoreMethod")
    val collectionEditModeMethod = text("collectionEditModeMethod")

    fun isSearchComplete(symbols: HookSymbols): Boolean = listOf<Any?>(
        symbols[collectionPresenterField],
        symbols[collectionPresenterListSetterMethod],
        symbols[collectionPresenterListSetterMethodSpec],
        symbols[collectionModelField],
        symbols[collectionModelListGetterMethod],
        symbols[collectionModelListGetterMethodSpec],
        symbols[collectionModelParseMethod],
        symbols[collectionModelParseMethodSpec],
        symbols[collectionModelListField],
        symbols[collectionFragmentDisplayListField],
        symbols[collectionNavBarField],
    ).all { value ->
        when (value) {
            is String -> value.isNotBlank()
            is Int -> value != 0
            else -> false
        }
    }

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) = with(scan) {

        val collectionScan = runScanStep(
            "CollectionSearchHook",
            logger,
            scanErrors,
            CollectionSearchScanSymbols(),
        ) {
            CollectionSearchSymbolScanner.scan(context, cl, logger)
        }

        output[CollectionContract.collectionPresenterField] = collectionScan.presenterField
        output[CollectionContract.collectionPresenterListSetterMethod] = collectionScan.presenterListSetterMethod
        output[CollectionContract.collectionPresenterListSetterMethodSpec] = collectionScan.presenterListSetterMethodSpec
        output[CollectionContract.collectionPresenterAdapterField] = collectionScan.presenterAdapterField
        output[CollectionContract.collectionModelField] = collectionScan.modelField
        output[CollectionContract.collectionModelListGetterMethod] = collectionScan.modelListGetterMethod
        output[CollectionContract.collectionModelListGetterMethodSpec] = collectionScan.modelListGetterMethodSpec
        output[CollectionContract.collectionModelParseMethod] = collectionScan.modelParseMethod
        output[CollectionContract.collectionModelParseMethodSpec] = collectionScan.modelParseMethodSpec
        output[CollectionContract.collectionModelListField] = collectionScan.modelListField
        output[CollectionContract.collectionFragmentDisplayListField] = collectionScan.fragmentDisplayListField
        output[CollectionContract.collectionActivityNavControllerField] = collectionScan.activityNavControllerField
        output[CollectionContract.collectionNavBarField] = collectionScan.navBarField
        output[CollectionContract.collectionAdapterShowFooterMethod] = collectionScan.adapterShowFooterMethod
        output[CollectionContract.collectionAdapterLoadingMethod] = collectionScan.adapterLoadingMethod
        output[CollectionContract.collectionAdapterHasMoreMethod] = collectionScan.adapterHasMoreMethod
        output[CollectionContract.collectionEditModeMethod] = collectionScan.editModeMethod
    }

    fun resolveCollectionSearchSymbols(
        cl: ClassLoader,
        symbols: HookSymbols?,
    ): CollectionSearchSymbols? {
        if (symbols == null) {
            Diagnostics.log("[CollectionSearchHook] skipped: scan symbols unavailable")
            return null
        }
        return try {
            CollectionTargetRestoration.restore(cl, symbols)
        } catch (failure: Throwable) {
            Diagnostics.log("[CollectionSearchHook] symbol resolve FAILED: ${failure.message}")
            Diagnostics.log(failure)
            null
        }
    }

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        add(
            "CollectionSearchHook.Core",
            "${symbols[CollectionContract.collectionPresenterField]}.${symbols[CollectionContract.collectionPresenterListSetterMethod]}",
            listOf(
                CollectionContract.collectionPresenterField.check(symbols),
                CollectionContract.collectionPresenterListSetterMethod.check(symbols),
                "collectionPresenterListSetterMethodSpec" to has(
                    symbols[CollectionContract.collectionPresenterListSetterMethodSpec],
                ),
                CollectionContract.collectionPresenterAdapterField.check(symbols),
                CollectionContract.collectionModelField.check(symbols),
                CollectionContract.collectionModelListGetterMethod.check(symbols),
                CollectionContract.collectionModelListGetterMethodSpec.check(symbols),
                CollectionContract.collectionModelParseMethod.check(symbols),
                CollectionContract.collectionModelParseMethodSpec.check(symbols),
            ),
        )
        add(
            "CollectionSearchHook.List",
            "${symbols[CollectionContract.collectionModelListField]}/${symbols[CollectionContract.collectionFragmentDisplayListField]}",
            listOf(
                CollectionContract.collectionModelListField.check(symbols),
                CollectionContract.collectionFragmentDisplayListField.check(symbols),
                CollectionContract.collectionActivityNavControllerField.check(symbols),
                CollectionContract.collectionNavBarField.check(symbols),
            ),
        )
        add(
            "CollectionSearchHook.Adapter",
            "${symbols[CollectionContract.collectionPresenterAdapterField]}.{${symbols[CollectionContract.collectionAdapterShowFooterMethod]},${symbols[CollectionContract.collectionAdapterLoadingMethod]},${symbols[CollectionContract.collectionAdapterHasMoreMethod]}}",
            listOf(
                CollectionContract.collectionAdapterShowFooterMethod.check(symbols),
                CollectionContract.collectionAdapterLoadingMethod.check(symbols),
                CollectionContract.collectionAdapterHasMoreMethod.check(symbols),
                CollectionContract.collectionEditModeMethod.check(symbols),
            ),
        )
    }.build()

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        val hasCollectionSearchSymbols =
            symbols[CollectionContract.collectionPresenterField] != null ||
                symbols[CollectionContract.collectionPresenterListSetterMethod] != null ||
                symbols[CollectionContract.collectionPresenterListSetterMethodSpec] != null ||
                symbols[CollectionContract.collectionModelField] != null ||
                symbols[CollectionContract.collectionModelListGetterMethod] != null ||
                symbols[CollectionContract.collectionModelListGetterMethodSpec] != null ||
                symbols[CollectionContract.collectionModelParseMethod] != null ||
                symbols[CollectionContract.collectionModelParseMethodSpec] != null ||
                symbols[CollectionContract.collectionModelListField] != null ||
                symbols[CollectionContract.collectionFragmentDisplayListField] != null
        if (hasCollectionSearchSymbols && symbols[CollectionContract.collectionNavBarField].isNullOrBlank()) return false
        if (isSearchComplete(symbols) && resolveCollectionSearchSymbols(cl, symbols) == null) return false
        return true
    }

    // This owner supplies targets to a composing capability.
    internal override fun capabilities(symbols: HookSymbols): Map<String, HookFeatureStatus> = emptyMap()
}
