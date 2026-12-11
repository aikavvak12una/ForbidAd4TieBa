package com.forbidad4tieba.hook.feature.privacy

import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.Locale

internal val MsaoaidsecBlockFeature = FeatureDefinition.observed(
    id = "MsaoaidsecBlockHook",
    phase = FeaturePhase.STATIC,
    process = FeatureProcess.ANY,
) { _, _ ->
    val api = XposedCompat.module ?: return@observed
    MsaoaidsecBlockHook.install(api)
}

internal object MsaoaidsecBlockHook {
    private const val BLOCKED_LIB_NAME = "msaoaidsec"
    private const val BLOCKED_LIB_FILE = "libmsaoaidsec.so"

    internal fun isBlockedLibraryName(libName: String?): Boolean {
        if (libName.isNullOrEmpty()) return false
        if (libName.equals(BLOCKED_LIB_NAME, ignoreCase = true) ||
            libName.equals(BLOCKED_LIB_FILE, ignoreCase = true)
        ) {
            return true
        }
        val trimmed = libName.trim()
        return trimmed.equals(BLOCKED_LIB_NAME, ignoreCase = true) ||
            trimmed.equals(BLOCKED_LIB_FILE, ignoreCase = true)
    }

    internal fun isBlockedLibraryPath(path: String?): Boolean {
        if (path.isNullOrEmpty() || !path.contains(BLOCKED_LIB_NAME, ignoreCase = true)) {
            return false
        }
        val fileName = path.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .lowercase(Locale.ROOT)
        return fileName == BLOCKED_LIB_FILE || fileName == BLOCKED_LIB_NAME
    }

    /**
     * Hooks non-caller-sensitive Runtime.loadLibrary0 / Runtime.load0 entrypoints so ART's
     * Reflection.getCallerClass() resolution in System.loadLibrary/load is never altered.
     */
    fun install(api: XposedInterface) {
        val runtimeMethods = Runtime::class.java.declaredMethods
        val loadLibraryTargets = selectLoadLibrary0Targets(runtimeMethods)
        val loadPathTargets = selectLoad0Targets(runtimeMethods)
        installMethods(
            api = api,
            loadLibraryMethods = loadLibraryTargets,
            loadPathMethods = loadPathTargets,
        )
    }

    internal fun selectLoadLibrary0Targets(methods: Array<Method>): List<Pair<Method, Int>> {
        val threeArg = methods.firstOrNull { method ->
            method.name == "loadLibrary0" &&
                method.parameterTypes.size == 3 &&
                method.parameterTypes[0] == ClassLoader::class.java &&
                method.parameterTypes[1] == Class::class.java &&
                method.parameterTypes[2] == String::class.java
        }
        if (threeArg != null) return listOf(threeArg to 2)

        return methods.filter { method ->
            method.name == "loadLibrary0" &&
                method.parameterTypes.size == 2 &&
                method.parameterTypes[1] == String::class.java
        }.map { it to 1 }
    }

    internal fun selectLoad0Targets(methods: Array<Method>): List<Pair<Method, Int>> =
        methods.filter { method ->
            method.name == "load0" &&
                method.parameterTypes.size == 2 &&
                method.parameterTypes[1] == String::class.java
        }.map { it to 1 }

    internal fun installMethods(
        api: XposedInterface,
        loadLibraryMethods: List<Pair<Method, Int>>,
        loadPathMethods: List<Pair<Method, Int>>,
    ) {
        for ((method, argIndex) in loadLibraryMethods) {
            RuntimeHooks.builder(api, method, "MsaoaidsecBlockHook", "loadLibrary0").intercept { chain ->
                val name = chain.args.getOrNull(argIndex) as? String
                if (isBlockedLibraryName(name)) null else chain.proceed()
            }
        }
        for ((method, argIndex) in loadPathMethods) {
            RuntimeHooks.builder(api, method, "MsaoaidsecBlockHook", "load0").intercept { chain ->
                val path = chain.args.getOrNull(argIndex) as? String
                if (isBlockedLibraryPath(path)) null else chain.proceed()
            }
        }
    }
}
