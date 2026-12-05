package com.forbidad4tieba.hook.symbol.model

import android.graphics.Bitmap
import android.net.Uri
import android.widget.ImageView
import com.forbidad4tieba.hook.symbol.scan.ScanDexQueries
import com.forbidad4tieba.hook.symbol.scan.uniqueSemanticCandidate
import java.lang.reflect.Modifier
import org.json.JSONObject

class NativeOfflineTrialAvatarSource internal constructor(cl: ClassLoader, descriptor: String) {
    class Lease internal constructor(val bitmap: Bitmap, private val owner: AutoCloseable) : AutoCloseable {
        override fun close() = owner.close()
    }

    private val fields = JSONObject(descriptor)
    private val view = cl.loadClass(TB_IMAGE).asSubclass(ImageView::class.java)
    private val info = cl.loadClass(IMAGE_INFO)
    private val staticBitmap = cl.loadClass("com.facebook.imagepipeline.image.CloseableStaticBitmap").asSubclass(info)
    private val reference = cl.loadClass("com.facebook.common.references.CloseableReference").asSubclass(AutoCloseable::class.java)
    val loaded = view.getDeclaredMethod(fields.getString("loaded"), info).apply {
        require(returnType == Void.TYPE && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
        isAccessible = true
    }
    private val config = view.getMethod("getImageConfig").apply { require(!Modifier.isStatic(modifiers)) }
    private val source = config.returnType.getDeclaredMethod(fields.getString("uri")).apply {
        require(returnType == Uri::class.java && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
        isAccessible = true
    }
    private val retain = staticBitmap.getMethod("cloneUnderlyingBitmapReference").apply {
        require(returnType == reference && !Modifier.isStatic(modifiers))
    }
    private val get = reference.getMethod("get").apply { require(returnType == Any::class.java && !Modifier.isStatic(modifiers)) }

    fun source(view: ImageView): String? = config.invoke(view)?.let { source.invoke(it)?.toString() }

    fun retainStaticBitmap(value: Any?): Lease? {
        if (!staticBitmap.isInstance(value)) return null
        val owner = retain.invoke(value) as? AutoCloseable ?: return null
        var leased = false
        try {
            val bitmap = get.invoke(owner) as? Bitmap ?: return null
            if (bitmap.isRecycled || bitmap.width !in 1..256 || bitmap.height !in 1..256) return null
            return Lease(bitmap, owner).also { leased = true }
        } finally {
            if (!leased) owner.close()
        }
    }

    internal companion object {
        private const val TB_IMAGE = "com.baidu.tbadk.widget.image.TbImage"
        private const val IMAGE_INFO = "com.facebook.imagepipeline.image.ImageInfo"

        fun scan(cl: ClassLoader, logger: ScanLogger?): String? = ScanDexQueries.query("NativeOfflineTrial.AvatarSource", logger) { bridge ->
            val loaded = uniqueSemanticCandidate("NativeOfflineTrial.AvatarSource.Loaded",
                bridge.getClassData(TB_IMAGE)?.methods.orEmpty().filter { method ->
                    method.returnTypeName == "void" && method.paramTypeNames == listOf(IMAGE_INFO) &&
                        !Modifier.isStatic(method.modifiers) && "showSuccess" in method.usingStrings &&
                        method.invokes.any { it.declaredClassName == IMAGE_INFO && it.methodName == "getQualityInfo" }
                }, logger) ?: return@query null
            val getter = bridge.getClassData("com.baidu.tbadk.widget.image.TbRichTextImage")?.methods?.singleOrNull {
                it.methodName == "getImageUrl" && it.paramTypeNames.isEmpty() && it.returnTypeName == "java.lang.String"
            } ?: return@query null
            val uri = uniqueSemanticCandidate("NativeOfflineTrial.AvatarSource.Uri", getter.invokes.filter {
                it.returnTypeName == "android.net.Uri" && it.paramTypeNames.isEmpty() && !Modifier.isStatic(it.modifiers)
            }.distinctBy { it.descriptor }, logger) ?: return@query null
            JSONObject().put("loaded", loaded.methodName).put("uri", uri.methodName).toString()
                .also { NativeOfflineTrialAvatarSource(cl, it) }
        }
    }
}
