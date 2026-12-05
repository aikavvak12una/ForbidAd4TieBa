package com.forbidad4tieba.hook.symbol.model

import android.app.Activity
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.json.JSONObject

class NativeOfflineTrialReloadOwnerTargets internal constructor(cl: ClassLoader, descriptor: String) {
    val scope: Method
    val carrierConstructor: Constructor<*>
    private val useCaseField: java.lang.reflect.Field
    private val activityField: java.lang.reflect.Field

    init {
        val encoded = JSONObject(descriptor)
        require(encoded.getInt("v") == 1)
        val useCase = cl.loadClass(USE_CASE)
        val coroutine = cl.loadClass(encoded.getString("coroutine")).asSubclass(cl.loadClass(SUSPEND_LAMBDA))
        scope = coroutine.getDeclaredMethod(RESUME, Any::class.java).apply {
            require(returnType == Any::class.java && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers))
            isAccessible = true
        }
        useCaseField = coroutine.getDeclaredField(encoded.getString("useCase")).apply {
            require(type == useCase && Modifier.isFinal(modifiers) && !Modifier.isStatic(modifiers))
            isAccessible = true
        }
        activityField = useCase.getDeclaredField(encoded.getString("activity")).apply {
            require(Activity::class.java.isAssignableFrom(type) && Modifier.isFinal(modifiers) && !Modifier.isStatic(modifiers))
            isAccessible = true
        }
        val encodedParams = encoded.getJSONArray("params")
        val params = Array(encodedParams.length()) { index ->
            when (val type = encodedParams.getString(index)) {
                "boolean" -> Boolean::class.javaPrimitiveType!!
                "int" -> Int::class.javaPrimitiveType!!
                "long" -> Long::class.javaPrimitiveType!!
                else -> cl.loadClass(type)
            }
        }
        require(params.isNotEmpty())
        carrierConstructor = cl.loadClass(NativeOfflineTrialReloadTargets.PAGE_BROWSER_REQUEST_MESSAGE_CLASS)
            .asSubclass(cl.loadClass(NET_MESSAGE)).getDeclaredConstructor(*params).apply { isAccessible = true }
    }

    fun owner(receiver: Any?): Activity? {
        if (!scope.declaringClass.isInstance(receiver)) return null
        return runCatching { useCaseField.get(receiver)?.let { activityField.get(it) as? Activity } }.getOrNull()
    }

    internal companion object {
        const val USE_CASE = "com.baidu.tieba.pb.pagebrowser.comment.domain.CommentListReloadUseCase"
        const val SUSPEND_LAMBDA = "kotlin.coroutines.jvm.internal.SuspendLambda"
        const val RESUME = "invokeSuspend"
        const val NET_MESSAGE = "com.baidu.adp.framework.message.NetMessage"
    }
}
