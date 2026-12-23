package com.forbidad4tieba.hook.symbol.scan

import android.content.Context
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.contract.ImageMediaContract
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.FieldUsingType
import java.lang.reflect.Modifier
import java.util.concurrent.Callable

internal object ImageMediaSymbolScanner {
    private const val FILE_HELPER_CLASS = "com.baidu.tbadk.core.util.FileHelper"
    private const val BITMAP_HELPER_CLASS = "com.baidu.tbadk.core.util.BitmapHelper"
    private const val URL_DRAG_IMAGE_VIEW_CLASS = "com.baidu.tbadk.coreExtra.view.UrlDragImageView"
    private const val DOWNLOAD_DATA_CLASS = "com.baidu.tbadk.download.DownloadData"
    private const val WRITE_DATA_CLASS = "com.baidu.tbadk.coreExtra.data.WriteData"
    private const val IMAGE_FILE_INFO_CLASS = "com.baidu.tbadk.img.ImageFileInfo"
    private const val IMAGE_UPLOAD_RESULT_CLASS = "com.baidu.tbadk.img.ImageUploadResult"
    private const val IMAGE_UPLOADER_CLASS = "com.baidu.tbadk.img.ImageUploader"
    private const val ORIGIN_LONG_ANCHOR = "原始·长图"
    private const val ORIGIN_IMAGE_ANCHOR = "原始·图"

    fun scan(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        scanSubStepInto("ImageMedia.ViewDownloadCallback", logger, output) { staged ->
            scanViewDownloadCallback(cl, logger, staged)
        }
        scanSubStepInto("ImageMedia.SaveTask", logger, output) { staged ->
            scanViewerSaveTask(cl, logger, staged)
        }
        scanSubStepInto("ImageMedia.Uploader", logger, output) { staged ->
            scanStableUploader(cl, logger, staged)
        }
        scanSubStepInto("ImageMedia.UploadPipeline", logger, output) { staged ->
            scanUploadPipeline(cl, logger, staged)
        }
    }

    private fun scanViewDownloadCallback(
        cl: ClassLoader,
        logger: ScanLogger?,
        output: HookSymbolsBuilder,
    ) {
        val urlDragClass = ScanReflection.safeFindClass(URL_DRAG_IMAGE_VIEW_CLASS, cl) ?: run {
            log(logger, "imageMedia.viewCallback: class not found: $URL_DRAG_IMAGE_VIEW_CLASS")
            return
        }
        val downloadDataClass = ScanReflection.safeFindClass(DOWNLOAD_DATA_CLASS, cl) ?: run {
            log(logger, "imageMedia.viewCallback: class not found: $DOWNLOAD_DATA_CLASS")
            return
        }
        val failedData = ScanDexQueries.query("ImageMedia.ViewDownloadCallback.Dex", logger) { bridge ->
            val candidates = bridge.findMethod(
                FindMethod.create()
                    .searchPackages(URL_DRAG_IMAGE_VIEW_CLASS.substringBeforeLast('.'))
                    .matcher(
                        MethodMatcher.create()
                            .name("onFileDownloadFailed")
                            .returnType("void")
                            .paramTypes(DOWNLOAD_DATA_CLASS, "int", "java.lang.String"),
                    ),
            ).filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    ScanReflection.safeFindClass(method.declaredClassName, cl)?.let { callbackClass ->
                        callbackClass.enclosingClass == urlDragClass &&
                            ScanReflection.collectInstanceFields(callbackClass)
                                .count { it.type == urlDragClass } == 1
                    } == true
            }.distinctBy { it.descriptor }
            uniqueSemanticCandidate("ImageMedia.ViewDownloadCallback.Failed", candidates, logger)
        } ?: return

