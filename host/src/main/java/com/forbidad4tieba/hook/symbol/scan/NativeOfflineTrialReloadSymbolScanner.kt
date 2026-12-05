package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets.Family
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets.FieldSpec
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets.MethodSpec
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Modifier
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.MethodData

internal object NativeOfflineTrialReloadSymbolScanner {
    private const val TAG = "NativeOfflineTrial.Reload"
    private const val PB_PAGE_ENDPOINT = "c/f/pb/page?cmd=309751&format=protobuf"
    private const val AD_BID_ENDPOINT = "c/b/ad/adBid?cmd=309757&format=protobuf"

    fun scanModern(cl: ClassLoader, logger: ScanLogger?): String? = ScanDexQueries.query("$TAG.Modern", logger) { bridge ->
        val evidence = Evidence(bridge, logger)
        with(evidence) { scanModern(cl) }
    }

    fun scanLegacy(cl: ClassLoader, logger: ScanLogger?): String? = ScanDexQueries.query("$TAG.Legacy", logger) { bridge ->
        val evidence = Evidence(bridge, logger)
        with(evidence) { scanLegacy(cl) }
    }

    private class Evidence(val bridge: DexKitBridge, val logger: ScanLogger?) {
        fun <Value> one(label: String, candidates: List<Value>): Value = requireNotNull(
            uniqueSemanticCandidate("$TAG.$label", candidates.distinct(), logger),
        ) { "Missing or ambiguous native offline reload $label" }

        fun findEndpointSubclasses(endpoint: String, ancestorName: String): List<ClassData> = bridge.findMethod(
            FindMethod.create().searchPackages("com.baidu.tieba").matcher(MethodMatcher.create().addEqString(endpoint)),
        ).mapNotNull { method ->
            bridge.getClassData(method.declaredClassName)
        }.filter { clazz ->
            !Modifier.isInterface(clazz.modifiers) && !Modifier.isAbstract(clazz.modifiers) &&
                generateSequence(clazz.superClass) { it.superClass }.any { it.name == ancestorName }
        }.distinctBy { it.name }
    }

