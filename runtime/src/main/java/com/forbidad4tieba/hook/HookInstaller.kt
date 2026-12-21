package com.forbidad4tieba.hook

import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.core.RuntimeHooks

object HookInstaller {
    private val records = LinkedHashMap<String, HookInstallRecord>()
    @Volatile var onInstallFailure: ((HookInstallRecord, failureKey: String?) -> Unit)? = null

    fun snapshot(): List<HookInstallRecord> = synchronized(records) { records.values.toList() }

    fun install(plan: HookInstallPlan, cl: ClassLoader) {
        for (entry in plan.entries) {
            installEntry(plan.processName, plan.phase, entry, cl)
        }
    }

    fun installEntry(
        processName: String,
        phase: String,
        entry: HookInstallEntry,
        cl: ClassLoader,
    ): HookInstallRecord {
        val start = System.nanoTime()
        val outcome = try {
            RuntimeHooks.measure(entry.id, entry.failureKey) { entry.install(cl) }
        } catch (failure: Throwable) {
            XposedCompat.log(failure)
            InstallOutcome(InstallState.FAILED, reason = "${failure.javaClass.simpleName}: ${failure.message}")
        }
        val record = HookInstallRecord(processName, phase, entry.id, outcome, System.nanoTime() - start)
        synchronized(records) { records["$phase:${entry.id}"] = record }
        when (outcome.state) {
            InstallState.FAILED, InstallState.PARTIAL, InstallState.ROLLED_BACK, InstallState.ROLLBACK_FAILED -> {
                XposedCompat.logW(record.formatLine())
                if (outcome.state != InstallState.PARTIAL) {
                    try {
                        onInstallFailure?.invoke(record, entry.failureKey)
                    } catch (reporterFailure: Throwable) {
                        runCatching {
                            XposedCompat.logW(
                                "HookInstall[${entry.id}] failure reporter failed: " +
                                    "${reporterFailure.javaClass.simpleName}: ${reporterFailure.message}",
                            )
                        }
                    }
                }
            }
            else -> XposedCompat.logD { record.formatLine() }
        }
        return record
    }
}
