package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.contracts.Diagnostics
import com.forbidad4tieba.hook.contracts.MemberAccess
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.model.HighQualityImageSymbols
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ImageUploadSymbols
import com.forbidad4tieba.hook.symbol.scan.ImageMediaSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.ScanReflection
import com.forbidad4tieba.hook.symbol.status.HookPointStatus
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.Callable

/** Owns cached descriptors and host rules for high-quality image viewing/saving and safe/original upload. */
object ImageMediaContract : SymbolContract("ImageMedia") {
    private const val CORE_APP_CLASS = "com.baidu.tbadk.core.TbadkCoreApplication"
    private const val TB_MD5_CLASS = "com.baidu.tbadk.core.util.TbMd5"
    private const val STORAGE_FILE_CLASS = "com.baidu.tbadk.core.util.StorageFile"
    private const val IMAGE_URL_DATA_CLASS = "com.baidu.tbadk.coreExtra.view.ImageUrlData"
    private const val URL_DRAG_IMAGE_VIEW_CLASS = "com.baidu.tbadk.coreExtra.view.UrlDragImageView"
    private const val MULTI_IMAGE_VIEW_CLASS = "com.baidu.tbadk.coreExtra.view.MultiImageView"
    private const val DOWNLOAD_DATA_CLASS = "com.baidu.tbadk.download.DownloadData"
    private const val FILE_HELPER_CLASS = "com.baidu.tbadk.core.util.FileHelper"
    private const val BITMAP_HELPER_CLASS = "com.baidu.tbadk.core.util.BitmapHelper"
    private const val WRITE_DATA_CLASS = "com.baidu.tbadk.coreExtra.data.WriteData"
    private const val WRITE_IMAGES_INFO_CLASS = "com.baidu.tbadk.img.WriteImagesInfo"
    private const val ERROR_DATA_CLASS = "com.baidu.tbadk.core.data.ErrorData"
    private const val IMAGE_FILE_INFO_CLASS = "com.baidu.tbadk.img.ImageFileInfo"
    private const val IMAGE_UPLOAD_RESULT_CLASS = "com.baidu.tbadk.img.ImageUploadResult"

    val imageViewDownloadCallbackClass = text("imageViewDownloadCallbackClass")
    val imageViewDownloadOuterField = text("imageViewDownloadOuterField")
    val imageViewDownloadFailedMethod = text("imageViewDownloadFailedMethod")
    val imageViewDownloadSucceedMethod = text("imageViewDownloadSucceedMethod")

    val imageSaveTaskClass = text("imageSaveTaskClass")
    val imageSaveTaskDoInBackgroundMethod = text("imageSaveTaskDoInBackgroundMethod")
    val imageSaveTaskUrlField = text("imageSaveTaskUrlField")
    val imageSaveTaskHostField = text("imageSaveTaskHostField")
    val imageSaveControllerActivityField = text("imageSaveControllerActivityField")
    val imageViewerActivityUrlMapMethod = text("imageViewerActivityUrlMapMethod")

