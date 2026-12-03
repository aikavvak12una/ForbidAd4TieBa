package com.forbidad4tieba.hook.symbol.model

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.lang.reflect.Constructor
import java.lang.reflect.Method

class TiebaProfileNavigation internal constructor(
    val messageConstructor: Constructor<*>,
    private val configConstructor: Constructor<*>,
    private val createNormalConfig: Method,
    private val getIntent: Method,
    private val setUri: Method,
    private val currentAccount: Method?,
    private val getManager: Method,
    private val sendMessage: Method,
) {
    fun userConfig(context: Context, id: Long): Any = configConstructor.newInstance(context).also { config ->
        val account = currentAccount?.let { method -> runCatching { method.invoke(null) as? String }.getOrNull() }
        createNormalConfig.invoke(config, id, account == id.toString(), false)
    }

    fun portraitConfig(context: Context, portrait: String): Any = configConstructor.newInstance(context).also { config ->
        setUri.invoke(config, Uri.parse("com.baidu.tieba://unidispatch/usercenter?portrait=" + Uri.encode(portrait)))
    }

    fun intent(config: Any): Intent? = getIntent.invoke(config) as? Intent

    fun open(config: Any) {
        val message = messageConstructor.newInstance(PROFILE_MESSAGE_ID, config)
        val manager = checkNotNull(getManager.invoke(null)) { "MessageManager.getInstance returned null" }
        sendMessage.invoke(manager, message)
    }

    companion object {
        const val PROFILE_MESSAGE_ID = 2002001
    }
}
