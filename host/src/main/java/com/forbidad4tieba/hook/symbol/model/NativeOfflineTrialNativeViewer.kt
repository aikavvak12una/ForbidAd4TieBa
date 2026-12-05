package com.forbidad4tieba.hook.symbol.model

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.view.View
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import java.lang.reflect.Modifier

class NativeOfflineTrialNativeViewer internal constructor(cl: ClassLoader) {
    private val activity = cl.loadClass(StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS).asSubclass(Activity::class.java)
    private val image = cl.loadClass("com.baidu.tbadk.coreExtra.view.UrlDragImageView").asSubclass(View::class.java)
    val create = activity.getDeclaredMethod("onCreate", Bundle::class.java).apply {
        require(returnType == Void.TYPE && !Modifier.isStatic(modifiers)); isAccessible = true
    }
    val destroy = activity.getDeclaredMethod("onDestroy").apply {
        require(returnType == Void.TYPE && !Modifier.isStatic(modifiers)); isAccessible = true
    }
    val setUrl = image.getMethod("setUrl", String::class.java, Boolean::class.javaPrimitiveType!!).apply {
        require(returnType == Void.TYPE && !Modifier.isStatic(modifiers))
    }

    internal companion object {
        @Suppress("DEPRECATION")
        fun trustedComponent(context: Context): Boolean {
            val name = ComponentName(context.packageName, StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS)
            val info = context.packageManager.getActivityInfo(name, 0)
            return info.packageName == context.packageName && !info.exported && info.enabled &&
                info.processName == "${context.packageName}:remote"
        }
    }
}
