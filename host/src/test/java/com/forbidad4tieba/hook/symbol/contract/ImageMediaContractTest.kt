package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.canonicalNativeOfflineImageKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import javax.tools.ToolProvider
import org.junit.Test

class ImageMediaContractTest {
    @Test
    fun capabilitiesReportFullPartialAndDisabledStates() {
        val empty = HookSymbolsBuilder().build()
        val emptyCaps = ImageMediaContract.capabilities(empty)
        assertEquals(HookFeatureState.DISABLED, emptyCaps[HookFeatureKey.PREFER_HIGH_QUALITY_IMAGE]?.state)
        assertEquals(HookFeatureState.DISABLED, emptyCaps[HookFeatureKey.PREFER_ORIGINAL_UPLOAD]?.state)
        assertEquals(HookFeatureState.DISABLED, emptyCaps[HookFeatureKey.SAFE_UPLOAD_STRIP_METADATA]?.state)

        val full = HookSymbolsBuilder().apply {
            this[OriginalImageContract.origImageUrlDragImageViewClass] = "a.Drag"
            this[OriginalImageContract.origImageDirectStartMethod] = "start"
            this[OriginalImageContract.origImageAssistDataMethod] = "assist"
            this[OriginalImageContract.origImageDataClass] = "a.Data"
            this[OriginalImageContract.origImageOriginalUrlField] = "originalUrl"
            this[ImageMediaContract.imageViewDownloadCallbackClass] = "a.Drag\$Callback"
            this[ImageMediaContract.imageViewDownloadOuterField] = "outer"
            this[ImageMediaContract.imageViewDownloadFailedMethod] = "onFileDownloadFailed"
            this[ImageMediaContract.imageViewDownloadSucceedMethod] = "onFileDownloadSucceed"
            this[ImageMediaContract.imageSaveTaskClass] = "a.SaveTask"
            this[ImageMediaContract.imageSaveTaskDoInBackgroundMethod] = "doInBackground"
            this[ImageMediaContract.imageSaveTaskUrlField] = "url"
            this[ImageMediaContract.imageSaveTaskHostField] = "host"
            this[ImageMediaContract.imageSaveControllerActivityField] = "activity"
            this[ImageMediaContract.imageViewerActivityUrlMapMethod] = "getMap"
            this[ImageMediaContract.imageUploaderClass] = "com.baidu.tbadk.img.ImageUploader"
            this[ImageMediaContract.imageUploaderUploadInBackgroundMethod] = "uploadInBackground"
            this[ImageMediaContract.imageUploaderUploadFileOrByteMethod] = "uploadFileOrByteInBackground"
            this[ImageMediaContract.imageUploadProcessorClass] = "a.Processor"
            this[ImageMediaContract.imageUploadProcessorProcessMethod] = "process"
            this[ImageMediaContract.imageUploadProcessorMaxOriginSizeMethod] = "maxOriginSize"
            this[ImageMediaContract.imageParallelUploadWorkerClass] = "a.Parallel"
            this[ImageMediaContract.imageParallelUploadWorkerUploadMethod] = "upload"
        }.build()
        val fullCaps = ImageMediaContract.capabilities(full)
        assertEquals(HookFeatureState.FULL, fullCaps[HookFeatureKey.PREFER_HIGH_QUALITY_IMAGE]?.state)
        assertEquals(HookFeatureState.FULL, fullCaps[HookFeatureKey.PREFER_ORIGINAL_UPLOAD]?.state)
        assertEquals(HookFeatureState.FULL, fullCaps[HookFeatureKey.SAFE_UPLOAD_STRIP_METADATA]?.state)

        val missingViewCallback = HookSymbolsBuilder().apply {
            this[OriginalImageContract.origImageUrlDragImageViewClass] = "a.Drag"
            this[OriginalImageContract.origImageDirectStartMethod] = "start"
            this[OriginalImageContract.origImageAssistDataMethod] = "assist"
            this[OriginalImageContract.origImageDataClass] = "a.Data"
            this[OriginalImageContract.origImageOriginalUrlField] = "originalUrl"
            val viewOnly = ImageMediaContract.capabilities(build()).getValue(HookFeatureKey.PREFER_HIGH_QUALITY_IMAGE)
            assertEquals(HookFeatureState.DISABLED, viewOnly.state)
            assertTrue("imageViewDownloadFailedMethod" in viewOnly.missingCritical)
            this[ImageMediaContract.imageSaveTaskClass] = "a.SaveTask"
            this[ImageMediaContract.imageSaveTaskDoInBackgroundMethod] = "doInBackground"
            this[ImageMediaContract.imageSaveTaskUrlField] = "url"
            this[ImageMediaContract.imageSaveTaskHostField] = "host"
            this[ImageMediaContract.imageSaveControllerActivityField] = "activity"
            this[ImageMediaContract.imageViewerActivityUrlMapMethod] = "getMap"
        }.build()
        val missingCallbackCaps = ImageMediaContract.capabilities(missingViewCallback)
        assertEquals(HookFeatureState.PARTIAL, missingCallbackCaps[HookFeatureKey.PREFER_HIGH_QUALITY_IMAGE]?.state)
        assertTrue(missingCallbackCaps[HookFeatureKey.PREFER_HIGH_QUALITY_IMAGE]?.missingCritical.isNullOrEmpty())

        val heicDisplay = "https://tiebapic.baidu.com/forum/w%3D720/sign=aaa/0123456789abcdef0123456789abcdef.heic?tbpicau=1"
        val heicOrig = "https://tiebapic.baidu.com/forum/pic/item/0123456789abcdef0123456789abcdef.heic"
        assertEquals(
            canonicalNativeOfflineImageKey(heicDisplay, null),
            canonicalNativeOfflineImageKey(heicDisplay, heicOrig),
        )
    }

