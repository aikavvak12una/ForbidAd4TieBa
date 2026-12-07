package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.contracts.Diagnostics
import android.webkit.WebView
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.contract.AutoSignInContract
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import org.json.JSONObject
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.HashMap

internal object AutoSignInSymbolScanner {
    private const val HYBRID_JS_BRIDGE_PROXY_CLASS =
        "com.baidu.tieba.h5power.HybridJsBridgePlugin_Proxy"
    private const val NETWORK_CONSTRUCTOR_SPEC = "java.lang.String"
    private const val HYBRID_PROXY_CONSTRUCTOR_SPEC = "jsBridge"
    private const val HYBRID_TASK_CONSTRUCTOR_SPEC =
        "java.lang.String,java.lang.String,int,int,long,java.util.HashMap,android.webkit.WebView"

    fun scan(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        scanNativeNetwork(cl, logger, output)
        scanHybridNativeProxy(cl, logger, output)
    }

    private fun scanNativeNetwork(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        val networkClass = ScanReflection.safeFindClass(StableTiebaHookPoints.NETWORK_CLASS, cl) ?: run {
            log(logger, "autoSignInNative: class not found ${StableTiebaHookPoints.NETWORK_CLASS}")
            return
        }
        val tbConfigClass = ScanReflection.safeFindClass(StableTiebaHookPoints.TB_CONFIG_CLASS, cl)
        val coreApplicationClass =
            ScanReflection.safeFindClass(StableTiebaHookPoints.TBADK_CORE_APPLICATION_CLASS, cl)

        val networkConstructor = selectUniqueScanCandidate(
            "AutoSignIn.Native.NetworkConstructor",
            scanDeclaredConstructors("AutoSignIn.Native.Network", networkClass, logger)
                .orEmpty()
                .filter(::isNetworkConstructor),
            logger,
            ::describeConstructor,
        )
        val addPostDataMethod = exactDeclaredMethod(
            networkClass,
            StableTiebaHookPoints.METHOD_ADD_POST_DATA,
            logger,
        ) { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.contentEquals(arrayOf(String::class.java, String::class.java))
        }
        val postNetDataMethod = exactDeclaredMethod(
            networkClass,
            StableTiebaHookPoints.METHOD_POST_NET_DATA,
            logger,
        ) { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.parameterTypes.isEmpty()
        }
        val setNeedTbsMethod = exactDeclaredMethod(
            networkClass,
            StableTiebaHookPoints.METHOD_SET_NEED_TBS,
            logger,
        ) { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType))
        }
        val setNeedSigMethod = exactDeclaredMethod(
            networkClass,
            StableTiebaHookPoints.METHOD_SET_NEED_SIG,
            logger,
        ) { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType))
        }
        val serverAddressField = tbConfigClass?.let { clazz ->
            selectUniqueScanCandidate(
                "AutoSignIn.Native.ServerAddressField",
                scanDeclaredFields("AutoSignIn.Native.TbConfig", clazz, logger)
                    .orEmpty()
                    .filter { field ->
                    field.name == StableTiebaHookPoints.FIELD_SERVER_ADDRESS &&
                        Modifier.isStatic(field.modifiers) &&
                        field.type == String::class.java
                    },
                logger,
            ) { field -> "${field.name}:${field.type.name.substringAfterLast('.')}" }
        }
        val currentAccountMethod = coreApplicationClass?.let { clazz ->
            selectUniqueScanCandidate(
                "AutoSignIn.Native.CurrentAccountMethod",
                scanDeclaredMethods("AutoSignIn.Native.CoreApplication", clazz, logger)
                    .orEmpty()
                    .filter { method ->
                    method.name == StableTiebaHookPoints.METHOD_GET_CURRENT_ACCOUNT &&
                        Modifier.isStatic(method.modifiers) &&
                        method.parameterTypes.isEmpty() &&
                        method.returnType == String::class.java
                    },
                logger,
                ::describeMethod,
            )
        }

        log(
            logger,
            "autoSignInNative matched: network=${networkClass.name} " +
                "ctor=${networkConstructor != null} tbConfig=${tbConfigClass?.name ?: "-"} " +
                "core=${coreApplicationClass?.name ?: "-"}",
        )
        output[AutoSignInContract.autoSignInNetworkClass] = networkClass.name
        output[AutoSignInContract.autoSignInNetworkConstructorSpec] =
            NETWORK_CONSTRUCTOR_SPEC.takeIf { networkConstructor != null }
        output[AutoSignInContract.autoSignInNetworkAddPostDataMethod] = addPostDataMethod?.name
        output[AutoSignInContract.autoSignInNetworkPostNetDataMethod] = postNetDataMethod?.name
        output[AutoSignInContract.autoSignInNetworkSetNeedTbsMethod] = setNeedTbsMethod?.name
        output[AutoSignInContract.autoSignInNetworkSetNeedSigMethod] = setNeedSigMethod?.name
        output[AutoSignInContract.autoSignInTbConfigClass] = tbConfigClass?.name
        output[AutoSignInContract.autoSignInServerAddressField] = serverAddressField?.name
        output[AutoSignInContract.autoSignInCoreApplicationClass] = coreApplicationClass?.name
        output[AutoSignInContract.autoSignInCurrentAccountMethod] = currentAccountMethod?.name
    }

    private fun scanHybridNativeProxy(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        val proxyClass = ScanReflection.safeFindClass(HYBRID_JS_BRIDGE_PROXY_CLASS, cl) ?: run {
            log(logger, "autoSignInHybrid: class not found $HYBRID_JS_BRIDGE_PROXY_CLASS")
            return
        }
        output[AutoSignInContract.autoSignInHybridProxyClass] = proxyClass.name
        val proxyConstructor = selectUniqueScanCandidate(
            "AutoSignIn.Hybrid.ProxyConstructor",
            scanDeclaredConstructors("AutoSignIn.Hybrid.Proxy", proxyClass, logger)
                .orEmpty()
                .filter(::isProxyConstructor),
            logger,
            ::describeConstructor,
        ) ?: run {
            log(logger, "autoSignInHybrid: proxy constructor missing")
            return
        }
        val jsBridgeClass = proxyConstructor.parameterTypes[0]
        output[AutoSignInContract.autoSignInHybridProxyConstructorSpec] = HYBRID_PROXY_CONSTRUCTOR_SPEC
        output[AutoSignInContract.autoSignInHybridJsBridgeClass] = jsBridgeClass.name
        val jsBridgeMethods = scanDeclaredMethods("AutoSignIn.Hybrid.NativeNetworkProxy", jsBridgeClass, logger)
            .orEmpty()
        val nativeNetworkProxyMethod = selectUniqueMethod(
            "AutoSignIn.Hybrid.NativeNetworkProxy",
            jsBridgeMethods.asSequence(),
            logger,
            ::isNativeNetworkProxyMethod,
        ) ?: return
        output[AutoSignInContract.autoSignInHybridNativeNetworkProxyMethod] = nativeNetworkProxyMethod.name
        val taskConstructor = findHybridNativeProxyTaskConstructor(nativeNetworkProxyMethod, cl, logger) ?: run {
            log(logger, "autoSignInHybrid: task constructor missing")
            return
        }
        val taskClass = taskConstructor.declaringClass
        output[AutoSignInContract.autoSignInHybridTaskClass] = taskClass.name
        output[AutoSignInContract.autoSignInHybridTaskConstructorSpec] = HYBRID_TASK_CONSTRUCTOR_SPEC
        val doInBackgroundMethod = selectTaskDoInBackgroundMethod(taskClass, logger) ?: run {
            log(logger, "autoSignInHybrid: task doInBackground missing ${taskClass.name}")
            return
        }
        output[AutoSignInContract.autoSignInHybridTaskDoInBackgroundMethod] = doInBackgroundMethod.name
        log(
            logger,
            "autoSignInHybrid matched: bridge=${jsBridgeClass.name}.${nativeNetworkProxyMethod.name} " +
                "task=${taskClass.name}.${doInBackgroundMethod.name}",
        )
    }

    private fun exactDeclaredMethod(
        clazz: Class<*>,
        name: String,
        logger: ScanLogger?,
        predicate: (Method) -> Boolean,
    ): Method? {
        val declaredMethods = scanDeclaredMethods("AutoSignIn.Native.${clazz.name}.$name", clazz, logger).orEmpty()
        return selectUniqueMethod(
            "AutoSignIn.Native.${clazz.name}.$name",
            declaredMethods.asSequence().filter { it.name == name },
            logger,
            predicate,
        )
    }

    private fun selectUniqueMethod(
        tag: String,
        methods: Sequence<Method>,
        logger: ScanLogger?,
        predicate: (Method) -> Boolean,
    ): Method? {
        return selectUniqueScanCandidate(tag, methods.filter(predicate).toList(), logger, ::describeMethod)
    }

    private fun findHybridNativeProxyTaskConstructor(
        nativeProxy: Method,
        cl: ClassLoader,
        logger: ScanLogger?,
    ): Constructor<*>? {
        val entry = ScanDexQueries.method(nativeProxy, logger) ?: return null
        // Follow the entry's same-owner dispatch helper, whose log identifies the native proxy flow.
        val dispatchers = (listOf(entry) + entry.invokes.filter {
            !it.isConstructor && it.declaredClassName == entry.declaredClassName
        }).filter { "nativeNetworkProxy" in it.usingStrings }.distinctBy { it.descriptor }
        val constructors = dispatchers.flatMap { it.invokes }.filter { method ->
            val params = method.paramTypeNames
            method.isConstructor && params.size == 7 &&
                params.take(2) == listOf("java.lang.String", "java.lang.String") &&
                params[2] in listOf("int", "java.lang.Integer") &&
                params[3] in listOf("int", "java.lang.Integer") &&
                params[4] == "long" && params[6] == "android.webkit.WebView"
        }.distinctBy { it.descriptor }
            .map { it.getConstructorInstance(cl) }
        val matches = constructors.filter(::isHybridTaskConstructor)
        return uniqueSemanticCandidate("AutoSignIn.Hybrid.TaskConstructors", matches, logger)
    }

    private fun selectTaskDoInBackgroundMethod(taskClass: Class<*>, logger: ScanLogger?): Method? {
        val candidates = scanDeclaredMethods("AutoSignIn.Hybrid.TaskDoInBackground", taskClass, logger)
            .orEmpty()
            .filter { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.parameterTypes.size == 1 &&
                        method.parameterTypes[0].isArray &&
                        method.parameterTypes[0].componentType == Any::class.java &&
                        (java.util.Map::class.java.isAssignableFrom(method.returnType) ||
                            method.returnType == Any::class.java)
            }
        if (candidates.isEmpty()) return null
        val ranked = candidates.groupBy { method ->
            if (java.util.Map::class.java.isAssignableFrom(method.returnType)) 2 else 1
        }
        val bestScore = ranked.keys.maxOrNull() ?: return null
        val best = ranked.getValue(bestScore)
        if (best.size == 1) return best.single()
        log(
            logger,
            "AutoSignIn.Hybrid.TaskDoInBackground ambiguous=" +
                best.joinToString(",") { describeMethod(it) },
        )
        return null
    }

    private fun isNetworkConstructor(constructor: Constructor<*>): Boolean {
        return constructor.parameterTypes.contentEquals(arrayOf(String::class.java))
    }

    private fun isProxyConstructor(constructor: Constructor<*>): Boolean {
        return constructor.parameterTypes.size == 1 &&
            !constructor.parameterTypes[0].isPrimitive
    }

    private fun isNativeNetworkProxyMethod(method: Method): Boolean {
        return !Modifier.isStatic(method.modifiers) &&
            method.parameterTypes.size == 7 &&
            method.parameterTypes[0] == WebView::class.java &&
            method.parameterTypes[1] == String::class.java &&
            method.parameterTypes[2] == String::class.java &&
            method.parameterTypes[3] == String::class.java &&
            method.parameterTypes[4] == JSONObject::class.java &&
            isIntType(method.parameterTypes[5]) &&
            isIntType(method.parameterTypes[6]) &&
            method.returnType != Void.TYPE
    }

    private fun isHybridTaskConstructor(constructor: Constructor<*>): Boolean {
        val types = constructor.parameterTypes
        return types.size == 7 &&
            types[0] == String::class.java &&
            types[1] == String::class.java &&
            isIntType(types[2]) &&
            isIntType(types[3]) &&
            types[4] == Long::class.javaPrimitiveType &&
            HashMap::class.java.isAssignableFrom(types[5]) &&
            types[6] == WebView::class.java
    }

    private fun isIntType(type: Class<*>): Boolean {
        return type == Integer.TYPE || type == Integer::class.java
    }

    private fun describeMethod(method: Method): String {
        val params = method.parameterTypes.joinToString(",") { it.name.substringAfterLast('.') }
        return "${method.name}($params):${method.returnType.name.substringAfterLast('.')}"
    }

    private fun describeConstructor(constructor: Constructor<*>): String {
        val params = constructor.parameterTypes.joinToString(",") { it.name.substringAfterLast('.') }
        return "${constructor.declaringClass.name.substringAfterLast('.')}($params)"
    }

    private fun log(logger: ScanLogger?, line: String) {
        HookSymbolScanDiagnostics.log(logger, line)
    }
}
