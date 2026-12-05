package com.forbidad4tieba.hook.symbol.model

import android.content.Context
import android.content.Intent
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class NativeOfflineTrialGalleryRoute internal constructor(loader: ClassLoader, ownerName: String) {
    private val message = loader.loadClass(MESSAGE)
    private val config = loader.loadClass(CONFIG)
    private val owner = loader.loadClass(ownerName).asSubclass(loader.loadClass(RUNNABLE))
    val method: Method = owner.getDeclaredMethod("run", message).apply {
        require(!Modifier.isAbstract(owner.modifiers) && !Modifier.isStatic(modifiers) &&
            !isBridge && returnType == loader.loadClass(RESPONSE))
        isAccessible = true
    }
    private val data = message.getMethod("getData").apply { require(returnType == Any::class.java && !Modifier.isStatic(modifiers)) }
    private val context = config.getMethod("getContext").apply { require(returnType == Context::class.java && !Modifier.isStatic(modifiers)) }
    private val intent = config.getMethod("getIntent").apply { require(returnType == Intent::class.java && !Modifier.isStatic(modifiers)) }

    fun launch(arg: Any?): Launch? {
        val value = arg?.takeIf(message::isInstance)?.let { data.invoke(it) }?.takeIf(config::isInstance) ?: return null
        val source = context.invoke(value) as? Context ?: return null
        val outgoing = intent.invoke(value) as? Intent ?: return null
        return Launch(source, outgoing)
    }

    data class Launch(val context: Context, val intent: Intent)

    internal companion object {
        const val MESSAGE = "com.baidu.adp.framework.message.CustomMessage"
        const val RESPONSE = "com.baidu.adp.framework.message.CustomResponsedMessage"
        const val CONFIG = "com.baidu.tbadk.core.atomData.ImageViewerConfig"
        private const val RUNNABLE = "com.baidu.adp.framework.task.CustomMessageTask\$CustomRunnable"
    }
}
