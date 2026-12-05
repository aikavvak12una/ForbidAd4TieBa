package com.forbidad4tieba.hook.symbol.model

import android.view.MotionEvent
import android.widget.ImageView
import java.lang.reflect.Method

class NativeOfflineTrialPhotoBinding internal constructor(
    val binders: List<Method>,
    private val viewUrl: Method,
    private val imageInfo: Method,
    private val sourceUrls: List<Method>,
) {
    val touch: Method = binders.first().declaringClass.getDeclaredMethod("dispatchTouchEvent", MotionEvent::class.java).apply {
        require(returnType == Boolean::class.javaPrimitiveType)
        isAccessible = true
    }

    fun index(view: ImageView, data: Any?, paths: Map<String, Int>): Int? {
        if (data != null && imageInfo.declaringClass.isInstance(data)) {
            val info = imageInfo.invoke(data) ?: return null
            return sourceUrls.firstNotNullOfOrNull { (it.invoke(info) as? String)?.let(paths::get) }
        }
        if (viewUrl.declaringClass.isInstance(view)) {
            val url = runCatching { viewUrl.invoke(view) as? String }.getOrNull()
            url?.let(paths::get)?.let { return it }
        }
        return null
    }
}
