package com.forbidad4tieba.hook.symbol.contract

import android.net.Uri
import android.os.Bundle
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.buildHookSymbols
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AbAndCloudHotUpdateContractTest {
    @Test
    fun abTestOptContractValidatesSignatureAndCapabilities() {
        val cl = javaClass.classLoader!!
        assertNotNull(AbTestOptContract.restore(cl, ValidAbHelper::class.java.name, "isExistSid"))
        assertNull(AbTestOptContract.restore(cl, InvalidAbHelper::class.java.name, "isExistSid"))
        assertNull(AbTestOptContract.restore(cl, ValidAbHelper::class.java.name, "otherMethod"))

        val empty = buildHookSymbols {}
        assertEquals(
            HookFeatureState.DISABLED,
            AbTestOptContract.capabilities(empty).getValue(HookFeatureKey.OPTIMIZE_AB_FLAGS).state,
        )

        val present = buildHookSymbols { set(AbTestOptContract.isExistSidMethod, "isExistSid") }
        assertEquals(
            HookFeatureState.FULL,
            AbTestOptContract.capabilities(present).getValue(HookFeatureKey.OPTIMIZE_AB_FLAGS).state,
        )
    }

    @Test
    fun cloudHotUpdateContractReportsDisabledPartialFullAndValidatesH5SameClass() {
        val cl = javaClass.classLoader!!
        val empty = buildHookSymbols {}
        assertEquals(
            HookFeatureState.DISABLED,
            CloudHotUpdateContract.capabilities(empty).getValue(HookFeatureKey.BLOCK_CLOUD_HOT_UPDATE).state,
        )
        assertTrue(CloudHotUpdateContract.isCacheValid(empty, cl))

        val partial = buildHookSymbols {
            set(CloudHotUpdateContract.titanLoad, "${FakeTitanLoader::class.java.name}#load")
            set(CloudHotUpdateContract.h5OfflineDownload, "${FakeH5Offline::class.java.name}#download")
            set(CloudHotUpdateContract.h5OfflineFetch, "${FakeH5Offline::class.java.name}#fetch")
        }
        assertEquals(
            HookFeatureState.PARTIAL,
            CloudHotUpdateContract.capabilities(partial).getValue(HookFeatureKey.BLOCK_CLOUD_HOT_UPDATE).state,
        )
        assertTrue(CloudHotUpdateContract.isCacheValid(partial, cl))

        val mismatchedH5 = buildHookSymbols {
            set(CloudHotUpdateContract.h5OfflineDownload, "${FakeH5Offline::class.java.name}#download")
            set(CloudHotUpdateContract.h5OfflineFetch, "${OtherH5Offline::class.java.name}#fetch")
        }
        assertFalse(CloudHotUpdateContract.isCacheValid(mismatchedH5, cl))

        val full = buildHookSymbols {
            set(CloudHotUpdateContract.pmsGetPostData, "${FakePmsProcessor::class.java.name}#getPostData")
            set(CloudHotUpdateContract.pmsProcessServiceData, "${FakePmsProcessor::class.java.name}#processServiceData")
            set(CloudHotUpdateContract.pmsRequestTaskRun, "${FakeRequestTask::class.java.name}#run")
            set(CloudHotUpdateContract.pmsDownloadStart, "${FakeDownloadManager::class.java.name}#start")
            set(CloudHotUpdateContract.titanLoad, "${FakeTitanLoader::class.java.name}#load")
            set(CloudHotUpdateContract.titanLoadInTime, "${FakeTitanLoader::class.java.name}#loadInTime")
            set(CloudHotUpdateContract.titanInstallPatch, "${FakePatchManager::class.java.name}#installPatch")
            set(CloudHotUpdateContract.h5OfflineDownload, "${FakeH5Offline::class.java.name}#download")
            set(CloudHotUpdateContract.h5OfflineFetch, "${FakeH5Offline::class.java.name}#fetch")
        }
        assertEquals(
            HookFeatureState.FULL,
            CloudHotUpdateContract.capabilities(full).getValue(HookFeatureKey.BLOCK_CLOUD_HOT_UPDATE).state,
        )
        assertTrue(CloudHotUpdateContract.isCacheValid(full, cl))
        val runtimeTargets = CloudHotUpdateContract.resolveRuntimeTargets(cl, full)
        assertNotNull(runtimeTargets.pmsGetPostData)
        assertNotNull(runtimeTargets.pmsProcessServiceData)
        assertNotNull(runtimeTargets.pmsRequestTaskRun)
        assertNotNull(runtimeTargets.pmsDownloadStart)
        assertNotNull(runtimeTargets.titanInstallPatch)
        assertNotNull(runtimeTargets.h5OfflineDownload)
        assertNotNull(runtimeTargets.h5OfflineFetch)

        val earlyTargets = CloudHotUpdateContract.resolveEarlyTitanLoadTargets(cl, FakeTitanLoader::class.java.name)
        assertEquals(2, earlyTargets.methods().size)
    }

    object ValidAbHelper {
        @JvmStatic
        fun isExistSid(sid: String?): Boolean = false
    }

    class InvalidAbHelper {
        fun isExistSid(sid: String?): Boolean = false
    }

    class FakePmsProcessor {
        fun getPostData(tag: String?, force: Boolean, extra: JSONObject?): Any? = null
        fun processServiceData(response: Any?, callback: Any?) = Unit
    }

    class FakeRequestTask {
        fun run() = Unit
    }

    class FakeDownloadManager {
        fun start(items: List<Any>?, options: Any?, callback: Any?) = Unit
    }

    class FakeTitanLoader {
        fun load(): Int = 0
        fun loadInTime(): Int = 0
    }

    class FakePatchManager {
        fun installPatch(uri: Uri?, bundle: Bundle?, observer: Any?) = Unit
    }

    class FakeH5Offline {
        fun fetch() = Unit

        companion object {
            @JvmStatic
            fun download(name: String, info: Any) = Unit
        }
    }

    class OtherH5Offline {
        fun fetch() = Unit
    }
}
