package com.forbidad4tieba.hook.symbol.scan

import android.content.Context
import com.forbidad4tieba.hook.symbol.contract.ImageSharingContract
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger

internal object ImageViewerShareSymbolScanner {
    fun scan(
        context: Context,
        cl: ClassLoader,
        logger: ScanLogger?,
        output: HookSymbolsBuilder,
    ) {
        scanSubStepInto("CleanShareTrackingParamsHook", logger, output) { staged ->
            val match = ScanReflection.runRules(cl, listOf(ShareTrackUrlBuilderRule()), logger, "shareTrack")
                ?: return@scanSubStepInto
            val parts = match.methodName.split(",")
            staged[ImageSharingContract.shareTrackBuilderClass] = match.className
            staged[ImageSharingContract.shareTrackBuildUrlMethod] = parts.getOrNull(0)?.ifBlank { null }
            staged[ImageSharingContract.shareTrackAppendQueryMethod] = parts.getOrNull(1)?.ifBlank { null }
        }
        scanSubStepInto("ImageViewerNativeShareHook.Item", logger, output) { staged ->
            val match = ScanReflection.runRules(cl, listOf(ImageViewerShareItemRule()), logger, "imageViewerShareItem")
                ?: return@scanSubStepInto
            val itemFields = unpackScanParts(match.fieldName, 6)
            staged[ImageSharingContract.imageViewerShareItemClass] = match.className
            staged[ImageSharingContract.imageViewerShareItemTitleField] = itemFields[0]
            staged[ImageSharingContract.imageViewerShareItemContentField] = itemFields[1]
            staged[ImageSharingContract.imageViewerShareItemLinkUrlField] = itemFields[2]
            staged[ImageSharingContract.imageViewerShareItemImageUriField] = itemFields[3]
            staged[ImageSharingContract.imageViewerShareItemImageUrlField] = itemFields[4]
            staged[ImageSharingContract.imageViewerShareItemLocalFileField] = itemFields[5]
        }
        output[ImageSharingContract.imageViewerShareItemClass]?.let { shareItemClass ->
            scanSubStepInto("ImageViewerNativeShareHook.Config", logger, output) { staged ->
                val match = ScanReflection.runRules(
                    cl,
                    listOf(ImageViewerShareConfigRule(shareItemClass)),
                    logger,
                    "imageViewerShareConfig",
                ) ?: return@scanSubStepInto
                val configMethods = unpackScanParts(match.methodName, 4)
                val configFields = unpackScanParts(match.fieldName, 3)
                staged[ImageSharingContract.imageViewerShareConfigClass] = match.className
                staged[ImageSharingContract.imageViewerShareAddOutsideMethod] = configMethods[0]
                staged[ImageSharingContract.imageViewerShareGetRequestDataMethod] = configMethods[1]
                staged[ImageSharingContract.imageViewerShareSetRequestDataMethod] = configMethods[2]
                staged[ImageSharingContract.imageViewerShareGetContextMethod] = configMethods[3]
                staged[ImageSharingContract.imageViewerShareIsDialogField] = configFields[0]
                staged[ImageSharingContract.imageViewerShareItemField] = configFields[1]
                staged[ImageSharingContract.imageViewerShareConfigImageUrlDataField] = configFields[2]
            }
        }
        scanSubStepInto("ImageViewerNativeShareHook.ItemView", logger, output) { staged ->
            val match = ScanReflection.runRules(cl, listOf(ImageViewerShareItemViewRule()), logger, "imageViewerShareItemView")
                ?: return@scanSubStepInto
            val itemViewMethods = unpackScanParts(match.methodName, 2)
            staged[ImageSharingContract.imageViewerShareItemViewClass] = match.className
            staged[ImageSharingContract.imageViewerShareItemNameByResMethod] = itemViewMethods[0]
            staged[ImageSharingContract.imageViewerShareItemNameByTextMethod] = itemViewMethods[1]
        }
        scanSubStepInto("ImageViewerNativeShareHook.Icon", logger, output) { staged ->
            staged[ImageSharingContract.imageViewerShareIconResId] =
                ImageViewerShareIconSymbolScanner.scanHostButtonResource(context, cl, logger)
        }
    }
}
