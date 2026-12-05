package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.NativeOfflineFavoriteArchiveTargets
import com.forbidad4tieba.hook.symbol.scan.NativeOfflineFavoriteArchiveSymbolScanner
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialCurrentPageTargets
import com.forbidad4tieba.hook.symbol.scan.NativeOfflineTrialCurrentPageSymbolScanner
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialInlineTargets
import com.forbidad4tieba.hook.symbol.scan.NativeOfflineTrialInlineSymbolScanner
import com.forbidad4tieba.hook.symbol.status.HookPointState
import com.forbidad4tieba.hook.symbol.status.HookPointStatus
import com.forbidad4tieba.hook.contracts.Diagnostics

object NativeOfflineFavoriteArchiveContract : SymbolContract("NativeOfflineFavoriteArchive") {
    internal val callbackDescriptor = text("nativeOfflineFavoriteArchiveCallback")
    internal val currentPageDescriptor = text("nativeOfflineFavoriteArchiveCurrentPage")
    internal val inlineDescriptor = text("nativeOfflineFavoriteArchiveInlineReplies")
    private val required = SymbolDependencies(
        callbackDescriptor, currentPageDescriptor, NativeOfflineTrialContract.targetsDescriptor,
        NativeOfflineTrialContract.replyParserDescriptor, NativeOfflineTrialContract.replayAccessDescriptor,
        NativeOfflineTrialContract.modernReloadDescriptor, NativeOfflineTrialContract.reloadOwnerDescriptor,
    )

    internal override val candidateClasses = listOf(
        NativeOfflineFavoriteArchiveTargets.MODEL_CLASS,
        NativeOfflineFavoriteArchiveTargets.RESULT_CLASS,
        NativeOfflineFavoriteArchiveTargets.DATA_CLASS,
        NativeOfflineTrialCurrentPageTargets.VIEW_MODEL,
        NativeOfflineTrialCurrentPageTargets.USE_CASE,
        NativeOfflineTrialCurrentPageTargets.REPOSITORY,
        NativeOfflineTrialCurrentPageTargets.COMMENTS,
        NativeOfflineTrialCurrentPageTargets.POST_DATA,
    )

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) = with(scan) {
        output[callbackDescriptor] = runScanStep(
            "NativeOfflineFavoriteArchive.CollectResult",
            logger,
            scanErrors,
            null as String?,
        ) { NativeOfflineFavoriteArchiveSymbolScanner.scan(cl, logger) }
        output[currentPageDescriptor] = runScanStep(
            "NativeOfflineFavoriteArchive.CurrentPage", logger, scanErrors, null as String?,
        ) { NativeOfflineTrialCurrentPageSymbolScanner.scan(cl, logger) }
        output[inlineDescriptor] = runScanStep(
            "NativeOfflineFavoriteArchive.InlineReplies", logger, scanErrors, null as String?,
        ) { NativeOfflineTrialInlineSymbolScanner.scan(cl, logger) }
    }

    fun resolve(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineFavoriteArchiveTargets? {
        val descriptor = symbols?.get(callbackDescriptor) ?: return null
        return runCatching { NativeOfflineFavoriteArchiveSymbolScanner.restore(descriptor, cl) }
            .onFailure { Diagnostics.log("[NativeOfflineFavoriteArchive] invalid callback: ${it.javaClass.simpleName}") }
            .getOrNull()
    }

    fun restoreCurrentPage(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialCurrentPageTargets? =
        symbols?.get(currentPageDescriptor)?.let { descriptor ->
            runCatching { NativeOfflineTrialCurrentPageSymbolScanner.restore(cl, descriptor) }
                .onFailure { Diagnostics.log("[NativeOfflineFavoriteArchive] invalid current page: ${it.javaClass.simpleName}") }
                .getOrNull()
        }

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean =
        (symbols[callbackDescriptor]?.let { runCatching { NativeOfflineFavoriteArchiveSymbolScanner.restore(it, cl) }.isSuccess } ?: true) &&
            (symbols[currentPageDescriptor]?.let { runCatching { NativeOfflineTrialCurrentPageSymbolScanner.restore(cl, it) }.isSuccess } ?: true) &&
            (symbols[inlineDescriptor]?.let { runCatching { NativeOfflineTrialInlineTargets(cl, it) }.isSuccess } ?: true)

    fun restoreInlineReplies(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialInlineTargets? =
        symbols?.get(inlineDescriptor)?.let { descriptor ->
            runCatching { NativeOfflineTrialInlineTargets(cl, descriptor) }
                .onFailure { Diagnostics.log("[NativeOfflineFavoriteArchive] invalid inline replies: ${it.javaClass.simpleName}") }
                .getOrNull()
        }

    internal override fun capabilities(symbols: HookSymbols): Map<String, HookFeatureStatus> {
        val missing = required.missing(symbols)
        return mapOf(
            HookFeatureKey.ARCHIVE_THREAD_ON_FAVORITE to if (missing.isEmpty()) {
                HookFeatureStatus(state = HookFeatureState.FULL)
            } else {
                HookFeatureStatus(state = HookFeatureState.DISABLED, missingCritical = missing)
            },
        )
    }

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = listOf(
        HookPointStatus(
            name = "NativeOfflineFavoriteArchive.CollectResult",
            target = symbols[callbackDescriptor] ?: "-",
            state = if (symbols[callbackDescriptor].isNullOrBlank()) HookPointState.MISSING else HookPointState.FOUND,
            missing = listOfNotNull(
                "favoriteCollectResult".takeIf { symbols[callbackDescriptor].isNullOrBlank() },
                "nativeOfflineTrialTargets".takeIf { symbols[NativeOfflineTrialContract.targetsDescriptor].isNullOrBlank() },
            ),
        ),
        HookPointStatus(
            name = "NativeOfflineFavoriteArchive.CurrentPage",
            target = symbols[currentPageDescriptor] ?: "-",
            state = if (symbols[currentPageDescriptor].isNullOrBlank()) HookPointState.MISSING else HookPointState.FOUND,
            missing = required.missing(symbols),
        ),
        HookPointStatus(
            name = "NativeOfflineFavoriteArchive.InlineReplies",
            target = symbols[inlineDescriptor] ?: "-",
            state = if (symbols[inlineDescriptor].isNullOrBlank()) HookPointState.OPTIONAL else HookPointState.FOUND,
            missing = listOfNotNull(inlineDescriptor.cacheKey.takeIf { symbols[inlineDescriptor].isNullOrBlank() }),
        ),
    )

    internal override val pointOwners = listOf(
        PointOwner("NativeOfflineFavoriteArchive.", false, listOf(HookFeatureKey.ARCHIVE_THREAD_ON_FAVORITE)),
    )
}