    @Test
    fun safeUploadRequiresBothPayloadPathsButCanUseTheDefaultSizeLimit() {
        val symbols = HookSymbolsBuilder()
        fun status() = ImageMediaContract.capabilities(symbols.build()).getValue(HookFeatureKey.SAFE_UPLOAD_STRIP_METADATA)
        symbols[ImageMediaContract.imageUploadProcessorClass] = "a.Processor"
        symbols[ImageMediaContract.imageUploadProcessorProcessMethod] = "process"
        assertEquals(HookFeatureState.DISABLED, status().state)
        assertTrue("imageUploaderUploadFileOrByteMethod" in status().missingCritical)

        symbols[ImageMediaContract.imageUploaderClass] = "com.baidu.tbadk.img.ImageUploader"
        symbols[ImageMediaContract.imageUploaderUploadFileOrByteMethod] = "uploadFileOrByteInBackground"
        assertEquals(HookFeatureState.PARTIAL, status().state)
        assertEquals(listOf("imageUploadProcessorMaxOriginSizeMethod"), status().missingOptional)

        symbols[ImageMediaContract.imageUploadProcessorProcessMethod] = null
        assertEquals(HookFeatureState.DISABLED, status().state)
        assertTrue("imageUploadProcessorProcessMethod" in status().missingCritical)
    }

    @Test
    fun cacheValidationAndSymbolResolutionCheckCallbackOwnershipAnd3ArgUploaderFallback() {
        fixtureClassLoader().use { cl ->
            val validSymbols = HookSymbolsBuilder().apply {
                this[OriginalImageContract.origImageUrlDragImageViewClass] = "com.baidu.tbadk.coreExtra.view.UrlDragImageView"
                this[OriginalImageContract.origImageDirectStartMethod] = "directStart"
                this[OriginalImageContract.origImageAssistDataMethod] = "getmAssistUrlData"
                this[OriginalImageContract.origImageDataClass] = "com.baidu.tbadk.coreExtra.view.ImageUrlData"
                this[OriginalImageContract.origImageOriginalUrlField] = "originalUrl"
                this[ImageMediaContract.imageViewDownloadCallbackClass] =
                    "com.baidu.tbadk.coreExtra.view.UrlDragImageView\$InnerCallback"
                this[ImageMediaContract.imageViewDownloadOuterField] = "outer"
                this[ImageMediaContract.imageViewDownloadFailedMethod] = "onFileDownloadFailed"
                this[ImageMediaContract.imageViewDownloadSucceedMethod] = "onFileDownloadSucceed"
                this[ImageMediaContract.imageUploaderClass] = "com.baidu.tbadk.img.ImageUploader"
                this[ImageMediaContract.imageUploaderUploadInBackgroundMethod] = "uploadInBackground"
            }.build()

            assertTrue(ImageMediaContract.isCacheValid(validSymbols, cl))
            val hqTargets = ImageMediaContract.resolveHighQualityImageSymbols(cl, validSymbols)
            assertNotNull(hqTargets)
            assertNotNull(hqTargets!!.urlDragDownloadFailedMethod)
            assertNotNull(hqTargets.urlDragDownloadSucceedMethod)
            assertNotNull(hqTargets.urlDragDownloadOuterField)

            val uploadTargets = ImageMediaContract.resolveImageUploadSymbols(cl, validSymbols)
            assertNotNull(uploadTargets)
            assertNotNull(uploadTargets!!.uploaderUploadInBackground3Method)

            val unownedCallbackSymbols = HookSymbolsBuilder().apply {
                this[ImageMediaContract.imageViewDownloadCallbackClass] =
                    "com.baidu.tbadk.coreExtra.view.UnownedCallback"
                this[ImageMediaContract.imageViewDownloadOuterField] = "outer"
                this[ImageMediaContract.imageViewDownloadFailedMethod] = "onFileDownloadFailed"
                this[ImageMediaContract.imageViewDownloadSucceedMethod] = "onFileDownloadSucceed"
            }.build()
            assertFalse(ImageMediaContract.isCacheValid(unownedCallbackSymbols, cl))
        }
    }

