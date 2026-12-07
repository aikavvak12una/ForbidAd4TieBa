package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.contract.MountCardContract
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object MountCardLinkSymbolScanner {
    private const val MOUNT_CARD_LINK_LAYOUT_CLASS =
        "com.baidu.tbadk.core.view.commonMountCard.TbMountCardLinkLayout"
    private const val MOUNT_CARD_LINK_INFO_DATA_CLASS = "com.baidu.tbadk.data.CardLinkInfoData"
    private const val MOUNT_CARD_LINK_LAYOUT_ON_CLICK_METHOD = "onClick"
    private const val MOUNT_CARD_LINK_INFO_GET_URL_METHOD = "getUrl"

    fun scan(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        val layoutClass = ScanReflection.safeFindClass(MOUNT_CARD_LINK_LAYOUT_CLASS, cl) ?: run {
            log(logger, "mountCardLinkLayout: class not found: $MOUNT_CARD_LINK_LAYOUT_CLASS")
            return
        }
        val dataClass = ScanReflection.safeFindClass(MOUNT_CARD_LINK_INFO_DATA_CLASS, cl) ?: run {
            log(logger, "mountCardLinkLayout: data class not found: $MOUNT_CARD_LINK_INFO_DATA_CLASS")
            return
        }
        val layoutMethods = declaredMethods("Layout", layoutClass, logger) ?: return
        val dataMethods = declaredMethods("Data", dataClass, logger) ?: return
        val onClickMethod = layoutMethods.singleOrNull { method ->
            ScanReflection.isMountCardLinkLayoutOnClickMethod(method, MOUNT_CARD_LINK_LAYOUT_ON_CLICK_METHOD)
        } ?: run {
            log(logger, "mountCardLinkLayout: onClick(View) not found in ${layoutClass.name}")
            return
        }
        val dataField = scanSubStep("MountCardLinkLayoutHook.DataField", logger, null) {
            ScanReflection.resolveMountCardLinkLayoutDataField(layoutClass, dataClass)
        } ?: run {
            log(logger, "mountCardLinkLayout: data field not found in ${layoutClass.name}")
            return
        }
        val getUrlMethod = dataMethods.singleOrNull { method ->
            method.name == MOUNT_CARD_LINK_INFO_GET_URL_METHOD &&
                !Modifier.isStatic(method.modifiers) &&
                method.returnType == String::class.java &&
                method.parameterTypes.isEmpty()
        } ?: run {
            log(logger, "mountCardLinkLayout: getUrl() not found in ${dataClass.name}")
            return
        }
        if (!ScanReflection.isMountCardLinkLayoutStructureValid(layoutClass, onClickMethod, dataClass, dataField, getUrlMethod)) {
            log(logger, "mountCardLinkLayout: structure mismatch ${layoutClass.name}")
            return
        }
        log(
            logger,
            "mountCardLinkLayout matched: ${layoutClass.name}.${onClickMethod.name} " +
                "data=${dataField.name} url=${dataClass.name}.${getUrlMethod.name}",
        )
        output[MountCardContract.mountCardLinkLayoutClass] = layoutClass.name
        output[MountCardContract.mountCardLinkLayoutOnClickMethod] = onClickMethod.name
        output[MountCardContract.mountCardLinkLayoutDataField] = dataField.name
        output[MountCardContract.mountCardLinkInfoDataClass] = dataClass.name
        output[MountCardContract.mountCardLinkInfoGetUrlMethod] = getUrlMethod.name
    }

    private fun declaredMethods(label: String, clazz: Class<*>, logger: ScanLogger?): List<Method>? =
        scanSubStep("MountCardLinkLayoutHook.$label.Methods", logger, null) {
            clazz.declaredMethods.toList()
        }

    private fun log(logger: ScanLogger?, line: String) {
        HookSymbolScanDiagnostics.log(logger, line)
    }
}