    private fun Evidence.scanModern(cl: ClassLoader): String {
        val baseClass = requireNotNull(bridge.getClassData(NativeOfflineTrialReloadTargets.BASE_REQUEST_MODEL_CLASS)) {
            "Missing BaseRequestModel"
        }

        val pageBrowserFull = one(
            "PageBrowserFull",
            findEndpointSubclasses(PB_PAGE_ENDPOINT, NativeOfflineTrialReloadTargets.BASE_REQUEST_MODEL_CLASS),
        )
        val pageBrowserAdx = one(
            "PageBrowserAdx",
            findEndpointSubclasses(AD_BID_ENDPOINT, NativeOfflineTrialReloadTargets.BASE_REQUEST_MODEL_CLASS),
        )
        val baseRequestData = one(
            "BaseRequestData",
            baseClass.methods.filter { method ->
                !method.isConstructor &&
                    !Modifier.isStatic(method.modifiers) &&
                    !Modifier.isAbstract(method.modifiers) &&
                    method.returnTypeName == "java.lang.Object" &&
                    method.paramTypeNames == listOf(NativeOfflineTrialReloadTargets.CONTINUATION_CLASS)
            },
        )
        val baseOldMessage = one(
            "BaseOldMessage",
            baseClass.fields.filter { field ->
                !Modifier.isStatic(field.modifiers) &&
                    !Modifier.isFinal(field.modifiers) &&
                    field.typeName == NativeOfflineTrialReloadTargets.HTTP_MESSAGE_CLASS
            },
        )
        val baseRequestType = one(
            "BaseRequestType",
            baseClass.fields.filter { field ->
                !Modifier.isStatic(field.modifiers) &&
                    !Modifier.isFinal(field.modifiers) &&
                    !Modifier.isVolatile(field.modifiers) &&
                    field.typeName == "int"
            },
        )
        val baseTryNotify = one(
            "BaseTryNotify",
            baseClass.methods.filter { method ->
                !method.isConstructor &&
                    !Modifier.isStatic(method.modifiers) &&
                    !Modifier.isAbstract(method.modifiers) &&
                    Modifier.isPublic(method.modifiers) &&
                    Modifier.isFinal(method.modifiers) &&
                    method.returnTypeName == "void" &&
                    method.paramTypeNames == listOf("int", "java.lang.Throwable") &&
                    method.usingStrings.containsAll(listOf("处理结果，缓存model=", " resultLatch=", " resultCode=", " mResult=")) &&
                    method.calls("java.util.concurrent.CountDownLatch", "getCount") &&
                    method.calls("java.util.concurrent.CountDownLatch", "countDown") &&
                    method.calls("com.baidu.adp.lib.safe.UiUtils", "runOnUiThreadImmediately")
            },
        )
        val baseNotifyCallers = baseTryNotify.callers.flatMap { caller ->
            listOf(caller) + if (caller.declaredClassName == baseClass.name && Modifier.isStatic(caller.modifiers)) {
                caller.callers.toList()
            } else emptyList()
        }.distinctBy { it.descriptor }
        val baseResult = one(
            "BaseResult",
            baseClass.fields.filter { field ->
                !Modifier.isStatic(field.modifiers) &&
                    !Modifier.isFinal(field.modifiers) &&
                    Modifier.isVolatile(field.modifiers) &&
                    field.typeName == "java.lang.Object" &&
                    baseTryNotify.reads(field) && baseRequestData.writesDirectlyOrViaSetter(field) &&
                    baseNotifyCallers.any { it.writesDirectlyOrViaSetter(field) }
            },
        )
        val baseContinuation = one(
            "BaseContinuation",
            baseClass.fields.filter { field ->
                !Modifier.isStatic(field.modifiers) &&
                    !Modifier.isFinal(field.modifiers) &&
                    field.typeName == NativeOfflineTrialReloadTargets.CANCELLABLE_CONTINUATION_CLASS &&
                    baseRequestData.writesDirectlyOrViaSetter(field) && baseTryNotify.reads(field) &&
                    baseClass.methods.any { publication ->
                        publication.reads(field) && publication.reads(baseResult) &&
                            publication.invokes.any { call ->
                                call.declaredClassName == NativeOfflineTrialReloadTargets.CANCELLABLE_CONTINUATION_CLASS &&
                                    call.methodName == "isActive" && call.paramTypeNames.isEmpty() && call.returnTypeName == "boolean"
                            }
                    }
            },
        )
        val baseResultLatch = one(
            "BaseResultLatch",
            baseClass.fields.filter { field ->
                !Modifier.isStatic(field.modifiers) &&
                    Modifier.isFinal(field.modifiers) &&
                    field.typeName == "java.util.concurrent.CountDownLatch" &&
                    baseTryNotify.reads(field)
            },
        )

        return NativeOfflineTrialReloadTargets.encodeDescriptor(
            Family.MODERN,
            full = pageBrowserFull.name,
            adx = pageBrowserAdx.name,
            methods = mapOf("request" to baseRequestData.toSpec(), "notify" to baseTryNotify.toSpec()),
            fields = mapOf(
                "message" to baseOldMessage.toSpec(),
                "requestType" to baseRequestType.toSpec(),
                "result" to baseResult.toSpec(),
                "continuation" to baseContinuation.toSpec(),
                "latch" to baseResultLatch.toSpec(),
            ),
        ).also { NativeOfflineTrialReloadTargets.Modern(cl, it) }
    }