    private fun fixtureClassLoader(): URLClassLoader {
        val root = Files.createTempDirectory("image-media-contract-fixture-").toFile()
        Runtime.getRuntime().addShutdownHook(Thread { root.deleteRecursively() })
        val src = File(root, "src").apply { check(mkdirs()) }
        val out = File(root, "classes").apply { check(mkdirs()) }
        val sources = mapOf(
            "com/baidu/tbadk/download/DownloadData.java" to """
                package com.baidu.tbadk.download;
                public class DownloadData { public String getPath() { return ""; } }
            """,
            "com/baidu/tbadk/coreExtra/view/ImageUrlData.java" to """
                package com.baidu.tbadk.coreExtra.view;
                public class ImageUrlData { public String originalUrl; public String imageUrl; }
            """,
            "com/baidu/tbadk/coreExtra/view/UrlDragImageView.java" to """
                package com.baidu.tbadk.coreExtra.view;
                import com.baidu.tbadk.download.DownloadData;
                public class UrlDragImageView {
                    public void directStart(String md5) {}
                    public ImageUrlData getmAssistUrlData() { return null; }
                    public static class InnerCallback {
                        public UrlDragImageView outer;
                        public void onFileDownloadFailed(DownloadData data, int code, String msg) {}
                        public void onFileDownloadSucceed(DownloadData data) {}
                    }
                }
            """,
            "com/baidu/tbadk/coreExtra/view/UnownedCallback.java" to """
                package com.baidu.tbadk.coreExtra.view;
                import com.baidu.tbadk.download.DownloadData;
                public class UnownedCallback {
                    public UrlDragImageView outer;
                    public void onFileDownloadFailed(DownloadData data, int code, String msg) {}
                    public void onFileDownloadSucceed(DownloadData data) {}
                }
            """,
            "com/baidu/tbadk/img/ImageFileInfo.java" to """
                package com.baidu.tbadk.img;
                public class ImageFileInfo {}
            """,
            "com/baidu/tbadk/img/ImageUploadResult.java" to """
                package com.baidu.tbadk.img;
                public class ImageUploadResult {
                    public static int INTER_ERROR_FILE_ERROR = -1;
                    public int error_code;
                    public Object picInfo;
                }
            """,
            "com/baidu/tbadk/img/ImageUploader.java" to """
                package com.baidu.tbadk.img;
                public class ImageUploader {
                    public ImageUploadResult uploadInBackground(ImageFileInfo info, boolean orig, boolean retry) {
                        return null;
                    }
                }
            """,
        )
        val files = sources.map { (path, content) ->
            File(src, path).apply {
                parentFile?.mkdirs()
                writeText(content.trimIndent())
            }
        }
        assertEquals(
            0,
            requireNotNull(ToolProvider.getSystemJavaCompiler()).run(
                null,
                null,
                null,
                "-proc:none",
                "-d",
                out.absolutePath,
                *files.map { it.absolutePath }.toTypedArray(),
            ),
        )
        return URLClassLoader(arrayOf(out.toURI().toURL()), javaClass.classLoader)
    }
}
