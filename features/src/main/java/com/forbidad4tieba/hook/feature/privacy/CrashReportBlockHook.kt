package com.forbidad4tieba.hook.feature.privacy

import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.contracts.MemberAccess
import com.forbidad4tieba.hook.core.XposedCompat
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Blocks host crash / exception report initialization and upload entry points.
 */
object CrashReportBlockHook {
    private const val TAG = "[CrashReportBlockHook]"
    private val installed = AtomicBoolean(false)

    private class MethodTarget(
        val methodName: String,
        val returnValue: Any? = null,
        val parameterTypeNames: List<String> = emptyList(),
        val staticMethod: Boolean = true,
    )

    private class TargetGroup(val className: String, val targets: List<MethodTarget>)

    private val TARGET_GROUPS = arrayOf(
        TargetGroup(
            "com.baidu.searchbox.logsystem.basic.Loki",
            listOf(
                MethodTarget("init", parameterTypeNames = listOf("android.content.Context", "com.baidu.searchbox.logsystem.basic.javacrash.BaseUncaughtExceptionHandler")),
                MethodTarget("initService", parameterTypeNames = listOf("com.baidu.searchbox.logsystem.basic.LogSystemProcessor")),
                MethodTarget("retryUpload", parameterTypeNames = listOf("android.content.Context")),
                MethodTarget("setEnableNativeJavaStacktrace", parameterTypeNames = listOf("boolean")),
            ),
        ),
        TargetGroup(
            "com.baidu.crashpad.ZwCrashpad",
            listOf(
                MethodTarget("doInitGeneric", parameterTypeNames = listOf("android.content.Context", "java.lang.String")),
                MethodTarget("setEnabled", parameterTypeNames = listOf("boolean")),
                MethodTarget("setCollectJavaStackTraceEnabled", parameterTypeNames = listOf("boolean")),
                MethodTarget("setCrashKeyValue", parameterTypeNames = listOf("java.lang.String", "java.lang.String")),
                MethodTarget("setCuid", parameterTypeNames = listOf("java.lang.String")),
                MethodTarget("setEmulator", parameterTypeNames = listOf("java.lang.String")),
                MethodTarget("setStatisticParam", parameterTypeNames = listOf("java.lang.String")),
            ),
        ),
        TargetGroup(
            "com.baidu.crashpad.ZeusLogUploader",
            listOf(
                MethodTarget("UploadLogDirectory", returnValue = false, parameterTypeNames = listOf("java.lang.String", "java.lang.String", "boolean", "com.baidu.crashpad.ZeusLogUploader\$OnFinishedListener")),
                MethodTarget("setEnabled", parameterTypeNames = listOf("boolean")),
            ),
        ),
        TargetGroup(
            "com.baidu.webkit.sdk.dumper.ZeusCrashHandler",
            listOf(
                MethodTarget("init"),
                MethodTarget("logException", parameterTypeNames = listOf("java.lang.Throwable"), staticMethod = false),
                MethodTarget("onJavaCrash", parameterTypeNames = listOf("java.lang.Thread", "java.lang.Throwable"), staticMethod = false),
            ),
        ),
        TargetGroup(
            "com.baidu.webkit.sdk.dumper.ZeusLogUploader",
            listOf(
                MethodTarget("UploadLogDirectory", returnValue = false, parameterTypeNames = listOf("java.lang.String", "java.lang.String", "boolean", "com.baidu.webkit.sdk.dumper.ZeusLogUploader\$OnFinishedListener")),
                MethodTarget("setEnabled", parameterTypeNames = listOf("boolean")),
            ),
        ),
        TargetGroup(
            "com.yy.sdk.crashreportbaidu.CrashHandler",
            listOf(
                MethodTarget("init", parameterTypeNames = listOf("*")),
                MethodTarget("initNativeHandler", parameterTypeNames = listOf("java.lang.String")),
            ),
        ),
        TargetGroup(
            "com.baidu.disasterrecovery.jnicrash.NativeCrashCapture",
            listOf(
                MethodTarget("init", parameterTypeNames = listOf("android.content.Context", "*", "boolean")),
                MethodTarget("beginNativeCrash"),
                MethodTarget("uncaughtNativeCrash", parameterTypeNames = listOf("java.lang.String", "int", "int")),
            ),
        ),
        TargetGroup(
            "org.chromium.base.JavaExceptionReporter",
            listOf(
                MethodTarget("installHandler", parameterTypeNames = listOf("boolean")),
                MethodTarget("reportException", parameterTypeNames = listOf("java.lang.Throwable")),
                MethodTarget("reportStackTrace", parameterTypeNames = listOf("java.lang.String")),
            ),
        ),
    )

