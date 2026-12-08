package com.forbidad4tieba.hook.feature.ui

import android.view.View
import com.forbidad4tieba.hook.contracts.MemberAccess
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.utils.ReflectionUtils
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.atomic.AtomicBoolean

object ImageViewerSwipeEnterForumBlockHook {
    private val hookInstalled = AtomicBoolean(false)
    private val booleanType: Class<Boolean> = Boolean::class.javaPrimitiveType!!
    private val intType: Class<Int> = Int::class.javaPrimitiveType!!

    fun hook(cl: ClassLoader) {
        val mod = XposedCompat.module ?: return
        if (!hookInstalled.compareAndSet(false, true)) return

        try {
            var installedCount = 0
            installedCount += hookGallerySwipeLayout(mod, cl)
            installedCount += hookMultiImageView(mod, cl)
            if (installedCount == 0) {
                hookInstalled.set(false)
                XposedCompat.log("[ImageViewerSwipeEnterForumBlockHook] skipped: no target methods found")
                return
            }
            XposedCompat.log("[ImageViewerSwipeEnterForumBlockHook] hook INSTALLED ($installedCount)")
        } catch (t: Throwable) {
            hookInstalled.set(false)
            XposedCompat.log("[ImageViewerSwipeEnterForumBlockHook] FAILED: ${t.message}")
            XposedCompat.log(t)
        }
    }

    private fun hookGallerySwipeLayout(mod: XposedInterface, cl: ClassLoader): Int {
        val targetClass = MemberAccess.findClassOrNull(StableTiebaHookPoints.GALLERY_SWIPE_LAYOUT_CLASS, cl)
            ?: return 0
        var count = 0
        MemberAccess.findMethodOrNull(
            targetClass,
            StableTiebaHookPoints.METHOD_SET_GUIDE_VISIBILITY,
            booleanType,
        )?.let { method ->
            RuntimeHooks.builder(mod, method, "ImageViewerSwipeEnterForumBlockHook", "hook:method").intercept { chain ->
                val view = chain.thisObject as? View
                if (view != null && isImageViewerScene(view)) {
                    return@intercept chain.proceed(arrayOf<Any?>(false))
                }
                chain.proceed()
            }
            count++
        }
        MemberAccess.findMethodOrNull(
            targetClass,
            StableTiebaHookPoints.METHOD_SET_GUIDE_TOUCHING,
            booleanType,
        )?.let { method ->
            RuntimeHooks.builder(mod, method, "ImageViewerSwipeEnterForumBlockHook", "hook:method:2").intercept { chain ->
                val view = chain.thisObject as? View
                if (view != null && isImageViewerScene(view)) {
                    return@intercept chain.proceed(arrayOf<Any?>(false))
                }
                chain.proceed()
            }
            count++
        }
        return count
    }

    private fun hookMultiImageView(mod: XposedInterface, cl: ClassLoader): Int {
        val targetClass = MemberAccess.findClassOrNull(StableTiebaHookPoints.MULTI_IMAGE_VIEW_CLASS, cl)
            ?: return 0
        var count = 0
        MemberAccess.findMethodOrNull(
            targetClass,
            StableTiebaHookPoints.METHOD_SET_URL_DATA,
            ArrayList::class.java,
        )?.let { method ->
            RuntimeHooks.builder(mod, method, "ImageViewerSwipeEnterForumBlockHook", "hook:setUrlData").intercept { chain ->
                val view = chain.thisObject as? View
                val urls = chain.args.firstOrNull() as? ArrayList<*>
                if (view != null && urls != null && isImageViewerScene(view)) {
                    return@intercept chain.proceed(arrayOf<Any?>(filterUrlData(urls)))
                }
                chain.proceed()
            }
            count++
        }
        MemberAccess.findMethodOrNull(
            targetClass,
            StableTiebaHookPoints.METHOD_SET_ADD_SIZE,
            intType,
        )?.let { method ->
            RuntimeHooks.builder(mod, method, "ImageViewerSwipeEnterForumBlockHook", "hook:setAddSize").intercept { chain ->
                val view = chain.thisObject as? View
                if (view != null && isImageViewerScene(view)) {
                    return@intercept chain.proceed(arrayOf<Any?>(0))
                }
                chain.proceed()
            }
            count++
        }
        MemberAccess.findMethodOrNull(
            targetClass,
            StableTiebaHookPoints.METHOD_SET_LIVE_ROOM_ENTRANCE_BUTTON_VISIBILITY,
            intType,
        )?.let { method ->
            RuntimeHooks.builder(
                mod,
                method,
                "ImageViewerSwipeEnterForumBlockHook",
                "hook:setLiveRoomEntranceButtonVisibility",
            ).intercept { chain ->
                val view = chain.thisObject as? View
                if (view != null && isImageViewerScene(view)) {
                    return@intercept chain.proceed(arrayOf<Any?>(View.GONE))
                }
                chain.proceed()
            }
            count++
        }
        return count
    }

    internal fun filterUrlData(urls: ArrayList<*>): ArrayList<Any?> {
        val filtered = ArrayList<Any?>(urls.size)
        for (item in urls) {
            if (!isTailPageSentinel(item)) {
                filtered.add(item)
            }
        }
        return filtered
    }

    internal fun isTailPageSentinel(item: Any?): Boolean = item is String && item.startsWith("#")

    private fun isImageViewerScene(view: View): Boolean {
        val activity = ReflectionUtils.findActivityFromContext(view.context) ?: return false
        return activity.javaClass.name == StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS
    }
}