    val imageUploaderClass = text("imageUploaderClass")
    val imageUploaderUploadInBackgroundMethod = text("imageUploaderUploadInBackgroundMethod")
    val imageUploaderUploadFileOrByteMethod = text("imageUploaderUploadFileOrByteMethod")
    val imageUploadProcessorClass = text("imageUploadProcessorClass")
    val imageUploadProcessorProcessMethod = text("imageUploadProcessorProcessMethod")
    val imageUploadProcessorMaxOriginSizeMethod = text("imageUploadProcessorMaxOriginSizeMethod")
    val imageParallelUploadWorkerClass = text("imageParallelUploadWorkerClass")
    val imageParallelUploadWorkerUploadMethod = text("imageParallelUploadWorkerUploadMethod")

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) = with(scan) {
        runScanInto("ImageMediaHook", output) { staged ->
            ImageMediaSymbolScanner.scan(cl, logger, staged)
        }
    }

    fun resolveHighQualityImageSymbols(
        cl: ClassLoader,
        symbols: HookSymbols?,
    ): HighQualityImageSymbols? {
        return try {
            val resolvedSymbols = symbols ?: run {
                Diagnostics.log("[HighQualityImageHook] disabled: scan symbols unavailable")
                return null
            }
            val dataClassName = resolvedSymbols[OriginalImageContract.origImageDataClass]
                ?.takeIf { it.isNotBlank() } ?: IMAGE_URL_DATA_CLASS
            val dataClass = ScanReflection.safeFindClass(dataClassName, cl)
            val dataFields = dataClass?.let(ScanReflection::collectInstanceFields).orEmpty()
            val originalUrlFieldName = resolvedSymbols[OriginalImageContract.origImageOriginalUrlField]
                ?.takeIf { it.isNotBlank() } ?: "originalUrl"
            val originalUrlField = dataFields.singleOrNull {
                it.name == originalUrlFieldName && it.type == String::class.java
            }?.apply { isAccessible = true }
            val imageUrlField = dataFields.singleOrNull {
                it.name == "imageUrl" && it.type == String::class.java
            }?.apply { isAccessible = true }

            val urlDragClassName = resolvedSymbols[OriginalImageContract.origImageUrlDragImageViewClass]
                ?.takeIf { it.isNotBlank() } ?: URL_DRAG_IMAGE_VIEW_CLASS
            val urlDragClass = ScanReflection.safeFindClass(urlDragClassName, cl)
            val urlDragDirectStartMethod = restoreMethod(
                urlDragClass,
                resolvedSymbols[OriginalImageContract.origImageDirectStartMethod],
                Void.TYPE,
                static = false,
                String::class.java,
            )
            val urlDragAssistDataMethodName = resolvedSymbols[OriginalImageContract.origImageAssistDataMethod]
                ?.takeIf { it.isNotBlank() } ?: "getmAssistUrlData"
            val urlDragAssistDataMethod = if (dataClass != null) {
                restoreMethod(
                    urlDragClass,
                    urlDragAssistDataMethodName,
                    dataClass,
                    static = false,
                )
            } else {
                null
            }

            val downloadDataClass = ScanReflection.safeFindClass(DOWNLOAD_DATA_CLASS, cl)
            val downloadDataGetPathMethod = downloadDataClass?.let { clazz ->
                restoreMethod(clazz, "getPath", String::class.java, static = false)
            }
            val viewCallbackClass = resolvedSymbols[imageViewDownloadCallbackClass]
                ?.takeIf { it.isNotBlank() }
                ?.let { ScanReflection.safeFindClass(it, cl) }
                ?.takeIf { urlDragClass != null && it.enclosingClass == urlDragClass }
            val urlDragDownloadOuterField = if (viewCallbackClass != null && urlDragClass != null) {
                resolvedSymbols[imageViewDownloadOuterField]
                    ?.takeIf { it.isNotBlank() }
                    ?.let { fieldName ->
                        ScanReflection.collectInstanceFields(viewCallbackClass)
                            .singleOrNull { it.name == fieldName && it.type == urlDragClass }
                            ?.apply { isAccessible = true }
                    }
            } else {
                null
            }
            val urlDragDownloadFailedMethod = if (viewCallbackClass != null && downloadDataClass != null) {
                restoreMethod(
                    viewCallbackClass,
                    resolvedSymbols[imageViewDownloadFailedMethod],
                    Void.TYPE,
                    static = false,
                    downloadDataClass,
                    Int::class.javaPrimitiveType!!,
                    String::class.java,
                )
            } else {
                null
            }
            val urlDragDownloadSucceedMethod = if (viewCallbackClass != null && downloadDataClass != null) {
                restoreMethod(
                    viewCallbackClass,
                    resolvedSymbols[imageViewDownloadSucceedMethod],
                    Void.TYPE,
                    static = false,
                    downloadDataClass,
                )
            } else {
                null
            }
            val hasViewCallbackPair = urlDragDownloadOuterField != null &&
                urlDragDownloadFailedMethod != null &&
                urlDragDownloadSucceedMethod != null

            val saveTaskClass = resolvedSymbols[imageSaveTaskClass]
                ?.takeIf { it.isNotBlank() }
                ?.let { ScanReflection.safeFindClass(it, cl) }
            val saveTaskDoInBackgroundMethod = restoreMethod(
                saveTaskClass,
                resolvedSymbols[imageSaveTaskDoInBackgroundMethod],
                String::class.java,
                static = false,
                Array<String>::class.java,
            )
            val saveTaskFields = saveTaskClass?.let(ScanReflection::collectInstanceFields).orEmpty()
            val saveTaskUrlField = resolvedSymbols[imageSaveTaskUrlField]
                ?.takeIf { it.isNotBlank() }
                ?.let { fieldName ->
                    saveTaskFields.singleOrNull { it.name == fieldName && it.type == String::class.java }
                        ?.apply { isAccessible = true }
                }
            val saveTaskHostField = resolvedSymbols[imageSaveTaskHostField]
                ?.takeIf { it.isNotBlank() }
                ?.let { fieldName ->
                    saveTaskFields.singleOrNull { it.name == fieldName }
                        ?.apply { isAccessible = true }
                }
            val saveControllerActivityField = if (saveTaskHostField != null) {
                resolvedSymbols[imageSaveControllerActivityField]
                    ?.takeIf { it.isNotBlank() }
                    ?.let { fieldName ->
                        ScanReflection.collectInstanceFields(saveTaskHostField.type)
                            .singleOrNull {
                                it.name == fieldName &&
                                    it.type.name == StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS
                            }
                            ?.apply { isAccessible = true }
                    }
            } else {
                null
            }
            val saveControllerMultiImageViewField = if (saveTaskHostField != null) {
                ScanReflection.collectInstanceFields(saveTaskHostField.type)
                    .singleOrNull { it.type.name == MULTI_IMAGE_VIEW_CLASS }
                    ?.apply { isAccessible = true }
            } else {
                null
            }
            val multiImageViewCurrentUrlDragMethod =
                if (saveControllerMultiImageViewField != null && urlDragClass != null) {
                    restoreMethod(
                        saveControllerMultiImageViewField.type,
                        "getCurrentUrlDragImageView",
                        urlDragClass,
                        static = false,
                    )
                } else {
                    null
                }
            val activityUrlMapMethod = if (saveControllerActivityField != null) {
                resolvedSymbols[imageViewerActivityUrlMapMethod]
                    ?.takeIf { it.isNotBlank() }
                    ?.let { methodName ->
                        saveControllerActivityField.type.declaredMethods.singleOrNull { method ->
                            method.name == methodName &&
                                !Modifier.isStatic(method.modifiers) &&
                                method.parameterTypes.isEmpty() &&
                                Map::class.java.isAssignableFrom(method.returnType)
                        }?.apply { isAccessible = true }
                    }
            } else {
                null
            }

            val coreAppClass = ScanReflection.safeFindClass(CORE_APP_CLASS, cl)
            val coreAppGetInstMethod = coreAppClass?.let { clazz ->
                restoreMethod(clazz, "getInst", clazz, static = true)
            }
            val tbMd5ClassName = resolvedSymbols[OriginalImageContract.origImageMd5Class]
                ?.takeIf { it.isNotBlank() } ?: TB_MD5_CLASS
            val tbMd5MethodName = resolvedSymbols[OriginalImageContract.origImageMd5Method]
                ?.takeIf { it.isNotBlank() } ?: "getNameMd5FromUrl"
            val tbMd5Method = ScanReflection.safeFindClass(tbMd5ClassName, cl)?.let { clazz ->
                restoreMethod(clazz, tbMd5MethodName, String::class.java, static = true, String::class.java)
            }
            val storageFileClass = ScanReflection.safeFindClass(STORAGE_FILE_CLASS, cl)
            val storageFileGetInstanceMethod = storageFileClass?.let { clazz ->
                restoreMethod(clazz, "getInstance", clazz, static = true)
            }
            val storageFileGetDirectoryNameMethod = storageFileClass?.let { clazz ->
                restoreMethod(clazz, "getDirectoryName", String::class.java, static = false, String::class.java)
            }

            val canHookView = urlDragDirectStartMethod != null &&
                urlDragAssistDataMethod != null &&
                originalUrlField != null && hasViewCallbackPair && downloadDataGetPathMethod != null
            val canHookSave = saveTaskDoInBackgroundMethod != null &&
                saveTaskUrlField != null &&
                saveTaskHostField != null &&
                saveControllerActivityField != null &&
                activityUrlMapMethod != null &&
                originalUrlField != null &&
                coreAppGetInstMethod != null &&
                tbMd5Method != null &&
                storageFileGetInstanceMethod != null &&
                storageFileGetDirectoryNameMethod != null
            if (!canHookView && !canHookSave) {
                Diagnostics.log("[HighQualityImageHook] disabled: neither view nor save targets resolved")
                return null
            }
            HighQualityImageSymbols(
                urlDragDirectStartMethod = if (canHookView) urlDragDirectStartMethod else null,
                urlDragAssistDataMethod = urlDragAssistDataMethod,
                urlDragDownloadFailedMethod = if (canHookView) urlDragDownloadFailedMethod else null,
                urlDragDownloadSucceedMethod = if (canHookView) urlDragDownloadSucceedMethod else null,
                urlDragDownloadOuterField = if (canHookView) urlDragDownloadOuterField else null,
                downloadDataGetPathMethod = if (canHookView) downloadDataGetPathMethod else null,
                imageUrlDataOriginalUrlField = originalUrlField,
                imageUrlDataImageUrlField = imageUrlField,
                saveTaskDoInBackgroundMethod = if (canHookSave) saveTaskDoInBackgroundMethod else null,
                saveTaskUrlField = if (canHookSave) saveTaskUrlField else null,
                saveTaskHostField = if (canHookSave) saveTaskHostField else null,
                saveControllerActivityField = if (canHookSave) saveControllerActivityField else null,
                saveControllerMultiImageViewField = if (canHookSave) saveControllerMultiImageViewField else null,
                multiImageViewCurrentUrlDragMethod = if (canHookSave) multiImageViewCurrentUrlDragMethod else null,
                activityUrlMapMethod = if (canHookSave) activityUrlMapMethod else null,
                coreAppGetInstMethod = if (canHookSave) coreAppGetInstMethod else null,
                tbMd5Method = tbMd5Method,
                storageFileGetInstanceMethod = if (canHookSave) storageFileGetInstanceMethod else null,
                storageFileGetDirectoryNameMethod = if (canHookSave) storageFileGetDirectoryNameMethod else null,
            )
        } catch (t: Throwable) {
            Diagnostics.log("[HighQualityImageHook] symbol resolve FAILED: ${t.message}")
            Diagnostics.log(t)
            null
        }
    }

    fun resolveImageUploadSymbols(
        cl: ClassLoader,
        symbols: HookSymbols?,
    ): ImageUploadSymbols? {
        return try {
            val resolvedSymbols = symbols ?: run {
                Diagnostics.log("[ImageUploadHook] disabled: scan symbols unavailable")
                return null
            }
            val writeDataClass = ScanReflection.safeFindClass(WRITE_DATA_CLASS, cl)
            val writeImagesInfoClass = ScanReflection.safeFindClass(WRITE_IMAGES_INFO_CLASS, cl)
            val errorDataClass = ScanReflection.safeFindClass(ERROR_DATA_CLASS, cl)
            val imageFileInfoClass = ScanReflection.safeFindClass(IMAGE_FILE_INFO_CLASS, cl)
            val uploadResultClass = ScanReflection.safeFindClass(IMAGE_UPLOAD_RESULT_CLASS, cl)
            val uploaderClass = resolvedSymbols[imageUploaderClass]
                ?.takeIf { it.isNotBlank() }
                ?.let { ScanReflection.safeFindClass(it, cl) }

            val uploaderUploadMustAllSuccMethod = if (writeImagesInfoClass != null && errorDataClass != null) {
                restoreMethod(
                    uploaderClass,
                    "uploadMustAllSuccInBackground",
                    errorDataClass,
                    static = false,
                    writeImagesInfoClass,
                    Boolean::class.javaPrimitiveType!!,
                )
            } else {
                null
            }
            val uploaderUploadInBackground3Method = if (imageFileInfoClass != null && uploadResultClass != null) {
                restoreMethod(
                    uploaderClass,
                    resolvedSymbols[imageUploaderUploadInBackgroundMethod],
                    uploadResultClass,
                    static = false,
                    imageFileInfoClass,
                    Boolean::class.javaPrimitiveType!!,
                    Boolean::class.javaPrimitiveType!!,
                )
            } else {
                null
            }
            val writeImagesInfoIsOriginalField = writeImagesInfoClass
                ?.let(ScanReflection::collectInstanceFields)
                ?.singleOrNull {
                    it.name == "isOriginalImg" && it.type == Boolean::class.javaPrimitiveType
                }
                ?.apply { isAccessible = true }
            val writeImagesInfoGetImagesMethod = writeImagesInfoClass?.let { clazz ->
                restoreMethod(clazz, "getImages", List::class.java, static = false)
            }
            val uploadResultFields = uploadResultClass?.let(ScanReflection::collectInstanceFields).orEmpty()
            val uploadResultErrorCodeField = uploadResultFields.singleOrNull {
                it.name == "error_code" && it.type == Int::class.javaPrimitiveType
            }?.apply { isAccessible = true }
            val uploadResultPicInfoField = uploadResultFields.singleOrNull {
                it.name == "picInfo"
            }?.apply { isAccessible = true }
            val interErrorFileErrorCode = runCatching {
                uploadResultClass?.declaredFields
                    ?.singleOrNull {
                        it.name == "INTER_ERROR_FILE_ERROR" &&
                            Modifier.isStatic(it.modifiers) &&
                            it.type == Int::class.javaPrimitiveType
                    }
                    ?.apply { isAccessible = true }
                    ?.getInt(null)
            }.getOrNull() ?: -1

            val uploaderUploadInBackgroundMethod = if (imageFileInfoClass != null && uploadResultClass != null) {
                restoreMethod(
                    uploaderClass,
                    resolvedSymbols[imageUploaderUploadInBackgroundMethod],
                    uploadResultClass,
                    static = false,
                    imageFileInfoClass,
                    Boolean::class.javaPrimitiveType!!,
                    Boolean::class.javaPrimitiveType!!,
                    Int::class.javaPrimitiveType!!,
                    Int::class.javaPrimitiveType!!,
                )
            } else {
                null
            }
            val uploaderUploadFileOrByteMethod = if (uploadResultClass != null) {
                restoreMethod(
                    uploaderClass,
                    resolvedSymbols[imageUploaderUploadFileOrByteMethod],
                    uploadResultClass,
                    static = false,
                    String::class.java,
                    ByteArray::class.java,
                    Boolean::class.javaPrimitiveType!!,
                    Boolean::class.javaPrimitiveType!!,
                    Int::class.javaPrimitiveType!!,
                    Int::class.javaPrimitiveType!!,
                )
            } else {
                null
            }

            val imageFileInfoGetFilePathMethod = restoreMethod(
                imageFileInfoClass,
                "getFilePath",
                String::class.java,
                static = false,
            )
            val imageFileInfoGetImageTypeMethod = restoreMethod(
                imageFileInfoClass,
                "getImageType",
                Int::class.javaPrimitiveType!!,
                static = false,
            )
            val imageFileInfoIsGifMethod = restoreMethod(
                imageFileInfoClass,
                "isGif",
                Boolean::class.javaPrimitiveType!!,
                static = false,
            )
            val fileHelperGetCacheDirMethod = ScanReflection.safeFindClass(FILE_HELPER_CLASS, cl)?.let { clazz ->
                restoreMethod(clazz, "getCacheDir", String::class.java, static = true)
            }
            val coreAppGetInstMethod = ScanReflection.safeFindClass(CORE_APP_CLASS, cl)?.let { clazz ->
                restoreMethod(clazz, "getInst", clazz, static = true)
            }
            val bitmapHelperReadPictureDegreeMethod = ScanReflection.safeFindClass(BITMAP_HELPER_CLASS, cl)?.let { clazz ->
                restoreMethod(clazz, "readPictureDegree", Int::class.javaPrimitiveType!!, static = true, String::class.java)
            }

            val processorClass = resolvedSymbols[imageUploadProcessorClass]
                ?.takeIf { it.isNotBlank() }
                ?.let { ScanReflection.safeFindClass(it, cl) }
            val processorProcessMethod = if (writeDataClass != null && imageFileInfoClass != null) {
                restoreMethod(
                    processorClass,
                    resolvedSymbols[imageUploadProcessorProcessMethod],
                    String::class.java,
                    static = false,
                    writeDataClass,
                    imageFileInfoClass,
                    Boolean::class.javaPrimitiveType!!,
                )
            } else {
                null
            }
            val processorMaxOriginSizeMethod = restoreMethod(
                processorClass,
                resolvedSymbols[imageUploadProcessorMaxOriginSizeMethod],
                Long::class.javaPrimitiveType!!,
                static = true,
            )

            val parallelWorkerClass = resolvedSymbols[imageParallelUploadWorkerClass]
                ?.takeIf { it.isNotBlank() }
                ?.let { ScanReflection.safeFindClass(it, cl) }
                ?.takeIf { Callable::class.java.isAssignableFrom(it) }
            val parallelWorkerUploadMethod = if (imageFileInfoClass != null && uploadResultClass != null) {
                restoreMethod(
                    parallelWorkerClass,
                    resolvedSymbols[imageParallelUploadWorkerUploadMethod],
                    uploadResultClass,
                    static = false,
                    imageFileInfoClass,
                    Boolean::class.javaPrimitiveType!!,
                    Boolean::class.javaPrimitiveType!!,
                )
            } else {
                null
            }

            val hasAnyHook = uploaderUploadInBackgroundMethod != null ||
                uploaderUploadMustAllSuccMethod != null ||
                uploaderUploadInBackground3Method != null ||
                uploaderUploadFileOrByteMethod != null ||
                processorProcessMethod != null ||
                parallelWorkerUploadMethod != null
            if (!hasAnyHook) {
                Diagnostics.log("[ImageUploadHook] disabled: no upload targets resolved")
                return null
            }
            ImageUploadSymbols(
                uploaderUploadInBackgroundMethod = uploaderUploadInBackgroundMethod,
                uploaderUploadFileOrByteMethod = uploaderUploadFileOrByteMethod,
                imageFileInfoGetFilePathMethod = imageFileInfoGetFilePathMethod,
                imageFileInfoGetImageTypeMethod = imageFileInfoGetImageTypeMethod,
                imageFileInfoIsGifMethod = imageFileInfoIsGifMethod,
                fileHelperGetCacheDirMethod = fileHelperGetCacheDirMethod,
                coreAppGetInstMethod = coreAppGetInstMethod,
                bitmapHelperReadPictureDegreeMethod = bitmapHelperReadPictureDegreeMethod,
                processorProcessMethod = processorProcessMethod,
                processorMaxOriginSizeMethod = processorMaxOriginSizeMethod,
                parallelWorkerUploadMethod = parallelWorkerUploadMethod,
                uploaderUploadMustAllSuccMethod = uploaderUploadMustAllSuccMethod,
                uploaderUploadInBackground3Method = uploaderUploadInBackground3Method,
                writeImagesInfoIsOriginalField = writeImagesInfoIsOriginalField,
                writeImagesInfoGetImagesMethod = writeImagesInfoGetImagesMethod,
                uploadResultErrorCodeField = uploadResultErrorCodeField,
                uploadResultPicInfoField = uploadResultPicInfoField,
                interErrorFileErrorCode = interErrorFileErrorCode,
            )
        } catch (t: Throwable) {
            Diagnostics.log("[ImageUploadHook] symbol resolve FAILED: ${t.message}")
            Diagnostics.log(t)
            null
        }
    }

    internal override val aggregates = mapOf(
        HookFeatureKey.IMAGE_MEDIA to listOf(
            HookFeatureKey.DEFAULT_ORIGINAL_IMAGE,
            HookFeatureKey.PREFER_HIGH_QUALITY_IMAGE,
            HookFeatureKey.PREFER_ORIGINAL_UPLOAD,
            HookFeatureKey.SAFE_UPLOAD_STRIP_METADATA,
        ),
    )

    internal override fun capabilities(symbols: HookSymbols): Map<String, HookFeatureStatus> {
        val out = linkedMapOf<String, HookFeatureStatus>()

        val saveMissing = listOf(
            "imageSaveTaskClass" to symbols[imageSaveTaskClass],
            "imageSaveTaskDoInBackgroundMethod" to symbols[imageSaveTaskDoInBackgroundMethod],
            "imageSaveTaskUrlField" to symbols[imageSaveTaskUrlField],
            "imageSaveTaskHostField" to symbols[imageSaveTaskHostField],
            "imageSaveControllerActivityField" to symbols[imageSaveControllerActivityField],
            "imageViewerActivityUrlMapMethod" to symbols[imageViewerActivityUrlMapMethod],
        ).filter { it.second.isNullOrBlank() }.map { it.first }
        val viewMissing = listOf(
            "origImageUrlDragImageViewClass" to symbols[OriginalImageContract.origImageUrlDragImageViewClass],
            "origImageDirectStartMethod" to symbols[OriginalImageContract.origImageDirectStartMethod],
            "origImageAssistDataMethod" to symbols[OriginalImageContract.origImageAssistDataMethod],
            "origImageDataClass" to symbols[OriginalImageContract.origImageDataClass],
            "origImageOriginalUrlField" to symbols[OriginalImageContract.origImageOriginalUrlField],
            "imageViewDownloadCallbackClass" to symbols[imageViewDownloadCallbackClass],
            "imageViewDownloadOuterField" to symbols[imageViewDownloadOuterField],
            "imageViewDownloadFailedMethod" to symbols[imageViewDownloadFailedMethod],
            "imageViewDownloadSucceedMethod" to symbols[imageViewDownloadSucceedMethod],
        ).filter { it.second.isNullOrBlank() }.map { it.first }
        out[HookFeatureKey.PREFER_HIGH_QUALITY_IMAGE] = when {
            saveMissing.isEmpty() && viewMissing.isEmpty() ->
                HookFeatureStatus(state = HookFeatureState.FULL)
            saveMissing.isEmpty() ->
                HookFeatureStatus(state = HookFeatureState.PARTIAL, missingOptional = viewMissing)
            viewMissing.isEmpty() ->
                HookFeatureStatus(state = HookFeatureState.PARTIAL, missingOptional = saveMissing)
            else -> HookFeatureStatus(
                state = HookFeatureState.DISABLED,
                missingCritical = saveMissing + viewMissing,
            )
        }

        val serialUploadMissing = listOf(
            "imageUploaderClass" to symbols[imageUploaderClass],
            "imageUploaderUploadInBackgroundMethod" to symbols[imageUploaderUploadInBackgroundMethod],
        ).filter { it.second.isNullOrBlank() }.map { it.first }
        val parallelUploadMissing = listOf(
            "imageParallelUploadWorkerClass" to symbols[imageParallelUploadWorkerClass],
            "imageParallelUploadWorkerUploadMethod" to symbols[imageParallelUploadWorkerUploadMethod],
        ).filter { it.second.isNullOrBlank() }.map { it.first }
        out[HookFeatureKey.PREFER_ORIGINAL_UPLOAD] = when {
            serialUploadMissing.isEmpty() && parallelUploadMissing.isEmpty() ->
                HookFeatureStatus(state = HookFeatureState.FULL)
            serialUploadMissing.isEmpty() ->
                HookFeatureStatus(state = HookFeatureState.PARTIAL, missingOptional = parallelUploadMissing)
            parallelUploadMissing.isEmpty() ->
                HookFeatureStatus(state = HookFeatureState.PARTIAL, missingOptional = serialUploadMissing)
            else -> HookFeatureStatus(
                state = HookFeatureState.DISABLED,
                missingCritical = serialUploadMissing + parallelUploadMissing,
            )
        }

        // Parallel chunks leave the processor directly. Serial and direct byte transfers use the final entry.
        val safeUploadMissing = listOf(
            "imageUploadProcessorClass" to symbols[imageUploadProcessorClass],
            "imageUploadProcessorProcessMethod" to symbols[imageUploadProcessorProcessMethod],
            "imageUploaderClass" to symbols[imageUploaderClass],
            "imageUploaderUploadFileOrByteMethod" to symbols[imageUploaderUploadFileOrByteMethod],
        ).filter { it.second.isNullOrBlank() }.map { it.first }
        out[HookFeatureKey.SAFE_UPLOAD_STRIP_METADATA] = CapabilityPolicy.statusFromMissing(
            critical = safeUploadMissing,
            optional = if (symbols[imageUploadProcessorMaxOriginSizeMethod].isNullOrBlank()) {
                listOf("imageUploadProcessorMaxOriginSizeMethod")
            } else emptyList(),
        )

        return out
    }

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        add(
            "HighQualityImageHook.ViewCallback",
            "${symbols[imageViewDownloadCallbackClass]}.{${symbols[imageViewDownloadFailedMethod]},${symbols[imageViewDownloadSucceedMethod]}}[${symbols[imageViewDownloadOuterField]}]",
            listOf(
                imageViewDownloadCallbackClass.check(symbols),
                imageViewDownloadOuterField.check(symbols),
                imageViewDownloadFailedMethod.check(symbols),
                imageViewDownloadSucceedMethod.check(symbols),
            ),
        )
        add(
            "HighQualityImageHook.SaveTask",
            "${symbols[imageSaveTaskClass]}.${symbols[imageSaveTaskDoInBackgroundMethod]}[${symbols[imageSaveTaskUrlField]},${symbols[imageSaveTaskHostField]}->${symbols[imageSaveControllerActivityField]}.${symbols[imageViewerActivityUrlMapMethod]}]",
            listOf(
                imageSaveTaskClass.check(symbols),
                imageSaveTaskDoInBackgroundMethod.check(symbols),
                imageSaveTaskUrlField.check(symbols),
                imageSaveTaskHostField.check(symbols),
                imageSaveControllerActivityField.check(symbols),
                imageViewerActivityUrlMapMethod.check(symbols),
            ),
        )
        add(
            "ImageUploadHook.Uploader",
            "${symbols[imageUploaderClass]}.{${symbols[imageUploaderUploadInBackgroundMethod]},${symbols[imageUploaderUploadFileOrByteMethod]}}",
            listOf(
                imageUploaderClass.check(symbols),
                imageUploaderUploadInBackgroundMethod.check(symbols),
                imageUploaderUploadFileOrByteMethod.check(symbols),
            ),
        )
        add(
            "ImageUploadHook.Processor",
            "${symbols[imageUploadProcessorClass]}.{${symbols[imageUploadProcessorProcessMethod]},${symbols[imageUploadProcessorMaxOriginSizeMethod]}}",
            listOf(
                imageUploadProcessorClass.check(symbols),
                imageUploadProcessorProcessMethod.check(symbols),
                imageUploadProcessorMaxOriginSizeMethod.check(symbols),
            ),
        )
        add(
            "ImageUploadHook.ParallelWorker",
            "${symbols[imageParallelUploadWorkerClass]}.${symbols[imageParallelUploadWorkerUploadMethod]}",
            listOf(
                imageParallelUploadWorkerClass.check(symbols),
                imageParallelUploadWorkerUploadMethod.check(symbols),
            ),
        )
    }.build()

    internal override val pointOwners = listOf(
        PointOwner("HighQualityImageHook.ViewCallback", false, listOf(HookFeatureKey.PREFER_HIGH_QUALITY_IMAGE)),
        PointOwner("HighQualityImageHook.SaveTask", false, listOf(HookFeatureKey.PREFER_HIGH_QUALITY_IMAGE)),
        PointOwner("ImageUploadHook.Uploader", false, listOf(HookFeatureKey.PREFER_ORIGINAL_UPLOAD, HookFeatureKey.SAFE_UPLOAD_STRIP_METADATA)),
        PointOwner("ImageUploadHook.Processor", false, listOf(HookFeatureKey.SAFE_UPLOAD_STRIP_METADATA)),
        PointOwner("ImageUploadHook.ParallelWorker", false, listOf(HookFeatureKey.PREFER_ORIGINAL_UPLOAD)),
    )

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        val hasViewCallback = listOf(
            symbols[imageViewDownloadCallbackClass],
            symbols[imageViewDownloadOuterField],
            symbols[imageViewDownloadFailedMethod],
            symbols[imageViewDownloadSucceedMethod],
        ).any { !it.isNullOrBlank() }
        if (hasViewCallback && !isViewCallbackValid(symbols, cl)) return false

        val hasSave = listOf(
            symbols[imageSaveTaskClass],
            symbols[imageSaveTaskDoInBackgroundMethod],
            symbols[imageSaveTaskUrlField],
            symbols[imageSaveTaskHostField],
            symbols[imageSaveControllerActivityField],
            symbols[imageViewerActivityUrlMapMethod],
        ).any { !it.isNullOrBlank() }
        if (hasSave && !isSaveTaskValid(symbols, cl)) return false

        val hasUploader = listOf(
            symbols[imageUploaderClass],
            symbols[imageUploaderUploadInBackgroundMethod],
            symbols[imageUploaderUploadFileOrByteMethod],
        ).any { !it.isNullOrBlank() }
        if (hasUploader && !isUploaderValid(symbols, cl)) return false

        val hasProcessor = listOf(
            symbols[imageUploadProcessorClass],
            symbols[imageUploadProcessorProcessMethod],
            symbols[imageUploadProcessorMaxOriginSizeMethod],
        ).any { !it.isNullOrBlank() }
        if (hasProcessor && !isProcessorValid(symbols, cl)) return false

        val hasParallelWorker = listOf(
            symbols[imageParallelUploadWorkerClass],
            symbols[imageParallelUploadWorkerUploadMethod],
        ).any { !it.isNullOrBlank() }
        if (hasParallelWorker && !isParallelWorkerValid(symbols, cl)) return false

        return true
    }

    private fun isViewCallbackValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        return try {
            val callbackClassName = symbols[imageViewDownloadCallbackClass] ?: return false
            val outerFieldName = symbols[imageViewDownloadOuterField] ?: return false
            val failedMethodName = symbols[imageViewDownloadFailedMethod] ?: return false
            val succeedMethodName = symbols[imageViewDownloadSucceedMethod] ?: return false
            val urlDragClass = ScanReflection.safeFindClass(URL_DRAG_IMAGE_VIEW_CLASS, cl) ?: return false
            val downloadDataClass = ScanReflection.safeFindClass(DOWNLOAD_DATA_CLASS, cl) ?: return false
            val callbackClass = ScanReflection.safeFindClass(callbackClassName, cl) ?: return false
            if (callbackClass.enclosingClass != urlDragClass) return false
            ScanReflection.collectInstanceFields(callbackClass)
                .singleOrNull { it.name == outerFieldName && it.type == urlDragClass } ?: return false
            restoreMethod(
                callbackClass,
                failedMethodName,
                Void.TYPE,
                static = false,
                downloadDataClass,
                Int::class.javaPrimitiveType!!,
                String::class.java,
            ) ?: return false
            restoreMethod(
                callbackClass,
                succeedMethodName,
                Void.TYPE,
                static = false,
                downloadDataClass,
            ) != null
        } catch (_: Throwable) {
            false
        }
    }

    private fun isSaveTaskValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        return try {
            val taskClassName = symbols[imageSaveTaskClass] ?: return false
            val methodName = symbols[imageSaveTaskDoInBackgroundMethod] ?: return false
            val urlFieldName = symbols[imageSaveTaskUrlField] ?: return false
            val hostFieldName = symbols[imageSaveTaskHostField] ?: return false
            val controllerActivityFieldName = symbols[imageSaveControllerActivityField] ?: return false
            val activityMapMethodName = symbols[imageViewerActivityUrlMapMethod] ?: return false

            val taskClass = ScanReflection.safeFindClass(taskClassName, cl) ?: return false
            restoreMethod(taskClass, methodName, String::class.java, static = false, Array<String>::class.java)
                ?: return false
            val taskFields = ScanReflection.collectInstanceFields(taskClass)
            taskFields.singleOrNull { it.name == urlFieldName && it.type == String::class.java } ?: return false
            val hostField = taskFields.singleOrNull { it.name == hostFieldName } ?: return false
            val activityField = ScanReflection.collectInstanceFields(hostField.type).singleOrNull {
                it.name == controllerActivityFieldName &&
                    it.type.name == StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS
            } ?: return false
            activityField.type.declaredMethods.any { method ->
                method.name == activityMapMethodName &&
                    !Modifier.isStatic(method.modifiers) &&
                    method.parameterTypes.isEmpty() &&
                    Map::class.java.isAssignableFrom(method.returnType)
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun isUploaderValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        return try {
            val className = symbols[imageUploaderClass] ?: return false
            val uploaderClass = ScanReflection.safeFindClass(className, cl) ?: return false
            val imageFileInfoClass = ScanReflection.safeFindClass(IMAGE_FILE_INFO_CLASS, cl) ?: return false
            val uploadResultClass = ScanReflection.safeFindClass(IMAGE_UPLOAD_RESULT_CLASS, cl) ?: return false
            val uploadMethodName = symbols[imageUploaderUploadInBackgroundMethod]
            val uploadFileOrByteName = symbols[imageUploaderUploadFileOrByteMethod]
            if (uploadMethodName.isNullOrBlank() && uploadFileOrByteName.isNullOrBlank()) return false
            if (!uploadMethodName.isNullOrBlank()) {
                val uploadMethod = restoreMethod(
                    uploaderClass,
                    uploadMethodName,
                    uploadResultClass,
                    static = false,
                    imageFileInfoClass,
                    Boolean::class.javaPrimitiveType!!,
                    Boolean::class.javaPrimitiveType!!,
                    Int::class.javaPrimitiveType!!,
                    Int::class.javaPrimitiveType!!,
                ) ?: restoreMethod(
                    uploaderClass,
                    uploadMethodName,
                    uploadResultClass,
                    static = false,
                    imageFileInfoClass,
                    Boolean::class.javaPrimitiveType!!,
                    Boolean::class.javaPrimitiveType!!,
                ) ?: return false
                uploadMethod.isAccessible = true
            }
            if (!uploadFileOrByteName.isNullOrBlank()) {
                restoreMethod(
                    uploaderClass,
                    uploadFileOrByteName,
                    uploadResultClass,
                    static = false,
                    String::class.java,
                    ByteArray::class.java,
                    Boolean::class.javaPrimitiveType!!,
                    Boolean::class.javaPrimitiveType!!,
                    Int::class.javaPrimitiveType!!,
                    Int::class.javaPrimitiveType!!,
                ) ?: return false
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun isProcessorValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        return try {
            val className = symbols[imageUploadProcessorClass] ?: return false
            val processName = symbols[imageUploadProcessorProcessMethod] ?: return false
            val processorClass = ScanReflection.safeFindClass(className, cl) ?: return false
            val writeDataClass = ScanReflection.safeFindClass(WRITE_DATA_CLASS, cl) ?: return false
            val imageFileInfoClass = ScanReflection.safeFindClass(IMAGE_FILE_INFO_CLASS, cl) ?: return false
            restoreMethod(
                processorClass,
                processName,
                String::class.java,
                static = false,
                writeDataClass,
                imageFileInfoClass,
                Boolean::class.javaPrimitiveType!!,
            ) ?: return false
            val maxOriginSizeName = symbols[imageUploadProcessorMaxOriginSizeMethod]
            if (!maxOriginSizeName.isNullOrBlank()) {
                restoreMethod(processorClass, maxOriginSizeName, Long::class.javaPrimitiveType!!, static = true)
                    ?: return false
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun isParallelWorkerValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        return try {
            val className = symbols[imageParallelUploadWorkerClass] ?: return false
            val methodName = symbols[imageParallelUploadWorkerUploadMethod] ?: return false
            val workerClass = ScanReflection.safeFindClass(className, cl) ?: return false
            if (!Callable::class.java.isAssignableFrom(workerClass)) return false
            val imageFileInfoClass = ScanReflection.safeFindClass(IMAGE_FILE_INFO_CLASS, cl) ?: return false
            val uploadResultClass = ScanReflection.safeFindClass(IMAGE_UPLOAD_RESULT_CLASS, cl) ?: return false
            restoreMethod(
                workerClass,
                methodName,
                uploadResultClass,
                static = false,
                imageFileInfoClass,
                Boolean::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
            ) != null
        } catch (_: Throwable) {
            false
        }
    }

    private fun restoreMethod(
        owner: Class<*>?,
        name: String?,
        returnType: Class<*>,
        static: Boolean,
        vararg parameters: Class<*>,
    ): Method? {
        if (owner == null || name.isNullOrBlank()) return null
        return MemberAccess.findMethodOrNull(owner, name, *parameters)
            ?.takeIf { it.returnType == returnType && Modifier.isStatic(it.modifiers) == static }
            ?.apply { isAccessible = true }
    }
}
