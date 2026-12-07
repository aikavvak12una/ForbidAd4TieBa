package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.contract.StrategyAdContract
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.io.IOException
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object StrategyAdSymbolScanner {
    fun scan(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        scanSubStepInto("StrategyAdHook.SplashAdHelper", logger, output) { staged ->
            val match = ScanReflection.runRules(cl, listOf(SplashAdHelperRule()), logger, "splashAdHelper")
                ?: return@scanSubStepInto
            staged[StrategyAdContract.splashAdHelperClass] = match.className
            staged[StrategyAdContract.splashAdHelperMethod] = match.methodName
        }
        scanSubStepInto("StrategyAdHook.CloseAdData", logger, output) { staged ->
            val match = ScanReflection.runRules(cl, listOf(CloseAdDataRule()), logger, "closeAdData")
                ?: return@scanSubStepInto
            val parts = match.methodName.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            staged[StrategyAdContract.closeAdDataClass] = match.className
            if (parts.size >= 2) {
                staged[StrategyAdContract.closeAdDataMethodG1] = parts[0]
                staged[StrategyAdContract.closeAdDataMethodJ1] = parts.drop(1).joinToString(",")
            }
        }
        scanSubStepInto("StrategyAdHook.Zga", logger, output) { staged ->
            val match = ScanReflection.runRules(cl, listOf(BiddingCodecRule()), logger, "zga")
                ?: return@scanSubStepInto
            val candidateMethods = match.methodName.split(",").filter { it.isNotBlank() }.distinct()
            if (!isZgaScanResultValid(cl, match.className, candidateMethods, logger)) {
                HookSymbolScanDiagnostics.log(
                    logger,
                    "zga scan rejected: class=${match.className}, methods=${candidateMethods.joinToString(",")}",
                )
                return@scanSubStepInto
            }
            staged[StrategyAdContract.zgaClass] = match.className
            staged[StrategyAdContract.zgaMethods] = candidateMethods
        }
    }

    private fun isZgaScanResultValid(
        cl: ClassLoader,
        className: String,
        methodNames: List<String>,
        logger: ScanLogger?,
    ): Boolean {
        if (methodNames.isEmpty()) return false
        return try {
            val cls = ScanReflection.safeFindClass(className, cl) ?: return false
            if (cls.isInterface || Modifier.isAbstract(cls.modifiers)) return false
            val methods = declaredMethods("Zga", cls, logger) ?: return false
            val hasIoException = methodNames.any { methodName ->
                methods.any { method ->
                    method.name == methodName &&
                        Modifier.isStatic(method.modifiers) &&
                        !Modifier.isAbstract(method.modifiers) &&
                        method.returnType == String::class.java &&
                        method.parameterTypes.size == 1 &&
                        method.parameterTypes[0] == String::class.java &&
                        method.exceptionTypes.any { ex -> ex == IOException::class.java }
                }
            }
            if (!hasIoException) return false
            methodNames.all { methodName ->
                methods.any { method ->
                    method.name == methodName &&
                        Modifier.isStatic(method.modifiers) &&
                        !Modifier.isAbstract(method.modifiers) &&
                        method.returnType == String::class.java &&
                        method.parameterTypes.size == 1 &&
                        method.parameterTypes[0] == String::class.java
                }
            }
        } catch (t: Throwable) {
            HookSymbolScanDiagnostics.log(
                logger,
                "zga scan validate failed: ${HookSymbolScanDiagnostics.sanitizeScanStatusText(
                    HookSymbolScanDiagnostics.formatScanException(t),
                )}",
            )
            false
        }
    }

    private fun declaredMethods(
        label: String,
        clazz: Class<*>,
        logger: ScanLogger?,
    ): List<Method>? {
        return scanSubStep("StrategyAdHook.$label.Methods", logger, null) {
            clazz.declaredMethods.toList()
        }
    }

}
