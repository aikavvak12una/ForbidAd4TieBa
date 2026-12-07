package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.contract.PlainUrlContract
import com.forbidad4tieba.hook.symbol.model.*
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object PlainUrlMessageSymbolScanner {
    private const val CLICK_MESSAGE_CMD = 2001332
    private const val MESSAGE_MANAGER_CLASS = "com.baidu.adp.framework.MessageManager"
    private const val RESPONSED_MESSAGE_CLASS = "com.baidu.adp.framework.message.ResponsedMessage"
    private const val CUSTOM_RESPONSED_MESSAGE_CLASS =
        "com.baidu.adp.framework.message.CustomResponsedMessage"
    private const val APPLICATION_CLASS = "com.baidu.tbadk.core.TbadkCoreApplication"
    private const val GET_CMD_METHOD = "getCmd"
    private const val GET_DATA_METHOD = "getData"
    private const val GET_INST_METHOD = "getInst"

    fun scan(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        val messageManagerClass = safeFindClass(MESSAGE_MANAGER_CLASS, cl) ?: run {
            log(logger, "plainUrlMessage: class not found: $MESSAGE_MANAGER_CLASS")
            return
        }
        val responsedMessageClass = safeFindClass(RESPONSED_MESSAGE_CLASS, cl) ?: run {
            log(logger, "plainUrlMessage: class not found: $RESPONSED_MESSAGE_CLASS")
            return
        }
        val customResponsedMessageClass = safeFindClass(CUSTOM_RESPONSED_MESSAGE_CLASS, cl) ?: run {
            log(logger, "plainUrlMessage: class not found: $CUSTOM_RESPONSED_MESSAGE_CLASS")
            return
        }
        val applicationClass = safeFindClass(APPLICATION_CLASS, cl) ?: run {
            log(logger, "plainUrlMessage: class not found: $APPLICATION_CLASS")
            return
        }
        if (!responsedMessageClass.isAssignableFrom(customResponsedMessageClass)) {
            log(logger, "plainUrlMessage: CustomResponsedMessage hierarchy mismatch")
            return
        }
        val messageManagerMethods = declaredMethods("MessageManager", messageManagerClass, logger) ?: return
        val responsedMessageMethods = declaredMethods("ResponsedMessage", responsedMessageClass, logger) ?: return
        val customResponsedMessageMethods = declaredMethods("CustomResponsedMessage", customResponsedMessageClass, logger) ?: return
        val applicationMethods = declaredMethods("TbadkCoreApplication", applicationClass, logger) ?: return

        val dispatchMethod = messageManagerMethods.singleOrNull { method ->
            ScanReflection.isPlainUrlMessageDispatchMethod(method, responsedMessageClass)
        } ?: run {
            log(logger, "plainUrlMessage: dispatchResponsedMessage(ResponsedMessage) not found")
            return
        }
        val getCmdMethod = responsedMessageMethods.singleOrNull { method ->
            method.name == GET_CMD_METHOD &&
                !Modifier.isStatic(method.modifiers) &&
                method.parameterTypes.isEmpty() &&
                isIntType(method.returnType)
        } ?: run {
            log(logger, "plainUrlMessage: ResponsedMessage.getCmd() not found")
            return
        }
        val getDataMethod = customResponsedMessageMethods.singleOrNull { method ->
            method.name == GET_DATA_METHOD &&
                !Modifier.isStatic(method.modifiers) &&
                method.parameterTypes.isEmpty() &&
                method.returnType == Any::class.java
        } ?: run {
            log(logger, "plainUrlMessage: CustomResponsedMessage.getData() not found")
            return
        }
        val getInstMethod = applicationMethods.singleOrNull { method ->
            method.name == GET_INST_METHOD &&
                Modifier.isStatic(method.modifiers) &&
                method.parameterTypes.isEmpty() &&
                applicationClass.isAssignableFrom(method.returnType)
        } ?: run {
            log(logger, "plainUrlMessage: TbadkCoreApplication.getInst() not found")
            return
        }

        log(
            logger,
            "plainUrlMessage matched: ${messageManagerClass.name}.${dispatchMethod.name} cmd=$CLICK_MESSAGE_CMD",
        )
        output[PlainUrlContract.plainUrlMessageManagerClass] = messageManagerClass.name
        output[PlainUrlContract.plainUrlMessageDispatchMethod] = dispatchMethod.name
        output[PlainUrlContract.plainUrlResponsedMessageClass] = responsedMessageClass.name
        output[PlainUrlContract.plainUrlResponsedMessageGetCmdMethod] = getCmdMethod.name
        output[PlainUrlContract.plainUrlCustomResponsedMessageClass] = customResponsedMessageClass.name
        output[PlainUrlContract.plainUrlCustomResponsedMessageGetDataMethod] = getDataMethod.name
        output[PlainUrlContract.plainUrlApplicationClass] = applicationClass.name
        output[PlainUrlContract.plainUrlApplicationGetInstMethod] = getInstMethod.name
        scanSubStepInto("PlainUrlMessage.Payload", logger, output) { staged ->
            PlainUrlMessageDataSymbolScanner.scan(cl, logger, staged)
        }
    }

    private fun safeFindClass(name: String, cl: ClassLoader): Class<*>? =
        ScanReflection.safeFindClass(name, cl)

    private fun isIntType(type: Class<*>): Boolean =
        ScanReflection.isIntType(type)

    private fun declaredMethods(
        label: String,
        clazz: Class<*>,
        logger: ScanLogger?,
    ): List<Method>? {
        return scanSubStep("PlainUrlMessageHook.$label.Methods", logger, null) {
            clazz.declaredMethods.toList()
        }
    }

    private fun log(logger: ScanLogger?, line: String) {
        HookSymbolScanDiagnostics.log(logger, line)
    }
}
