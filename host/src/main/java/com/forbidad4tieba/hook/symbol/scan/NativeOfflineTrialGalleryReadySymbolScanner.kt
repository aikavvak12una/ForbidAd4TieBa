package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialGalleryReady
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLongViewer
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialOriginalAction
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Modifier
import org.json.JSONObject

internal object NativeOfflineTrialGalleryReadySymbolScanner {
    private const val TAG = "NativeOfflineTrial.GalleryReady"

    fun scan(loader: ClassLoader, logger: ScanLogger?, longViewer: String): String? = ScanDexQueries.query(TAG, logger) { bridge ->
        val photo = NativeOfflineTrialOriginalAction.PHOTO
        val drag = NativeOfflineTrialGalleryReady.DRAG
        val encodedImage = "com.baidu.adp.widget.ImageView.BdImage"
        val setters = bridge.getClassData(photo)?.methods.orEmpty().filter { method ->
            method.returnTypeName == "void" && !Modifier.isStatic(method.modifiers) &&
                method.paramTypeNames == listOf(encodedImage) &&
                method.invokes.any { it.declaredClassName == encodedImage && it.methodName == "getByteData" && it.returnTypeName == "byte[]" } &&
                method.invokes.any { it.declaredClassName == drag && it.methodName == "setLoadBigImage" && it.paramTypeNames == listOf("boolean") } &&
                method.invokes.any { it.declaredClassName == drag && it.methodName == "setImageData" } &&
                method.invokes.any { it.declaredClassName == drag && it.methodName == NativeOfflineTrialGalleryReady.CALLBACK_SETTER }
        }
        val bound = uniqueSemanticCandidate("$TAG.BitmapBinding", setters, logger) ?: return@query null
        val encoded = uniqueSemanticCandidate("$TAG.BitmapBytes", setters.flatMap { setter ->
            setter.invokes.filter {
                it.declaredClassName == drag && it.methodName == "setImageData" &&
                    it.paramTypeNames == listOf("android.graphics.Bitmap", "byte[]")
            }.flatMap { it.usingFields }.filter { it.usingType.isWrite() }.map { it.field }.filter {
                it.declaredClassName == drag && it.typeName == "byte[]" && !Modifier.isStatic(it.modifiers)
            }
        }.distinctBy { it.descriptor }, logger) ?: return@query null
        JSONObject().put("bound", bound.methodName).put("encoded", encoded.fieldName).toString().also {
            NativeOfflineTrialGalleryReady(loader, it, NativeOfflineTrialLongViewer(loader, longViewer))
        }
    }
}
