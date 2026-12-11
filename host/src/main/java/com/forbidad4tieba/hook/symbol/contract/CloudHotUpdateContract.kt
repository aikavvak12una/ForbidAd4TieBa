package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.symbol.model.*
import com.forbidad4tieba.hook.symbol.scan.CloudHotUpdateSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.CloudHotUpdateSymbolScanner.TargetKind
import com.forbidad4tieba.hook.symbol.scan.scanSubStep
import com.forbidad4tieba.hook.symbol.status.HookPointStatus
import java.lang.reflect.Method

data class CloudHotUpdateTargets(
    val pmsGetPostData: Method? = null,
    val pmsProcessServiceData: Method? = null,
    val pmsRequestTaskRun: Method? = null,
    val pmsDownloadStart: Method? = null,
    val titanInstallPatch: Method? = null,
    val h5OfflineDownload: Method? = null,
    val h5OfflineFetch: Method? = null,
) {
    fun isEmpty(): Boolean =
        pmsGetPostData == null &&
            pmsProcessServiceData == null &&
            pmsRequestTaskRun == null &&
            pmsDownloadStart == null &&
            titanInstallPatch == null &&
            h5OfflineDownload == null &&
            h5OfflineFetch == null
}

data class TitanEarlyLoadTargets(
    val load: Method? = null,
    val loadInTime: Method? = null,
) {
    fun methods(): List<Method> = listOfNotNull(load, loadInTime)
}

object CloudHotUpdateContract : SymbolContract("CloudHotUpdate") {
    val pmsGetPostData = text("cloudHotUpdatePmsGetPostData")
    val pmsProcessServiceData = text("cloudHotUpdatePmsProcessServiceData")
    val pmsRequestTaskRun = text("cloudHotUpdatePmsRequestTaskRun")
    val pmsDownloadStart = text("cloudHotUpdatePmsDownloadStart")
    val titanLoad = text("cloudHotUpdateTitanLoad")
    val titanLoadInTime = text("cloudHotUpdateTitanLoadInTime")
    val titanInstallPatch = text("cloudHotUpdateTitanInstallPatch")
    val h5OfflineDownload = text("cloudHotUpdateH5OfflineDownload")
    val h5OfflineFetch = text("cloudHotUpdateH5OfflineFetch")

