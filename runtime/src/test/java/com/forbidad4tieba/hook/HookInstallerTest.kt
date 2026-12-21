package com.forbidad4tieba.hook

import android.util.Log
import com.forbidad4tieba.hook.core.RuntimeHooks
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HookInstallerTest {
    private val classLoader = checkNotNull(javaClass.classLoader)
    private val handles = mutableListOf<XposedInterface.HookHandle>()
    private var previousReporter: ((HookInstallRecord, String?) -> Unit)? = null
    private var nativeInstallations = 0

    @Before fun setUp() {
        previousReporter = HookInstaller.onInstallFailure
        HookInstaller.onInstallFailure = null
        Log.entries.clear()
    }

    @After fun tearDown() {
        HookInstaller.onInstallFailure = previousReporter
        handles.asReversed().forEach { it.unhook() }
        Log.entries.clear()
    }

    @Test fun reporterExceptionPreservesOriginalInstallRecord() {
        val installFailure = IllegalArgumentException("original install failure")
        val reporterFailure = IllegalStateException("reporter unavailable")
        var reportedRecord: HookInstallRecord? = null
        var reportedKey: String? = null
        HookInstaller.onInstallFailure = { record, failureKey ->
            reportedRecord = record
            reportedKey = failureKey
            throw reporterFailure
        }
        val entry = HookInstallEntry("reporter-original-failure", "original-setting") {
            throw installFailure
        }

        val record = HookInstaller.installEntry(
            "com.baidu.tieba", "reporter-record-test", entry, classLoader,
        )

        assertSame(reportedRecord, record)
        assertSame(record, HookInstaller.snapshot().single {
            it.phase == "reporter-record-test" && it.id == entry.id
        })
        assertEquals("original-setting", reportedKey)
        assertEquals("com.baidu.tieba", record.process)
        assertEquals("reporter-record-test", record.phase)
        assertEquals(entry.id, record.id)
        assertEquals(InstallState.FAILED, record.outcome.state)
        assertEquals(0, record.outcome.installedCount)
        assertEquals("IllegalArgumentException: original install failure", record.outcome.reason)
        assertTrue(record.elapsedNanos >= 0)
        assertTrue(Log.entries.any {
            it.contains(entry.id) && it.contains("reporter failed") && it.contains("reporter unavailable")
        })
    }

    @Test fun reporterExceptionDoesNotPreventNextPlanEntryInstalling() {
        val executed = mutableListOf<String>()
        val reported = mutableListOf<HookInstallRecord>()
        HookInstaller.onInstallFailure = { record, _ ->
            reported += record
            throw IllegalStateException("reporter unavailable")
        }
        val first = HookInstallEntry("reporter-plan-failure", "failed-setting") {
            executed += "first"
            throw IllegalArgumentException("original plan failure")
        }
        val next = HookInstallEntry("reporter-plan-next") {
            executed += "next"
            installHook("reporter-plan-next")
            null
        }
        val plan = HookInstallPlan("com.baidu.tieba", "reporter-plan-test", listOf(first, next))

        HookInstaller.install(plan, classLoader)

        val records = HookInstaller.snapshot().filter { it.phase == plan.phase }
        assertEquals(listOf("first", "next"), executed)
        assertEquals(listOf(first.id, next.id), records.map { it.id })
        assertEquals(1, reported.size)
        assertSame(records[0], reported.single())
        assertEquals(InstallState.FAILED, records[0].outcome.state)
        assertEquals("IllegalArgumentException: original plan failure", records[0].outcome.reason)
        assertEquals(InstallState.INSTALLED, records[1].outcome.state)
        assertEquals(1, records[1].outcome.installedCount)
        assertEquals(1, nativeInstallations)
        assertTrue(RuntimeHooks.ownsActiveHandle(handles.single()))
    }

    @Test fun partialInstallationKeepsItsOutcomeAndDoesNotNotifyReporter() {
        var notifications = 0
        HookInstaller.onInstallFailure = { _, _ ->
            notifications++
            throw IllegalStateException("partial reporting changed")
        }
        val entry = HookInstallEntry("reporter-partial", "partial-setting") {
            installHook("reporter-partial")
            InstallOutcome(InstallState.PARTIAL, reason = "optional point failed")
        }

        val record = HookInstaller.installEntry(
            "com.baidu.tieba", "reporter-partial-test", entry, classLoader,
        )

        assertEquals(InstallState.PARTIAL, record.outcome.state)
        assertEquals(1, record.outcome.installedCount)
        assertEquals("optional point failed", record.outcome.reason)
        assertEquals(0, notifications)
        assertTrue(RuntimeHooks.ownsActiveHandle(handles.single()))
    }

    private fun installHook(owner: String): XposedInterface.HookHandle {
        val member = String::class.java.getMethod("trim")
        val api = Proxy.newProxyInstance(
            classLoader, arrayOf(XposedInterface::class.java),
        ) { _, method, arguments ->
            check(method.name == "hook") { "Unexpected API call: ${method.name}" }
            val target = arguments!![0] as Executable
            object : XposedInterface.HookBuilder {
                private var hookId: String? = null
                override fun setId(id: String?) = apply { hookId = id }
                override fun setPriority(priority: Int) = this
                override fun setExceptionMode(mode: XposedInterface.ExceptionMode) = this
                override fun intercept(hooker: XposedInterface.Hooker): XposedInterface.HookHandle {
                    nativeInstallations++
                    return object : XposedInterface.HookHandle {
                        override fun getExecutable(): Executable = target
                        override fun getId(): String? = hookId
                        override fun unhook() = Unit
                        override fun replaceHook(hooker: XposedInterface.Hooker): XposedInterface.HookHandle =
                            throw UnsupportedOperationException("Replacement is unsupported in this fixture")
                    }
                }
            }
        } as XposedInterface
        return RuntimeHooks.builder(api, member, owner, "entry").intercept { "intercepted" }
            .also { handles += it }
    }
}
