package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.symbol.model.ScanLogger
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object CloudHotUpdateSymbolScanner {
    internal const val PMS_PROCESSOR_CLASS = "com.baidu.searchbox.pms.init.ApsCloudControlProcessor"
    internal const val PMS_REQUEST_TASK_CLASS = "com.baidu.searchbox.pms.init.request.RequestTask"
    internal const val PMS_DOWNLOAD_MANAGER_CLASS = "com.baidu.searchbox.pms.download.DownloadManagerImpl"
    internal const val TITAN_LOADER_MANAGER_CLASS = "com.baidu.titan.sdk.loader.LoaderManager"
    internal const val TITAN_PATCH_MANAGER_CLASS = "com.baidu.titan.sdk.pm.PatchManager"

    internal const val PMS_GET_POST_DATA_METHOD = "getPostData"
    internal const val PMS_PROCESS_SERVICE_DATA_METHOD = "processServiceData"
    internal const val PMS_REQUEST_TASK_RUN_METHOD = "run"
    internal const val PMS_DOWNLOAD_START_METHOD = "start"
    internal const val TITAN_LOAD_METHOD = "load"
    internal const val TITAN_LOAD_IN_TIME_METHOD = "loadInTime"
    internal const val TITAN_INSTALL_PATCH_METHOD = "installPatch"

    private const val H5_OFFLINE_DOWNLOAD_ANCHOR = "Offline 根据离线包配置下载离线包："
    private const val H5_OFFLINE_REMOVE_ANCHOR = "根据离线包配置移除本地离线包："
    private const val H5_OFFLINE_FETCH_ANCHOR = "c/s/getWebviewCacheInfo"

    internal enum class TargetKind {
        PMS_GET_POST_DATA,
        PMS_PROCESS_SERVICE_DATA,
        PMS_REQUEST_TASK_RUN,
        PMS_DOWNLOAD_START,
        TITAN_LOAD,
        TITAN_LOAD_IN_TIME,
        TITAN_INSTALL_PATCH,
        H5_OFFLINE_DOWNLOAD,
        H5_OFFLINE_FETCH,
    }

    internal data class ScanResult(
        val pmsGetPostData: String? = null,
        val pmsProcessServiceData: String? = null,
        val pmsRequestTaskRun: String? = null,
        val pmsDownloadStart: String? = null,
        val titanLoad: String? = null,
        val titanLoadInTime: String? = null,
        val titanInstallPatch: String? = null,
        val h5OfflineDownload: String? = null,
        val h5OfflineFetch: String? = null,
    )

    fun scan(cl: ClassLoader, logger: ScanLogger?): ScanResult {
        val (h5Download, h5Fetch) = scanH5Offline(cl, logger)
        return ScanResult(
            pmsGetPostData = verifyKnownMethod(cl, PMS_PROCESSOR_CLASS, PMS_GET_POST_DATA_METHOD, TargetKind.PMS_GET_POST_DATA, logger),
            pmsProcessServiceData = verifyKnownMethod(cl, PMS_PROCESSOR_CLASS, PMS_PROCESS_SERVICE_DATA_METHOD, TargetKind.PMS_PROCESS_SERVICE_DATA, logger),
            pmsRequestTaskRun = verifyKnownMethod(cl, PMS_REQUEST_TASK_CLASS, PMS_REQUEST_TASK_RUN_METHOD, TargetKind.PMS_REQUEST_TASK_RUN, logger),
            pmsDownloadStart = verifyKnownMethod(cl, PMS_DOWNLOAD_MANAGER_CLASS, PMS_DOWNLOAD_START_METHOD, TargetKind.PMS_DOWNLOAD_START, logger),
            titanLoad = verifyKnownMethod(cl, TITAN_LOADER_MANAGER_CLASS, TITAN_LOAD_METHOD, TargetKind.TITAN_LOAD, logger),
            titanLoadInTime = verifyKnownMethod(cl, TITAN_LOADER_MANAGER_CLASS, TITAN_LOAD_IN_TIME_METHOD, TargetKind.TITAN_LOAD_IN_TIME, logger),
            titanInstallPatch = verifyKnownMethod(cl, TITAN_PATCH_MANAGER_CLASS, TITAN_INSTALL_PATCH_METHOD, TargetKind.TITAN_INSTALL_PATCH, logger),
            h5OfflineDownload = h5Download,
            h5OfflineFetch = h5Fetch,
        )
    }

    private fun verifyKnownMethod(
        cl: ClassLoader,
        className: String,
        methodName: String,
        kind: TargetKind,
        logger: ScanLogger?,
    ): String? = scanSubStep("CloudHotUpdate.${kind.name}", logger, null as String?) {
        val descriptor = "$className#$methodName"
        val resolved = restore(cl, descriptor, kind) ?: return@scanSubStep null
        "${resolved.declaringClass.name}#${resolved.name}"
    }

    private fun scanH5Offline(cl: ClassLoader, logger: ScanLogger?): Pair<String?, String?> {
        val owners = ScanDexQueries.classesUsingStrings(logger, H5_OFFLINE_DOWNLOAD_ANCHOR)
        val methods = owners.flatMap { ScanDexQueries.methods(it, logger) }
        val downloadCandidate = uniqueSemanticCandidate(
            "CloudHotUpdate.H5OfflineDownload",
            methods.filter {
                isShape(TargetKind.H5_OFFLINE_DOWNLOAD, it.modifiers, it.returnTypeName, it.paramTypeNames) &&
                    it.usingStrings.containsAll(listOf(H5_OFFLINE_DOWNLOAD_ANCHOR, H5_OFFLINE_REMOVE_ANCHOR))
            },
            logger,
        )
        val ownerClassName = downloadCandidate?.declaredClassName
        val ownerMethods = if (ownerClassName != null) {
            methods.filter { it.declaredClassName == ownerClassName }
        } else {
            ScanDexQueries.classesUsingStrings(logger, H5_OFFLINE_FETCH_ANCHOR)
                .flatMap { ScanDexQueries.methods(it, logger) }
        }
        val fetchCandidate = uniqueSemanticCandidate(
            "CloudHotUpdate.H5OfflineFetch",
            ownerMethods.filter {
                isShape(TargetKind.H5_OFFLINE_FETCH, it.modifiers, it.returnTypeName, it.paramTypeNames) &&
                    H5_OFFLINE_FETCH_ANCHOR in it.usingStrings
            },
            logger,
        )
        return toDescriptor(cl, downloadCandidate, TargetKind.H5_OFFLINE_DOWNLOAD) to
            toDescriptor(cl, fetchCandidate, TargetKind.H5_OFFLINE_FETCH)
    }

    private fun toDescriptor(cl: ClassLoader, candidate: MethodData?, kind: TargetKind): String? {
        val member = candidate?.getMethodInstance(cl) ?: return null
        if (!isShape(kind, member.modifiers, member.returnType.name, member.parameterTypes.map { it.name })) {
            return null
        }
        return "${member.declaringClass.name}#${member.name}"
    }

    internal fun restore(cl: ClassLoader, descriptor: String, kind: TargetKind): Method? {
        val parts = descriptor.split('#')
        if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) return null
        val owner = ScanReflection.safeFindClass(parts[0], cl) ?: return null
        return owner.declaredMethods.singleOrNull { method ->
            method.name == parts[1] &&
                isShape(kind, method.modifiers, method.returnType.name, method.parameterTypes.map { it.name })
        }?.apply { isAccessible = true }
    }

    internal fun isShape(kind: TargetKind, modifiers: Int, returnType: String, params: List<String>): Boolean {
        if (Modifier.isAbstract(modifiers)) return false
        return when (kind) {
            TargetKind.PMS_GET_POST_DATA ->
                !Modifier.isStatic(modifiers) &&
                    returnType != "void" &&
                    params == listOf("java.lang.String", "boolean", "org.json.JSONObject")

            TargetKind.PMS_PROCESS_SERVICE_DATA ->
                !Modifier.isStatic(modifiers) &&
                    returnType == "void" &&
                    params.size == 2 &&
                    params.all { it !in PRIMITIVES }

            TargetKind.PMS_REQUEST_TASK_RUN ->
                !Modifier.isStatic(modifiers) &&
                    returnType == "void" &&
                    params.isEmpty()

            TargetKind.PMS_DOWNLOAD_START ->
                !Modifier.isStatic(modifiers) &&
                    returnType == "void" &&
                    params.size == 3 &&
                    params[0] == "java.util.List" &&
                    params[1] !in PRIMITIVES &&
                    params[2] !in PRIMITIVES

            TargetKind.TITAN_LOAD,
            TargetKind.TITAN_LOAD_IN_TIME ->
                !Modifier.isStatic(modifiers) &&
                    returnType == "int" &&
                    params.isEmpty()

            TargetKind.TITAN_INSTALL_PATCH ->
                !Modifier.isStatic(modifiers) &&
                    returnType == "void" &&
                    params.size == 3 &&
                    params[0] == "android.net.Uri" &&
                    params[1] == "android.os.Bundle" &&
                    params[2] !in PRIMITIVES

            TargetKind.H5_OFFLINE_DOWNLOAD ->
                Modifier.isStatic(modifiers) &&
                    returnType == "void" &&
                    params.size == 2 &&
                    params[0] == "java.lang.String" &&
                    params[1] !in PRIMITIVES

            TargetKind.H5_OFFLINE_FETCH ->
                !Modifier.isStatic(modifiers) &&
                    returnType == "void" &&
                    params.isEmpty()
        }
    }

    private val PRIMITIVES = setOf("boolean", "byte", "char", "short", "int", "long", "float", "double", "void")
}