    private val allDependencies = SymbolDependencies(
        pmsGetPostData,
        pmsProcessServiceData,
        pmsRequestTaskRun,
        pmsDownloadStart,
        titanLoad,
        titanLoadInTime,
        titanInstallPatch,
        h5OfflineDownload,
        h5OfflineFetch,
    )

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) {
        val result = scan.runScanStep("CloudHotUpdate", scan.logger, scan.scanErrors, CloudHotUpdateSymbolScanner.ScanResult()) {
            CloudHotUpdateSymbolScanner.scan(scan.cl, scan.logger)
        }
        output[pmsGetPostData] = result.pmsGetPostData
        output[pmsProcessServiceData] = result.pmsProcessServiceData
        output[pmsRequestTaskRun] = result.pmsRequestTaskRun
        output[pmsDownloadStart] = result.pmsDownloadStart
        output[titanLoad] = result.titanLoad
        output[titanLoadInTime] = result.titanLoadInTime
        output[titanInstallPatch] = result.titanInstallPatch
        output[h5OfflineDownload] = result.h5OfflineDownload
        output[h5OfflineFetch] = result.h5OfflineFetch
    }

    fun resolveRuntimeTargets(cl: ClassLoader, symbols: HookSymbols): CloudHotUpdateTargets =
        CloudHotUpdateTargets(
            pmsGetPostData = restoreField(cl, symbols[pmsGetPostData], TargetKind.PMS_GET_POST_DATA),
            pmsProcessServiceData = restoreField(cl, symbols[pmsProcessServiceData], TargetKind.PMS_PROCESS_SERVICE_DATA),
            pmsRequestTaskRun = restoreField(cl, symbols[pmsRequestTaskRun], TargetKind.PMS_REQUEST_TASK_RUN),
            pmsDownloadStart = restoreField(cl, symbols[pmsDownloadStart], TargetKind.PMS_DOWNLOAD_START),
            titanInstallPatch = restoreField(cl, symbols[titanInstallPatch], TargetKind.TITAN_INSTALL_PATCH),
            h5OfflineDownload = restoreField(cl, symbols[h5OfflineDownload], TargetKind.H5_OFFLINE_DOWNLOAD),
            h5OfflineFetch = restoreField(cl, symbols[h5OfflineFetch], TargetKind.H5_OFFLINE_FETCH),
        )

    /**
     * Public unobfuscated Titan loader entrypoints run during Application.attachBaseContext,
     * before cached symbol hooks are installed. Resolves strictly by validated signature and fails closed.
     */
    fun resolveEarlyTitanLoadTargets(cl: ClassLoader): TitanEarlyLoadTargets =
        resolveEarlyTitanLoadTargets(cl, CloudHotUpdateSymbolScanner.TITAN_LOADER_MANAGER_CLASS)

    internal fun resolveEarlyTitanLoadTargets(cl: ClassLoader, loaderClassName: String): TitanEarlyLoadTargets =
        TitanEarlyLoadTargets(
            load = restoreField(cl, "$loaderClassName#${CloudHotUpdateSymbolScanner.TITAN_LOAD_METHOD}", TargetKind.TITAN_LOAD),
            loadInTime = restoreField(cl, "$loaderClassName#${CloudHotUpdateSymbolScanner.TITAN_LOAD_IN_TIME_METHOD}", TargetKind.TITAN_LOAD_IN_TIME),
        )

    private fun restoreField(cl: ClassLoader, descriptor: String?, kind: TargetKind): Method? {
        if (descriptor.isNullOrBlank()) return null
        return scanSubStep("CloudHotUpdate.${kind.name}.Restore", null, null as Method?) {
            CloudHotUpdateSymbolScanner.restore(cl, descriptor, kind)
        }
    }

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        val entries = listOf(
            symbols[pmsGetPostData] to TargetKind.PMS_GET_POST_DATA,
            symbols[pmsProcessServiceData] to TargetKind.PMS_PROCESS_SERVICE_DATA,
            symbols[pmsRequestTaskRun] to TargetKind.PMS_REQUEST_TASK_RUN,
            symbols[pmsDownloadStart] to TargetKind.PMS_DOWNLOAD_START,
            symbols[titanLoad] to TargetKind.TITAN_LOAD,
            symbols[titanLoadInTime] to TargetKind.TITAN_LOAD_IN_TIME,
            symbols[titanInstallPatch] to TargetKind.TITAN_INSTALL_PATCH,
            symbols[h5OfflineDownload] to TargetKind.H5_OFFLINE_DOWNLOAD,
            symbols[h5OfflineFetch] to TargetKind.H5_OFFLINE_FETCH,
        )
        for ((descriptor, kind) in entries) {
            if (descriptor != null && restoreField(cl, descriptor, kind) == null) {
                return false
            }
        }
        val h5Download = symbols[h5OfflineDownload]?.let { restoreField(cl, it, TargetKind.H5_OFFLINE_DOWNLOAD) }
        val h5Fetch = symbols[h5OfflineFetch]?.let { restoreField(cl, it, TargetKind.H5_OFFLINE_FETCH) }
        if (h5Download != null && h5Fetch != null && h5Download.declaringClass != h5Fetch.declaringClass) {
            return false
        }
        return true
    }

    internal override fun capabilities(symbols: HookSymbols): Map<String, HookFeatureStatus> {
        val missing = allDependencies.missing(symbols)
        val state = when {
            missing.isEmpty() -> HookFeatureState.FULL
            allDependencies.anyPresent(symbols) -> HookFeatureState.PARTIAL
            else -> HookFeatureState.DISABLED
        }
        val status = if (state == HookFeatureState.DISABLED) {
            HookFeatureStatus(state = state, missingCritical = missing)
        } else {
            HookFeatureStatus(state = state, missingOptional = missing)
        }
        return mapOf(HookFeatureKey.BLOCK_CLOUD_HOT_UPDATE to status)
    }

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        add("CloudHotUpdate.PmsGetPostData", symbols[pmsGetPostData] ?: "ApsCloudControlProcessor#getPostData", SymbolDependencies(pmsGetPostData).checks(symbols))
        add("CloudHotUpdate.PmsProcessServiceData", symbols[pmsProcessServiceData] ?: "ApsCloudControlProcessor#processServiceData", SymbolDependencies(pmsProcessServiceData).checks(symbols))
        add("CloudHotUpdate.PmsRequestTaskRun", symbols[pmsRequestTaskRun] ?: "RequestTask#run", SymbolDependencies(pmsRequestTaskRun).checks(symbols))
        add("CloudHotUpdate.PmsDownloadStart", symbols[pmsDownloadStart] ?: "DownloadManagerImpl#start", SymbolDependencies(pmsDownloadStart).checks(symbols))
        add("CloudHotUpdate.TitanLoad", symbols[titanLoad] ?: "LoaderManager#load", SymbolDependencies(titanLoad).checks(symbols))
        add("CloudHotUpdate.TitanLoadInTime", symbols[titanLoadInTime] ?: "LoaderManager#loadInTime", SymbolDependencies(titanLoadInTime).checks(symbols))
        add("CloudHotUpdate.TitanInstallPatch", symbols[titanInstallPatch] ?: "PatchManager#installPatch", SymbolDependencies(titanInstallPatch).checks(symbols))
        add("CloudHotUpdate.H5OfflineDownload", symbols[h5OfflineDownload] ?: "H5 offline download handler", SymbolDependencies(h5OfflineDownload).checks(symbols))
        add("CloudHotUpdate.H5OfflineFetch", symbols[h5OfflineFetch] ?: "H5 offline fetch task", SymbolDependencies(h5OfflineFetch).checks(symbols))
    }.build()

    internal override val pointOwners = listOf(
        PointOwner("CloudHotUpdate.", true, listOf(HookFeatureKey.BLOCK_CLOUD_HOT_UPDATE)),
    )
}