    fun hook(cl: ClassLoader, exceptionReportMethod: Method?) {
        if (!installed.compareAndSet(false, true)) return

        val mod = XposedCompat.module ?: run {
            installed.set(false)
            return
        }

        var totalInstalled = 0
        for (group in TARGET_GROUPS) {
            val clazz = MemberAccess.findClassOrNull(group.className, cl) ?: continue
            var declaredMethods: Array<Method>? = null
            for (target in group.targets) {
                val method = resolveExactMethod(clazz, group.className, target, cl) {
                    declaredMethods ?: clazz.declaredMethods.also { declaredMethods = it }
                } ?: continue
                try {
                    method.isAccessible = true
                    RuntimeHooks.builder(mod, method, "CrashReportBlockHook", "hook:method").intercept { target.returnValue }
                    totalInstalled++
                } catch (t: Throwable) {
                    XposedCompat.logD { "$TAG hook ${group.className}.${target.methodName} skipped: ${t.message}" }
                }
            }
        }

        if (exceptionReportMethod != null) {
            try {
                RuntimeHooks.builder(mod, exceptionReportMethod, "CrashReportBlockHook", "hook:exceptionReport").intercept { null }
                totalInstalled++
            } catch (failure: Throwable) {
                XposedCompat.logD { "$TAG cached exception report hook skipped: ${failure.message}" }
            }
        }

        if (totalInstalled > 0) {
            XposedCompat.log("$TAG hooks INSTALLED: count=$totalInstalled")
        } else {
            XposedCompat.logD("$TAG no crash report methods found in this version")
        }
    }

    private inline fun resolveExactMethod(
        clazz: Class<*>,
        className: String,
        target: MethodTarget,
        cl: ClassLoader,
        declaredMethods: () -> Array<Method>,
    ): Method? {
        var hasWildcard = false
        val parameterTypes = Array<Class<*>?>(target.parameterTypeNames.size) { index ->
            val typeName = target.parameterTypeNames[index]
            if (typeName == "*") {
                hasWildcard = true
                null
            } else {
                resolveClass(typeName, cl) ?: run {
                    XposedCompat.logD { "$TAG parameter class NOT FOUND: $className.${target.methodName} $typeName" }
                    return null
                }
            }
        }
        val method = if (hasWildcard) {
            var matched: Method? = null
            for (candidate in declaredMethods()) {
                if (candidate.name != target.methodName) continue
                val actual = candidate.parameterTypes
                if (actual.size != parameterTypes.size) continue
                var allMatch = true
                for (i in actual.indices) {
                    val expected = parameterTypes[i]
                    if (expected != null && actual[i] != expected) {
                        allMatch = false
                        break
                    }
                }
                if (!allMatch) continue
                if (matched != null) {
                    matched = null
                    break
                }
                matched = candidate
            }
            matched ?: run {
                XposedCompat.logD { "$TAG method NOT FOUND: $className.${target.methodName}" }
                return null
            }
        } else {
            try {
                @Suppress("UNCHECKED_CAST")
                clazz.getDeclaredMethod(target.methodName, *(parameterTypes as Array<Class<*>>))
            } catch (_: NoSuchMethodException) {
                XposedCompat.logD { "$TAG method NOT FOUND: $className.${target.methodName}" }
                return null
            }
        }
        if (Modifier.isStatic(method.modifiers) != target.staticMethod) {
            XposedCompat.logD { "$TAG method skipped: static mismatch $className.${target.methodName}" }
            return null
        }
        return method
    }

    private fun resolveClass(typeName: String, cl: ClassLoader): Class<*>? {
        return when (typeName) {
            "*" -> null
            "void" -> Void.TYPE
            "boolean" -> Boolean::class.javaPrimitiveType
            "int" -> Int::class.javaPrimitiveType
            "long" -> Long::class.javaPrimitiveType
            "android.content.Context" -> android.content.Context::class.java
            "java.lang.String" -> String::class.java
            "java.lang.Thread" -> Thread::class.java
            "java.lang.Throwable" -> Throwable::class.java
            else -> MemberAccess.findClassOrNull(typeName, cl)
        }
    }
}