    private fun Evidence.scanLegacy(cl: ClassLoader): String {
        val commonClass = requireNotNull(bridge.getClassData(NativeOfflineTrialReloadTargets.COMMON_REQUEST_MODEL_CLASS)) {
            "Missing CommonRequestModel"
        }
        val legacyFull = one(
            "LegacyFull",
            findEndpointSubclasses(PB_PAGE_ENDPOINT, NativeOfflineTrialReloadTargets.COMMON_REQUEST_MODEL_CLASS),
        )
        val legacyAdx = one(
            "LegacyAdx",
            findEndpointSubclasses(AD_BID_ENDPOINT, NativeOfflineTrialReloadTargets.COMMON_REQUEST_MODEL_CLASS),
        )

        val commonVoidMethods = commonClass.methods.filter { method ->
            !method.isConstructor &&
                !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                Modifier.isPublic(method.modifiers) &&
                Modifier.isFinal(method.modifiers) &&
                method.returnTypeName == "void" &&
                method.paramTypeNames.isEmpty()
        }.distinctBy { it.descriptor }
        require(commonVoidMethods.size == 2) {
            "Expected exactly 2 public final void() methods on CommonRequestModel, found ${commonVoidMethods.size}"
        }
        val commonTryNotify = one(
            "CommonTryNotify",
            commonClass.methods.filter { method ->
                !method.isConstructor &&
                    !Modifier.isStatic(method.modifiers) &&
                    !Modifier.isAbstract(method.modifiers) &&
                    Modifier.isPublic(method.modifiers) &&
                    Modifier.isFinal(method.modifiers) &&
                    method.returnTypeName == "void" &&
                    method.paramTypeNames == listOf("int") &&
                    method.usingStrings.containsAll(listOf(" resultLatch=", " resultCode=", " callback=")) &&
                    method.calls("java.util.concurrent.CountDownLatch", "getCount") &&
                    method.calls("java.util.concurrent.CountDownLatch", "countDown") &&
                    method.calls("com.baidu.adp.lib.safe.UiUtils", "runOnUiThreadImmediately")
            },
        )
        val commonResultLatch = one(
            "CommonResultLatch",
            commonClass.fields.filter { field ->
                !Modifier.isStatic(field.modifiers) &&
                    Modifier.isFinal(field.modifiers) &&
                    field.typeName == "java.util.concurrent.CountDownLatch" &&
                    commonTryNotify.reads(field)
            },
        )
        val commonResult = one(
            "CommonResult",
            commonClass.fields.filter { field ->
                !Modifier.isStatic(field.modifiers) &&
                    !Modifier.isFinal(field.modifiers) &&
                    Modifier.isVolatile(field.modifiers) &&
                    field.typeName == "java.lang.Object"
            },
        )

        fun hierarchyFieldsBeforeCommon(leaf: ClassData): List<FieldData> =
            generateSequence(leaf) { it.superClass }
                .takeWhile { it.name != NativeOfflineTrialReloadTargets.COMMON_REQUEST_MODEL_CLASS }
                .flatMap { it.fields.asSequence() }
                .filter { !Modifier.isStatic(it.modifiers) && !Modifier.isFinal(it.modifiers) }
                .distinctBy { it.descriptor }
                .toList()

        val legacyFullFields = hierarchyFieldsBeforeCommon(legacyFull)
        val legacyFullOldMessage = one(
            "LegacyFullOldMessage",
            legacyFullFields.filter { it.typeName == NativeOfflineTrialReloadTargets.HTTP_MESSAGE_CLASS },
        )
        val legacyFullUpdateType = one(
            "LegacyFullUpdateType",
            legacyFullFields.filter { it.typeName == "int" && !Modifier.isVolatile(it.modifiers) },
        )
        val legacyAdxOldMessage = one(
            "LegacyAdxOldMessage",
            hierarchyFieldsBeforeCommon(legacyAdx).filter {
                it.typeName == NativeOfflineTrialReloadTargets.HTTP_MESSAGE_CLASS
            },
        )

        val sortedCommonMethods = commonVoidMethods.sortedBy { it.descriptor }
        return NativeOfflineTrialReloadTargets.encodeDescriptor(
            Family.LEGACY,
            full = legacyFull.name,
            adx = legacyAdx.name,
            methods = mapOf(
                "request" to sortedCommonMethods[0].toSpec(),
                "requestSuper" to sortedCommonMethods[1].toSpec(),
                "notify" to commonTryNotify.toSpec(),
            ),
            fields = mapOf(
                "result" to commonResult.toSpec(),
                "latch" to commonResultLatch.toSpec(),
                "fullMessage" to legacyFullOldMessage.toSpec(),
                "requestType" to legacyFullUpdateType.toSpec(),
                "adxMessage" to legacyAdxOldMessage.toSpec(),
            ),
        ).also { NativeOfflineTrialReloadTargets.Legacy(cl, it) }
    }

    private fun MethodData.toSpec() = MethodSpec(declaredClassName, methodName, paramTypeNames, returnTypeName, Modifier.isStatic(modifiers))

    private fun FieldData.toSpec() = FieldSpec(declaredClassName, fieldName, typeName)

    private fun MethodData.reads(field: FieldData): Boolean = usingFields.any {
        it.usingType.isRead() && it.field.descriptor == field.descriptor
    }

    private fun MethodData.writes(field: FieldData): Boolean = usingFields.any {
        it.usingType.isWrite() && it.field.descriptor == field.descriptor
    }

    private fun MethodData.writesDirectlyOrViaSetter(field: FieldData): Boolean =
        writes(field) || invokes.any { setter ->
            setter.declaredClassName == field.declaredClassName &&
                Modifier.isStatic(setter.modifiers) && setter.returnTypeName == "void" &&
                setter.paramTypeNames == listOf(field.declaredClassName, field.typeName) && setter.writes(field)
        }
}
