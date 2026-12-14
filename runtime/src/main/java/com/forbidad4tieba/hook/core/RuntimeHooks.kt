package com.forbidad4tieba.hook.core

import com.forbidad4tieba.hook.InstallOutcome
import com.forbidad4tieba.hook.InstallState
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable

/** Owns installed handles. Callback closures capture only their activation flag and restored targets. */
object RuntimeHooks {
    private data class Site(val owner: String, val member: Executable, val purpose: String)
    private class Activation(val failureKey: String?) {
        @Volatile var active = true

        fun wrap(site: Site, hooker: XposedInterface.Hooker) = XposedInterface.Hooker { chain ->
            if (!active) return@Hooker chain.proceed()
            val tracked = if (failureKey == null) null else TrackedChain(chain)
            try {
                hooker.intercept(tracked ?: chain)
            } catch (failure: Throwable) {
                val key = if (failure === tracked?.downstreamFailure) null else failureKey
                runCatching { onCallbackFailure?.invoke(site.owner, site.purpose, failure, key) }
                throw failure
            }
        }
    }

    private class TrackedChain(private val chain: XposedInterface.Chain) : XposedInterface.Chain by chain {
        var downstreamFailure: Throwable? = null
            private set

        private inline fun track(call: () -> Any?): Any? = try {
            call()
        } catch (failure: Throwable) {
            downstreamFailure = failure
            throw failure
        }

        override fun proceed() = track { chain.proceed() }
        override fun proceed(args: Array<out Any?>) = track { chain.proceed(args) }
        override fun proceedWith(receiver: Any) = track { chain.proceedWith(receiver) }
        override fun proceedWith(receiver: Any, args: Array<out Any?>) = track { chain.proceedWith(receiver, args) }
    }

    private class Attempt(val id: String, val failureKey: String?) {
        var created = 0
        val failures = ArrayList<String>()
    }

    private val attempt = ThreadLocal<Attempt?>()
    private val hooks = OwnedHookSet<Site, Registration> { it.release() }
    @Volatile var onCallbackFailure: ((owner: String, purpose: String, failure: Throwable, failureKey: String?) -> Unit)? = null

    /** Prerequisite verification during installation only; hook callbacks never query ownership. */
    fun ownsActiveHandle(handle: XposedInterface.HookHandle): Boolean =
        handle is Registration && handle.activation.active

    private class Registration(
        val site: Site,
        val entry: String,
        @Volatile var activation: Activation,
        var delegate: XposedInterface.HookHandle,
    ) : XposedInterface.HookHandle {
        override fun getExecutable(): Executable = delegate.executable
        override fun getId(): String? = delegate.id
        override fun unhook() = hooks.release(site, this)
        @Synchronized
        override fun replaceHook(hooker: XposedInterface.Hooker): XposedInterface.HookHandle {
            check(activation.active) { "Cannot replace an inactive hook: $site" }
            val next = Activation(activation.failureKey)
            val replacement = delegate.replaceHook(next.wrap(site, hooker))
            activation.active = false
            activation = next
            delegate = replacement
            return this
        }

        @Synchronized fun release() {
            activation.active = false
            // A failed framework uninstall retains ownership and leaves old callback snapshots inert.
            delegate.unhook()
        }
    }

    fun builder(
        api: XposedInterface,
        member: Executable,
        owner: String,
        purpose: String,
    ): XposedInterface.HookBuilder = object : XposedInterface.HookBuilder {
        private var priority: Int? = null
        private var exceptionMode: XposedInterface.ExceptionMode? = null
        private var hookId: String? = null
        override fun setPriority(priority: Int) = apply { this.priority = priority }
        override fun setExceptionMode(mode: XposedInterface.ExceptionMode) = apply { exceptionMode = mode }
        override fun setId(id: String?) = apply { hookId = id }

        override fun intercept(hooker: XposedInterface.Hooker): XposedInterface.HookHandle {
            val site = Site(owner, member, purpose)
            try {
                return hooks.install(site) {
                    val current = attempt.get()
                    val active = Activation(current?.takeIf { it.id == owner }?.failureKey)
                    val builder = api.hook(member)
                    priority?.let(builder::setPriority)
                    exceptionMode?.let(builder::setExceptionMode)
                    hookId?.let(builder::setId)
                    val handle = builder.intercept(active.wrap(site, hooker))
                    current?.let { it.created++ }
                    Registration(site, current?.id ?: owner, active, handle)
                }
            } catch (failure: Throwable) {
                attempt.get()?.failures?.add("$purpose: ${failure.javaClass.simpleName}: ${failure.message}")
                throw failure
            }
        }
    }

    /** Keeps explicit independent/group/optional failure policy while measuring real retained handles. */
    fun measure(id: String, failureKey: String? = null, install: () -> InstallOutcome?): InstallOutcome {
        check(attempt.get() == null) { "Nested feature installation: $id" }
        val current = Attempt(id, failureKey)
        attempt.set(current)
        val declared = try {
            install()
        } catch (failure: Throwable) {
            current.failures += "${failure.javaClass.simpleName}: ${failure.message}"
            InstallOutcome(InstallState.FAILED, reason = current.failures.last())
        } finally {
            attempt.remove()
        }
        var count = 0
        var inactive = false
        for (registration in hooks.values()) {
            if (registration.entry != id) continue
            count++
            inactive = inactive || !registration.activation.active
        }
        val state = when {
            declared?.state == InstallState.ROLLED_BACK && count == 0 -> InstallState.ROLLED_BACK
            declared?.state == InstallState.ROLLBACK_FAILED || inactive -> InstallState.ROLLBACK_FAILED
            count == 0 && (current.failures.isNotEmpty() || declared?.state == InstallState.FAILED) -> InstallState.FAILED
            count == 0 -> InstallState.SKIPPED
            current.failures.isNotEmpty() || declared?.state == InstallState.PARTIAL || declared?.state == InstallState.FAILED -> InstallState.PARTIAL
            current.created == 0 -> InstallState.ALREADY_INSTALLED
            else -> InstallState.INSTALLED
        }
        return InstallOutcome(
            state, count,
            declared?.reason ?: current.failures.takeIf { it.isNotEmpty() }?.joinToString("; ")
                ?: if (count == 0) "no hook handles installed" else null,
        )
    }
}
