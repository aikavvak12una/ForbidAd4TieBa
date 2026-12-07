package com.forbidad4tieba.hook.ui

import android.content.Context
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.utils.toLowerHex
import java.lang.reflect.Method
import java.security.MessageDigest
import java.util.WeakHashMap

internal object TiebaAccountIdentity {
    private val ACCOUNT_ID_REGEX = Regex("[1-9][0-9]{0,23}")
    private val methodCache = WeakHashMap<ClassLoader, Method>()

    fun accountIdSha256(accountId: String): String {
        require(ACCOUNT_ID_REGEX.matches(accountId))
        return MessageDigest.getInstance("SHA-256")
            .digest(accountId.toByteArray(Charsets.UTF_8))
            .toLowerHex()
    }

    fun currentAccountId(context: Context): String? {
        val loader = context.classLoader ?: return null
        val method = synchronized(methodCache) {
            methodCache[loader] ?: runCatching {
                val appClass = Class.forName(
                    StableTiebaHookPoints.TBADK_CORE_APPLICATION_CLASS,
                    false,
                    loader,
                )
                appClass.getDeclaredMethod(StableTiebaHookPoints.METHOD_GET_CURRENT_ACCOUNT)
                    .apply { isAccessible = true }
            }.getOrNull()?.also { methodCache[loader] = it }
        } ?: return null

        return runCatching {
            when (val value = method.invoke(null)) {
                is Number -> value.toLong()
                    .takeIf { it > 0L }
                    ?.toString()
                is String -> value.trim()
                    .takeIf { it.isNotEmpty() && it != "0" }
                else -> null
            }
        }.getOrNull()
    }
}