        val callbackClass = ScanReflection.safeFindClass(failedData.declaredClassName, cl) ?: return
        if (callbackClass.enclosingClass != urlDragClass) return
        val outerField = ScanReflection.collectInstanceFields(callbackClass)
            .singleOrNull { it.type == urlDragClass } ?: return
        val failedMethod = callbackClass.declaredMethods.singleOrNull { method ->
            method.name == "onFileDownloadFailed" &&
                !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.contentEquals(
                    arrayOf(downloadDataClass, Int::class.javaPrimitiveType, String::class.java),
                )
        } ?: return
        val succeedMethod = callbackClass.declaredMethods.singleOrNull { method ->
            method.name == "onFileDownloadSucceed" &&
                !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.contentEquals(arrayOf(downloadDataClass))
        } ?: return

        output[ImageMediaContract.imageViewDownloadCallbackClass] = callbackClass.name
        output[ImageMediaContract.imageViewDownloadOuterField] = outerField.name
        output[ImageMediaContract.imageViewDownloadFailedMethod] = failedMethod.name
        output[ImageMediaContract.imageViewDownloadSucceedMethod] = succeedMethod.name
        log(
            logger,
            "imageMedia.viewCallback matched: ${callbackClass.name}." +
                "{${failedMethod.name},${succeedMethod.name}}[${outerField.name}]",
        )
    }

    private fun scanViewerSaveTask(
        cl: ClassLoader,
        logger: ScanLogger?,
        output: HookSymbolsBuilder,
    ) {
        val fileHelperClass = ScanReflection.safeFindClass(FILE_HELPER_CLASS, cl) ?: run {
            log(logger, "imageMedia.saveTask: class not found: $FILE_HELPER_CLASS")
            return
        }
        val copyImageMethod = fileHelperClass.declaredMethods.singleOrNull { method ->
            method.name == "copyImageFile" &&
                Modifier.isStatic(method.modifiers) &&
                method.returnType == Int::class.javaPrimitiveType &&
                method.parameterTypes.contentEquals(
                    arrayOf(String::class.java, String::class.java, Context::class.java),
                )
        } ?: run {
            log(logger, "imageMedia.saveTask: FileHelper.copyImageFile missing")
            return
        }
        val saveImageMethod = fileHelperClass.declaredMethods.singleOrNull { method ->
            method.name == "saveImageFileByUser" &&
                Modifier.isStatic(method.modifiers) &&
                method.returnType == Int::class.javaPrimitiveType &&
                method.parameterTypes.contentEquals(
                    arrayOf(String::class.java, ByteArray::class.java, Context::class.java),
                )
        } ?: run {
            log(logger, "imageMedia.saveTask: FileHelper.saveImageFileByUser missing")
            return
        }

        val saveTaskData = ScanDexQueries.query("ImageMedia.SaveTask.Dex", logger) { bridge ->
            val copyData = bridge.getMethodData(copyImageMethod) ?: return@query null
            val saveDescriptor = bridge.getMethodData(saveImageMethod)?.descriptor ?: return@query null
            val candidates = copyData.callers.filter { caller ->
                !Modifier.isStatic(caller.modifiers) &&
                    caller.declaredClassName.startsWith("com.baidu.tieba.") &&
                    caller.returnTypeName == "java.lang.String" &&
                    caller.paramTypeNames == listOf("java.lang.String[]") &&
                    caller.invokes.any { it.descriptor == saveDescriptor }
            }.distinctBy { it.descriptor }
            uniqueSemanticCandidate("ImageMedia.SaveTask.DoInBackground", candidates, logger)
        } ?: return

        val saveTaskClassName = saveTaskData.declaredClassName
        val saveTaskClass = ScanReflection.safeFindClass(saveTaskClassName, cl) ?: return
        val doInBackgroundMethod = runCatching { saveTaskData.getMethodInstance(cl) }.getOrNull()
            ?.takeIf {
                it.declaringClass == saveTaskClass &&
                    !Modifier.isStatic(it.modifiers) &&
                    it.returnType == String::class.java &&
                    it.parameterTypes.contentEquals(arrayOf(Array<String>::class.java))
            } ?: return

        val urlField = uniqueSemanticCandidate(
            "ImageMedia.SaveTask.UrlField",
            saveTaskData.instanceFields(saveTaskClassName, "java.lang.String", FieldUsingType.Read),
            logger,
        ) ?: return

        val activityUrlMapMethod = uniqueSemanticCandidate(
            "ImageMedia.SaveTask.ActivityUrlMapMethod",
            saveTaskData.invokes.filter { invoked ->
                !Modifier.isStatic(invoked.modifiers) &&
                    invoked.declaredClassName == StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS &&
                    invoked.returnTypeName == "java.util.Map" &&
                    invoked.paramTypeNames.isEmpty()
            }.distinctBy { it.descriptor },
            logger,
        ) ?: return

        val readFields = saveTaskData.usingFields
            .filter { it.usingType == FieldUsingType.Read }
            .map { it.field }
            .filter { !Modifier.isStatic(it.modifiers) }
            .distinctBy { it.descriptor }

        val hostToActivityPairs = readFields
            .filter { it.declaredClassName == saveTaskClassName && it.typeName != "java.lang.String" && it.typeName != "byte[]" }
            .flatMap { hostField ->
                val directActivityFields = readFields.filter { activityField ->
                    activityField.declaredClassName == hostField.typeName &&
                        activityField.typeName == StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS
                }
                val accessorActivityFields = saveTaskData.invokes
                    .filter { invoked ->
                        Modifier.isStatic(invoked.modifiers) &&
                            invoked.declaredClassName == hostField.typeName &&
                            invoked.returnTypeName == StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS &&
                            invoked.paramTypeNames == listOf(hostField.typeName)
                    }
                    .flatMap { accessor ->
                        accessor.usingFields
                            .filter { it.usingType == FieldUsingType.Read }
                            .map { it.field }
                            .filter { activityField ->
                                !Modifier.isStatic(activityField.modifiers) &&
                                    activityField.declaredClassName == hostField.typeName &&
                                    activityField.typeName == StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS
                            }
                    }
                (directActivityFields + accessorActivityFields)
                    .distinctBy { it.descriptor }
                    .map { activityField -> hostField to activityField }
            }
        val (hostField, controllerActivityField) = uniqueSemanticCandidate(
            "ImageMedia.SaveTask.ControllerLink",
            hostToActivityPairs,
            logger,
        ) ?: return

        val urlRef = ScanReflection.collectInstanceFields(saveTaskClass)
            .singleOrNull { it.name == urlField.fieldName && it.type == String::class.java } ?: return
        val hostRef = ScanReflection.collectInstanceFields(saveTaskClass)
            .singleOrNull { it.name == hostField.fieldName && it.type.name == hostField.typeName } ?: return
        val controllerActivityRef = ScanReflection.collectInstanceFields(hostRef.type)
            .singleOrNull {
                it.name == controllerActivityField.fieldName &&
                    it.type.name == StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS
            } ?: return
        val activityClass = controllerActivityRef.type
        val activityMapRef = activityClass.declaredMethods.singleOrNull { method ->
            method.name == activityUrlMapMethod.methodName &&
                !Modifier.isStatic(method.modifiers) &&
                method.parameterTypes.isEmpty() &&
                Map::class.java.isAssignableFrom(method.returnType)
        } ?: return

        output[ImageMediaContract.imageSaveTaskClass] = saveTaskClass.name
        output[ImageMediaContract.imageSaveTaskDoInBackgroundMethod] = doInBackgroundMethod.name
        output[ImageMediaContract.imageSaveTaskUrlField] = urlRef.name
        output[ImageMediaContract.imageSaveTaskHostField] = hostRef.name
        output[ImageMediaContract.imageSaveControllerActivityField] = controllerActivityRef.name
        output[ImageMediaContract.imageViewerActivityUrlMapMethod] = activityMapRef.name
        log(
            logger,
            "imageMedia.saveTask matched: ${saveTaskClass.name}.${doInBackgroundMethod.name} " +
                "fields=[${urlRef.name},${hostRef.name}->${controllerActivityRef.name}] map=${activityMapRef.name}",
        )
    }

    private fun scanStableUploader(
        cl: ClassLoader,
        logger: ScanLogger?,
        output: HookSymbolsBuilder,
    ) {
        val uploaderClass = ScanReflection.safeFindClass(IMAGE_UPLOADER_CLASS, cl) ?: run {
            log(logger, "imageMedia.uploader: class not found: $IMAGE_UPLOADER_CLASS")
            return
        }
        val imageFileInfoClass = ScanReflection.safeFindClass(IMAGE_FILE_INFO_CLASS, cl) ?: return
        val uploadResultClass = ScanReflection.safeFindClass(IMAGE_UPLOAD_RESULT_CLASS, cl) ?: return
        val methods = uploaderClass.declaredMethods
        val uploadInBackground = methods.singleOrNull { method ->
            method.name == "uploadInBackground" &&
                !Modifier.isStatic(method.modifiers) &&
                method.returnType == uploadResultClass &&
                method.parameterTypes.contentEquals(
                    arrayOf(
                        imageFileInfoClass,
                        Boolean::class.javaPrimitiveType,
                        Boolean::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                    ),
                )
        } ?: methods.singleOrNull { method ->
            method.name == "uploadInBackground" &&
                !Modifier.isStatic(method.modifiers) &&
                method.returnType == uploadResultClass &&
                method.parameterTypes.contentEquals(
                    arrayOf(
                        imageFileInfoClass,
                        Boolean::class.javaPrimitiveType,
                        Boolean::class.javaPrimitiveType,
                    ),
                )
        }
        val uploadFileOrByte = methods.singleOrNull { method ->
            method.name == "uploadFileOrByteInBackground" &&
                !Modifier.isStatic(method.modifiers) &&
                method.returnType == uploadResultClass &&
                method.parameterTypes.contentEquals(
                    arrayOf(
                        String::class.java,
                        ByteArray::class.java,
                        Boolean::class.javaPrimitiveType,
                        Boolean::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                    ),
                )
        }
        if (uploadInBackground == null && uploadFileOrByte == null) return
        output[ImageMediaContract.imageUploaderClass] = uploaderClass.name
        output[ImageMediaContract.imageUploaderUploadInBackgroundMethod] = uploadInBackground?.name
        output[ImageMediaContract.imageUploaderUploadFileOrByteMethod] = uploadFileOrByte?.name
        log(
            logger,
            "imageMedia.uploader matched: ${uploaderClass.name}.{${uploadInBackground?.name},${uploadFileOrByte?.name}}",
        )
    }

    private fun scanUploadPipeline(
        cl: ClassLoader,
        logger: ScanLogger?,
        output: HookSymbolsBuilder,
    ) {
        val writeDataClass = ScanReflection.safeFindClass(WRITE_DATA_CLASS, cl) ?: return
        val imageFileInfoClass = ScanReflection.safeFindClass(IMAGE_FILE_INFO_CLASS, cl) ?: return
        val uploadResultClass = ScanReflection.safeFindClass(IMAGE_UPLOAD_RESULT_CLASS, cl) ?: return

        val processData = ScanDexQueries.query("ImageMedia.UploadProcessor.Process", logger) { bridge ->
            val candidates = bridge.findMethod(
                FindMethod.create()
                    .searchPackages("com.baidu.tieba")
                    .matcher(
                        MethodMatcher.create()
                            .returnType("java.lang.String")
                            .paramTypes(WRITE_DATA_CLASS, IMAGE_FILE_INFO_CLASS, "boolean")
                            .usingStrings(listOf(ORIGIN_LONG_ANCHOR, ORIGIN_IMAGE_ANCHOR), StringMatchType.Equals),
                    ),
            ).filter { !Modifier.isStatic(it.modifiers) }.distinctBy { it.descriptor }
            uniqueSemanticCandidate("ImageMedia.UploadProcessor.Process", candidates, logger)
        } ?: return

        val processorClassName = processData.declaredClassName
        val processorClass = ScanReflection.safeFindClass(processorClassName, cl) ?: return
        val processMethod = runCatching { processData.getMethodInstance(cl) }.getOrNull()
            ?.takeIf {
                it.declaringClass == processorClass &&
                    !Modifier.isStatic(it.modifiers) &&
                    it.returnType == String::class.java &&
                    it.parameterTypes.contentEquals(
                        arrayOf(writeDataClass, imageFileInfoClass, Boolean::class.javaPrimitiveType),
                    )
            } ?: return

        val processorMethods = ScanDexQueries.methods(processorClassName, logger)
        val prepareOriginData = uniqueSemanticCandidate(
            "ImageMedia.UploadProcessor.PrepareOrigin",
            processorMethods.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnTypeName == "java.lang.String" &&
                    method.paramTypeNames == listOf("java.lang.String", "boolean") &&
                    method.calls(BITMAP_HELPER_CLASS, "readPictureDegree") &&
                    method.calls(FILE_HELPER_CLASS, "getFileSize")
            }.distinctBy { it.descriptor },
            logger,
        )
        val maxOriginSizeData = prepareOriginData?.let { originMethod ->
            uniqueSemanticCandidate(
                "ImageMedia.UploadProcessor.MaxOriginSize",
                originMethod.invokes.filter { invoked ->
                    invoked.declaredClassName == processorClassName &&
                        Modifier.isStatic(invoked.modifiers) &&
                        invoked.returnTypeName == "long" &&
                        invoked.paramTypeNames.isEmpty()
                }.distinctBy { it.descriptor },
                logger,
            )
        }
        val maxOriginSizeMethod = maxOriginSizeData?.let { data ->
            runCatching { data.getMethodInstance(cl) }.getOrNull()
                ?.takeIf {
                    it.declaringClass == processorClass &&
                        Modifier.isStatic(it.modifiers) &&
                        it.returnType == Long::class.javaPrimitiveType &&
                        it.parameterTypes.isEmpty()
                }
        }

        output[ImageMediaContract.imageUploadProcessorClass] = processorClass.name
        output[ImageMediaContract.imageUploadProcessorProcessMethod] = processMethod.name
        output[ImageMediaContract.imageUploadProcessorMaxOriginSizeMethod] = maxOriginSizeMethod?.name

        val parallelWorkerData = ScanDexQueries.query("ImageMedia.ParallelUploadWorker", logger) { bridge ->
            val processMethodData = bridge.getMethodData(processMethod) ?: return@query null
            val candidates = processMethodData.callers.filter { caller ->
                !Modifier.isStatic(caller.modifiers) &&
                    caller.declaredClassName.startsWith("com.baidu.tieba.") &&
                    caller.returnTypeName == IMAGE_UPLOAD_RESULT_CLASS &&
                    caller.paramTypeNames == listOf(IMAGE_FILE_INFO_CLASS, "boolean", "boolean") &&
                    ScanReflection.safeFindClass(caller.declaredClassName, cl)
                        ?.let { Callable::class.java.isAssignableFrom(it) } == true
            }.distinctBy { it.descriptor }
            uniqueSemanticCandidate("ImageMedia.ParallelUploadWorker", candidates, logger)
        }
        val parallelWorkerMethod = parallelWorkerData?.let { data ->
            runCatching { data.getMethodInstance(cl) }.getOrNull()
                ?.takeIf {
                    !Modifier.isStatic(it.modifiers) &&
                        Callable::class.java.isAssignableFrom(it.declaringClass) &&
                        it.returnType == uploadResultClass &&
                        it.parameterTypes.contentEquals(
                            arrayOf(
                                imageFileInfoClass,
                                Boolean::class.javaPrimitiveType,
                                Boolean::class.javaPrimitiveType,
                            ),
                        )
                }
        }
        if (parallelWorkerMethod != null) {
            output[ImageMediaContract.imageParallelUploadWorkerClass] = parallelWorkerMethod.declaringClass.name
            output[ImageMediaContract.imageParallelUploadWorkerUploadMethod] = parallelWorkerMethod.name
        }
        log(
            logger,
            "imageMedia.uploadPipeline matched: processor=${processorClass.name}." +
                "{${processMethod.name},${maxOriginSizeMethod?.name}} " +
                "worker=${parallelWorkerMethod?.declaringClass?.name}.${parallelWorkerMethod?.name}",
        )
    }

    private fun log(logger: ScanLogger?, line: String) {
        HookSymbolScanDiagnostics.log(logger, line)
    }
}
