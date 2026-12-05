package com.forbidad4tieba.hook.symbol.model

import android.app.Activity
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import org.json.JSONObject

class NativeOfflineTrialGalleryReady internal constructor(
    loader: ClassLoader,
    descriptor: String,
    longViewer: NativeOfflineTrialLongViewer,
) {
    private val data = JSONObject(descriptor)
    private val activity = loader.loadClass(StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS).asSubclass(Activity::class.java)
    private val photo = loader.loadClass(NativeOfflineTrialOriginalAction.PHOTO).asSubclass(View::class.java)
    private val albumType = loader.loadClass(NativeOfflineTrialOriginalAction.ALBUM).asSubclass(View::class.java)
    private val album = activity.instanceField(albumType)
    private val current = albumType.getMethod("getCurrentUrlDragImageView").apply {
        require(returnType == photo && !Modifier.isStatic(modifiers))
    }
    private val dragType = loader.loadClass(DRAG).asSubclass(View::class.java)
    private val drag = photo.getMethod("getImageView").apply {
        require(returnType == dragType && !Modifier.isStatic(modifiers))
    }
    private val imageBinding = dragType.getMethod("getImageUrlData").apply {
        require(returnType.name == "com.baidu.tbadk.coreExtra.view.ImageUrlData" && !Modifier.isStatic(modifiers))
    }
    private val encoded = dragType.getDeclaredField(data.getString("encoded")).apply {
        require(type == ByteArray::class.java && !Modifier.isStatic(modifiers))
        isAccessible = true
    }
    val bitmapBound = photo.getDeclaredMethod(data.getString("bound"), loader.loadClass("com.baidu.adp.widget.ImageView.BdImage")).apply {
        require(returnType == Void.TYPE &&
            !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
        isAccessible = true
    }
    val selection = loader.loadClass("com.baidu.tbadk.coreExtra.view.ImagePagerAdapter")
        .getDeclaredMethod("setPrimaryItem", ViewGroup::class.java, Int::class.javaPrimitiveType, Any::class.java).apply {
            require(returnType == Void.TYPE && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
            isAccessible = true
        }
    val tiles: Tiles? = runCatching { Tiles(loader, photo, longViewer) }.getOrNull()

    fun selected(owner: Activity): View? =
        owner.takeIf(activity::isInstance)?.let(album::get)?.let { current.invoke(it) as? View }

    fun bitmapBinding(view: View): Any? = drag.invoke(view)?.let { imageBinding.invoke(it) }

    fun bitmapBytes(view: View, binding: Any): ByteArray? {
        val image = (drag.invoke(view) as? View)?.takeIf(View::isShown) ?: return null
        if (imageBinding.invoke(image) !== binding) return null
        return encoded.get(image) as? ByteArray
    }

    class Tiles internal constructor(loader: ClassLoader, photo: Class<*>, longViewer: NativeOfflineTrialLongViewer) {
        private val listener = longViewer.tileListenerClass
        private val owner = listener.instanceField(photo)
        private val viewField = longViewer.tileViewField
        private val installed = viewField.type.instanceField(listener.interfaces.single {
            it.name == "com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView\$OnImageEventListener"
        })
        private val imageSource = loader.loadClass("com.davemorrissey.labs.subscaleview.ImageSource")
        private val source = viewField.type.instanceField(imageSource)
        private val uri = imageSource.instanceField(Uri::class.java)
        private val loaded = viewField.type.getMethod("isImageLoaded").apply {
            require(returnType == Boolean::class.javaPrimitiveType && !Modifier.isStatic(modifiers))
        }
        val ready = listener.getDeclaredMethod("onImageLoaded").apply {
            require(listener.enclosingClass == photo && returnType == Void.TYPE &&
                !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
            isAccessible = true
        }

        fun photoFor(receiver: Any?): View? {
            val photo = receiver?.takeIf(listener::isInstance)?.let { owner.get(it) as? View } ?: return null
            val tile = viewField.get(photo) ?: return null
            return photo.takeIf { installed.get(tile) === receiver }
        }

        fun path(photo: View): String? {
            val view = (viewField.get(photo) as? View)?.takeIf(View::isShown) ?: return null
            if (loaded.invoke(view) != true) return null
            val image = source.get(view) ?: return null
            return (uri.get(image) as? Uri)?.takeIf { it.scheme == "file" }?.path
        }
    }

    internal companion object {
        const val DRAG = "com.baidu.tbadk.widget.DragImageView"
        const val CALLBACK_SETTER = "setImageLoadCallBack"

        private fun Class<*>.instanceField(fieldType: Class<*>): Field = declaredFields.single {
            it.type == fieldType && !Modifier.isStatic(it.modifiers)
        }.apply { isAccessible = true }
    }
}
