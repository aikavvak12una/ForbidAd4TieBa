package com.forbidad4tieba.hook.symbol.model

import android.view.View
import java.lang.reflect.Modifier
import org.json.JSONObject

class NativeOfflineTrialOriginalAction internal constructor(loader: ClassLoader, descriptor: String) {
    private val album = loader.loadClass(ALBUM).asSubclass(View::class.java)
    private val photo = loader.loadClass(PHOTO).asSubclass(View::class.java)
    private val data = JSONObject(descriptor)
    private val pager = album.getDeclaredField(data.getString("pager")).apply {
        require(type.name == GALLERY_PAGER && View::class.java.isAssignableFrom(type) && !Modifier.isStatic(modifiers))
        isAccessible = true
    }
    val click = album.getDeclaredMethod(data.getString("click"), Int::class.javaPrimitiveType!!).apply {
        require(returnType == Void.TYPE && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
        isAccessible = true
    }
    val label = labelName(descriptor)?.let { name ->
        album.getDeclaredMethod(name, Int::class.javaPrimitiveType!!).apply {
            require(returnType == String::class.java && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
            isAccessible = true
        }
    }

    fun photoAt(owner: Any?, index: Int): View? {
        if (index < 0 || !album.isInstance(owner)) return null
        val view = pager.get(owner) as? View ?: return null
        return view.findViewWithTag<View>(index.toString())?.takeIf(photo::isInstance)
    }

    internal companion object {
        const val ALBUM = "com.baidu.tbadk.coreExtra.view.MultiImageView"
        const val GALLERY_PAGER = "com.baidu.tbadk.coreExtra.view.GalleryViewPager"
        const val PHOTO = "com.baidu.tbadk.coreExtra.view.UrlDragImageView"

        fun labelName(descriptor: String): String? = JSONObject(descriptor).optString("label").takeIf(String::isNotBlank)
    }
}
