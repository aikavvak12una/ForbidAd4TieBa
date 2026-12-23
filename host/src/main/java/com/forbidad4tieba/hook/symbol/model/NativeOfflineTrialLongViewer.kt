package com.forbidad4tieba.hook.symbol.model

import android.util.DisplayMetrics
import android.view.View
import com.forbidad4tieba.hook.symbol.scan.ScanDexQueries
import com.forbidad4tieba.hook.symbol.scan.uniqueSemanticCandidate
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.json.JSONObject

class NativeOfflineTrialLongViewer internal constructor(cl: ClassLoader, descriptor: String) {
    private val view = cl.loadClass(DRAG).asSubclass(View::class.java)
    private val scale = cl.loadClass(SCALE).asSubclass(View::class.java)
    private val events = cl.loadClass(EVENTS)
    private val source = cl.loadClass(SOURCE)
    private val assist = cl.loadClass("com.baidu.tbadk.coreExtra.view.ImageUrlData")
    private val fields = JSONObject(descriptor)
    private val primitiveBoolean = Boolean::class.javaPrimitiveType!!
    private val primitiveFloat = Float::class.javaPrimitiveType!!
    private val primitiveInt = Int::class.javaPrimitiveType!!
    init {
        val decode = view.getDeclaredMethod(fields.getString("decode"), String::class.java, primitiveBoolean, primitiveBoolean)
        require(decode.returnType == Void.TYPE && !Modifier.isStatic(decode.modifiers) && !Modifier.isAbstract(decode.modifiers))
    }
    private val tileView = view.getDeclaredField(fields.getString("view")).apply {
        require(type == scale && !Modifier.isStatic(modifiers))
        isAccessible = true
    }
    val tile: Method? = fields.optString("tile").takeIf { it.isNotEmpty() }?.let { name ->
        view.getDeclaredMethod(name, primitiveBoolean).apply {
            require(returnType == primitiveBoolean && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
            isAccessible = true
        }
    }
    private val assistField: Field? = fields.optString("assist").takeIf { it.isNotEmpty() }?.let { name ->
        view.getDeclaredField(name).apply {
            require(type == assist && !Modifier.isStatic(modifiers))
            isAccessible = true
        }
    }
    private val originalUrlField: Field? = runCatching {
        assist.getField("originalUrl").takeIf { it.type == String::class.java && !Modifier.isStatic(it.modifiers) }
    }.getOrNull()
    private val imageUrlField: Field? = runCatching {
        assist.getField("imageUrl").takeIf { it.type == String::class.java && !Modifier.isStatic(it.modifiers) }
    }.getOrNull()
    private val imageThumbUrlField: Field? = runCatching {
        assist.getField("imageThumbUrl").takeIf { it.type == String::class.java && !Modifier.isStatic(it.modifiers) }
    }.getOrNull()
    private val picIdField: Field? = runCatching {
        assist.getField("picId").takeIf { it.type == String::class.java && !Modifier.isStatic(it.modifiers) }
    }.getOrNull()
    private val threadIdField: Field? = runCatching {
        assist.getField("threadId").takeIf { it.type == Long::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers) }
    }.getOrNull()
    private val postIdField: Field? = runCatching {
        assist.getField("postId").takeIf { it.type == Long::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers) }
    }.getOrNull()
    private val originalSizeField: Field? = runCatching {
        assist.getField("originalSize").takeIf { it.type == Long::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers) }
    }.getOrNull()
    private val tbMd5Method: Method? = runCatching {
        cl.loadClass("com.baidu.tbadk.core.util.TbMd5").getMethod("getNameMd5FromUrl", String::class.java).takeIf {
            it.returnType == String::class.java && Modifier.isStatic(it.modifiers)
        }
    }.getOrNull()
    private val storageClass: Class<*>? = runCatching { cl.loadClass("com.baidu.tbadk.core.util.StorageFile") }.getOrNull()
    private val storageInstance: Method? = storageClass?.let { cls ->
        runCatching {
            cls.getMethod("getInstance").takeIf { it.returnType == cls && Modifier.isStatic(it.modifiers) }
        }.getOrNull()
    }
    private val storageDirName: Method? = storageClass?.let { cls ->
        runCatching {
            cls.getMethod("getDirectoryName", String::class.java).takeIf {
                it.returnType == String::class.java && !Modifier.isStatic(it.modifiers)
            }
        }.getOrNull()
    }
    private val touchField: Field? = fields.optString("touch").takeIf { it.isNotEmpty() }?.let { name ->
        view.getDeclaredField(name).apply {
            require(type == View.OnTouchListener::class.java && !Modifier.isStatic(modifiers))
            isAccessible = true
        }
    }
    private val listener = cl.loadClass(fields.getString("listener")).asSubclass(events)
        .getDeclaredConstructor(view, IntArray::class.java).apply { isAccessible = true }
    internal val tileViewField: Field get() = tileView
    internal val tileListenerClass: Class<*> get() = listener.declaringClass
    private val assistFactory = assist.getConstructor()
    private val isLong = assist.getField("isLongPic").apply { require(type == primitiveBoolean && !Modifier.isStatic(modifiers)) }
    private val setAssist = view.getMethod("setAssistUrl", assist).apply {
        require(returnType == Void.TYPE && !Modifier.isStatic(modifiers))
    }
    private val setEvents = scale.getMethod("setOnImageEventListener", events).apply {
        require(returnType == Void.TYPE && !Modifier.isStatic(modifiers))
    }
    private val sourceUri = source.getMethod("uri", String::class.java).apply {
        require(returnType == source && Modifier.isStatic(modifiers))
    }
    private val setImage = scale.getMethod("setImage", source).apply {
        require(returnType == Void.TYPE && !Modifier.isStatic(modifiers))
    }
    private val setMaxScale: Method? = runCatching {
        scale.getMethod("setMaxScale", primitiveFloat).takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) }
    }.getOrNull()
    private val setDoubleTapZoomDpi: Method? = runCatching {
        scale.getMethod("setDoubleTapZoomDpi", primitiveInt).takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) }
    }.getOrNull()
    private val setDoubleTapZoomStyle: Method? = runCatching {
        scale.getMethod("setDoubleTapZoomStyle", primitiveInt).takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) }
    }.getOrNull()
    private val setInitScale: Method? = runCatching {
        scale.getMethod("setInitScale", primitiveFloat).takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) }
    }.getOrNull()
    private val recycleScale: Method? = runCatching {
        scale.getMethod("recycle").takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) }
    }.getOrNull()

    data class DisplayedOriginal(
        val imageKey: String,
        val relativeDirectory: String,
        val md5: String,
        val sourceUrl: String,
        val alternateKeys: List<String> = emptyList(),
        val picId: String? = null,
        val threadId: Long? = null,
        val postId: Long? = null,
        val originalSize: Long? = null,
    )

    fun displayedOriginal(data: Any): DisplayedOriginal? {
        if (!assist.isInstance(data)) return null
        val originalUrl = originalUrlField?.let { runCatching { it.get(data) as? String }.getOrNull() }
            ?.takeIf { it.isNotBlank() } ?: return null
        val md5 = tbMd5Method?.let { runCatching { it.invoke(null, originalUrl) as? String }.getOrNull() }
            ?.takeIf { it.isNotBlank() } ?: return null
        val storage = storageInstance?.let { runCatching { it.invoke(null) }.getOrNull() } ?: return null
        val directory = storageDirName?.let { runCatching { it.invoke(storage, md5) as? String }.getOrNull() }
            ?.takeIf { it.isNotBlank() } ?: return null
        val imageKey = canonicalNativeOfflineImageKey(originalUrl, originalUrl)
        val alternateKeys = buildList {
            for (field in listOfNotNull(imageUrlField, imageThumbUrlField)) {
                val candidate = runCatching { field.get(data) as? String }.getOrNull()
                    ?.trim()
                    ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                    ?: continue
                val altKey = canonicalNativeOfflineImageKey(candidate, null)
                if (altKey != imageKey && altKey !in this) add(altKey)
            }
        }
        val picId = picIdField?.let { runCatching { it.get(data) as? String }.getOrNull() }?.trim()?.takeIf { it.isNotEmpty() }
        val threadId = threadIdField?.let { runCatching { it.getLong(data) }.getOrNull() }?.takeIf { it > 0L }
        val postId = postIdField?.let { runCatching { it.getLong(data) }.getOrNull() }?.takeIf { it > 0L }
        val originalSize = originalSizeField?.let { runCatching { it.getLong(data) }.getOrNull() }?.takeIf { it > 0L }
        return DisplayedOriginal(
            imageKey = imageKey,
            relativeDirectory = directory,
            md5 = md5,
            sourceUrl = originalUrl,
            alternateKeys = alternateKeys,
            picId = picId,
            threadId = threadId,
            postId = postId,
            originalSize = originalSize,
        )
    }

    fun originalBinding(owner: Any): Any? =
        if (view.isInstance(owner)) assistField?.let { runCatching { it.get(owner) }.getOrNull() } else null

    fun hide(owner: Any) {
        if (!view.isInstance(owner)) return
        val tiled = tileView.get(owner) as? View ?: return
        runCatching { setEvents.invoke(tiled, null) }
        runCatching { recycleScale?.invoke(tiled) }
        runCatching { setLongAssist(owner, false) }
        restoreNonLongDefaults(owner, tiled)
        tiled.visibility = View.INVISIBLE
    }

    fun setLongAssist(owner: Any, longPicture: Boolean) {
        if (!view.isInstance(owner)) return
        val data = assistFactory.newInstance()
        isLong.setBoolean(data, longPicture)
        setAssist.invoke(owner, data)
    }

    fun show(owner: Any, path: String, width: Int, height: Int, longPicture: Boolean = true): Boolean {
        if (!view.isInstance(owner) || width <= 0 || height <= 0) return false
        val tiled = tileView.get(owner) as? View ?: return false
        val image = sourceUri.invoke(null, path) ?: return false
        val event = listener.newInstance(owner, intArrayOf(width, height))
        val data = assistFactory.newInstance()
        isLong.setBoolean(data, longPicture)
        if (!longPicture) {
            restoreNonLongDefaults(owner, tiled)
        }
        setAssist.invoke(owner, data)
        setEvents.invoke(tiled, event)
        tiled.visibility = View.VISIBLE
        setImage.invoke(tiled, image)
        return true
    }

    private fun restoreNonLongDefaults(owner: Any, tiled: View) {
        runCatching { setMaxScale?.invoke(tiled, DEFAULT_MAX_SCALE) }
        runCatching { setDoubleTapZoomDpi?.invoke(tiled, DisplayMetrics.DENSITY_DEFAULT) }
        runCatching { setDoubleTapZoomStyle?.invoke(tiled, ZOOM_FOCUS_FIXED) }
        runCatching { setInitScale?.invoke(tiled, 0f) }
        val defaultTouch = touchField?.let { runCatching { it.get(owner) as? View.OnTouchListener }.getOrNull() }
        if (defaultTouch != null) {
            tiled.setOnTouchListener(defaultTouch)
        }
    }

    internal companion object {
        private const val DRAG = "com.baidu.tbadk.coreExtra.view.UrlDragImageView"
        private const val SCALE = "com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView"
        private const val EVENTS = "$SCALE\$OnImageEventListener"
        private const val SOURCE = "com.davemorrissey.labs.subscaleview.ImageSource"
        private const val DEFAULT_MAX_SCALE = 50.0f
        private const val ZOOM_FOCUS_FIXED = 1

        fun scan(cl: ClassLoader, logger: ScanLogger?): String? = ScanDexQueries.query("NativeOfflineTrial.LongViewer", logger) { bridge ->
            val setUrl = bridge.getClassData(DRAG)?.methods?.singleOrNull {
                it.methodName == "setUrl" && it.paramTypeNames == listOf("java.lang.String", "boolean")
            } ?: return@query null
            val decode = uniqueSemanticCandidate("NativeOfflineTrial.LongViewer.Decode", setUrl.invokes.filter { method ->
                method.declaredClassName == DRAG && method.returnTypeName == "void" &&
                    method.paramTypeNames == listOf("java.lang.String", "boolean", "boolean") &&
                    method.invokes.any { it.declaredClassName == "com.baidu.tbadk.img.ImageFileInfo" && it.methodName == "setFilePath" }
            }.distinctBy { it.descriptor }, logger) ?: return@query null
            val tile = uniqueSemanticCandidate("NativeOfflineTrial.LongViewer.Tile", decode.invokes.filter { method ->
                method.declaredClassName == DRAG && method.returnTypeName == "boolean" && method.paramTypeNames == listOf("boolean") &&
                    method.invokes.any { it.declaredClassName == SOURCE && it.methodName == "uri" } &&
                    method.invokes.any { it.declaredClassName == SCALE && it.methodName == "setOnImageEventListener" }
            }.distinctBy { it.descriptor }, logger) ?: return@query null
            val view = uniqueSemanticCandidate("NativeOfflineTrial.LongViewer.View", tile.usingFields.map { it.field }.filter {
                it.declaredClassName == DRAG && it.typeName == SCALE && !Modifier.isStatic(it.modifiers)
            }.distinctBy { it.descriptor }, logger) ?: return@query null
            val assist = uniqueSemanticCandidate(
                "NativeOfflineTrial.LongViewer.Assist",
                tile.usingFields.map { it.field }.filter {
                    it.declaredClassName == DRAG && it.typeName == "com.baidu.tbadk.coreExtra.view.ImageUrlData" &&
                        !Modifier.isStatic(it.modifiers)
                }.distinctBy { it.descriptor },
                logger,
            )
            val eventClass = cl.loadClass(EVENTS)
            val listener = uniqueSemanticCandidate("NativeOfflineTrial.LongViewer.Listener", tile.invokes.filter {
                it.isConstructor && it.paramTypeNames == listOf(DRAG, "int[]") && eventClass.isAssignableFrom(cl.loadClass(it.declaredClassName))
            }.distinctBy { it.descriptor }, logger) ?: return@query null
            val initMethod = bridge.getClassData(DRAG)?.methods.orEmpty().filter { method ->
                method.returnTypeName == "void" && method.paramTypeNames.isEmpty() && !Modifier.isStatic(method.modifiers) &&
                    method.usingFields.any { it.field.descriptor == view.descriptor } &&
                    method.invokes.any { it.declaredClassName == SCALE && it.methodName == "setMaxScale" }
            }
            val touch = uniqueSemanticCandidate(
                "NativeOfflineTrial.LongViewer.Touch",
                initMethod.flatMap { it.usingFields }.map { it.field }.filter {
                    it.declaredClassName == DRAG && it.typeName == "android.view.View\$OnTouchListener" &&
                        !Modifier.isStatic(it.modifiers)
                }.distinctBy { it.descriptor },
                logger,
            )
            val json = JSONObject()
                .put("decode", decode.methodName)
                .put("view", view.fieldName)
                .put("listener", listener.declaredClassName)
                .put("tile", tile.methodName)
            if (assist != null) json.put("assist", assist.fieldName)
            if (touch != null) json.put("touch", touch.fieldName)
            json.toString().also { NativeOfflineTrialLongViewer(cl, it) }
        }
    }
}
