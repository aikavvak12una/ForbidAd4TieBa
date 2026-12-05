package com.forbidad4tieba.hook.symbol.model

import android.app.Activity
import java.lang.reflect.Modifier

class NativeOfflineTrialReplayAccess internal constructor(cl: ClassLoader) {
    private val tagType = cl.loadClass("com.baidu.adp.BdUniqueId")
    private val pageType = cl.loadClass("com.baidu.tbadk.TbPageContext")
    val pageContext = cl.loadClass("com.baidu.tbadk.core.BaseFragmentActivity").asSubclass(Activity::class.java)
        .declaredMethods.single {
            it.name == "getPageContext" && it.parameterCount == 0 && it.returnType == pageType &&
                !it.isBridge && !Modifier.isStatic(it.modifiers) && !Modifier.isAbstract(it.modifiers)
        }.apply { isAccessible = true }
    private val pageId = pageType.getMethod("getUniqueId").apply { require(returnType == tagType && !Modifier.isStatic(modifiers)) }
    fun pageId(value: Any?): Any? = value?.takeIf(pageType::isInstance)?.let { pageId.invoke(it) }

    companion object {
        internal const val PAGE_ID_EXTRA = "pb_page_id"
    }
}
