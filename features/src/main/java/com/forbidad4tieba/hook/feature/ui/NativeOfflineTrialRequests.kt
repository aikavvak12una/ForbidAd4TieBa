package com.forbidad4tieba.hook.feature.ui

import android.app.Activity
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadOwnerTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.atomic.AtomicBoolean
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.util.IdentityHashMap

internal class NativeOfflineTrialRequests(
    private val isCapturing: () -> Boolean,
    private val visitForPage: (Activity) -> NativeOfflineTrialRequestCapture.Visit?,
    private val visitForRequest: (NativeOfflineTrialReloadTargets.ReloadRequest, NativeOfflineTrialReloadOwnership.Origin<Activity>?) -> NativeOfflineTrialRequestCapture.Visit?,
    private val onCapture: (NativeOfflineTrialRequestCapture.Ticket, Any) -> Unit,
) {
    private val captures = NativeOfflineTrialRequestCapture()
    private val ownership = NativeOfflineTrialReloadOwnership<Activity>()
    private val captureFailureLogged = AtomicBoolean()
    fun install(
        api: XposedInterface,
        modern: NativeOfflineTrialReloadTargets.Modern?,
        legacy: NativeOfflineTrialReloadTargets.Legacy?,
        modernOwner: NativeOfflineTrialReloadOwnerTargets?,
    ): Boolean {
        val modernInstalled = modern != null && installModern(api, modern)
        val legacyInstalled = legacy != null && installLegacy(api, legacy)
        if (modernInstalled && modernOwner != null) installModernOwnership(api, modernOwner)
        return modernInstalled || legacyInstalled
    }

    private fun installModern(api: XposedInterface, targets: NativeOfflineTrialReloadTargets.Modern): Boolean =
        installGroup("modern post request") { handles ->
            handles += RuntimeHooks.builder(api, targets.request, TAG, "observeModernPostRequest").intercept { chain ->
                if (!isCapturing()) return@intercept chain.proceed()
                val model = chain.thisObject ?: return@intercept chain.proceed()
                val origin = if (ownership.mayOwnRequests()) ownership.find(targets.carrier(model)) else null
                val request = targets.classify(model) ?: return@intercept chain.proceed()
                val visit = visitForRequest(request, origin) ?: return@intercept chain.proceed()
                val ticket = captures.begin(model, visit, request) ?: return@intercept chain.proceed()
                if (!targets.canStartCapture(model)) {
                    captures.abort(model, ticket)
                    return@intercept chain.proceed()
                }
                try {
                    chain.proceed()
                } catch (failure: Throwable) {
                    captures.abort(model, ticket)
                    throw failure
                }
            }
            handles += RuntimeHooks.builder(api, targets.completion, TAG, "captureModernPostResult").intercept { chain ->
                if (!isCapturing()) return@intercept chain.proceed()
                val model = chain.thisObject ?: return@intercept chain.proceed()
                val pending = captures.peek(model) ?: return@intercept chain.proceed()
                val code = chain.args[0] as Int
                if (code != 0 || !targets.awaitingResult(model)) {
                    captures.abort(model, pending)
                    return@intercept chain.proceed()
                }
                val active = targets.continuationActive(model)
                val response = if (active) targets.result(model) else null
                val result = try {
                    chain.proceed()
                } catch (failure: Throwable) {
                    captures.abort(model, pending)
                    throw failure
                }
                val ticket = captures.complete(model, code, !targets.awaitingResult(model)) { active }
                if (ticket != null && response != null) publishCapture(ticket, response)
                result
            }
        }

    private fun installLegacy(api: XposedInterface, targets: NativeOfflineTrialReloadTargets.Legacy): Boolean =
        installGroup("legacy post request") { handles ->
            targets.requests.forEach { method ->
                handles += RuntimeHooks.builder(api, method, TAG, "observeLegacyPostRequest").intercept { chain ->
                    if (!isCapturing()) return@intercept chain.proceed()
                    val model = chain.thisObject ?: return@intercept chain.proceed()
                    val request = targets.classify(model) ?: return@intercept chain.proceed()
                    val visit = visitForRequest(request, null) ?: return@intercept chain.proceed()
                    val ticket = captures.begin(model, visit, request) ?: return@intercept chain.proceed()
                    if (!targets.canStartCapture(model)) {
                        captures.abort(model, ticket)
                        return@intercept chain.proceed()
                    }
                    try {
                        chain.proceed()
                    } catch (failure: Throwable) {
                        captures.abort(model, ticket)
                        throw failure
                    }
                }
            }
            handles += RuntimeHooks.builder(api, targets.completion, TAG, "captureLegacyPostResult").intercept { chain ->
                if (!isCapturing()) return@intercept chain.proceed()
                val model = chain.thisObject ?: return@intercept chain.proceed()
                val pending = captures.peek(model) ?: return@intercept chain.proceed()
                val code = chain.args[0] as Int
                if (code != 0 || !targets.awaitingResult(model)) {
                    captures.abort(model, pending)
                    return@intercept chain.proceed()
                }
                val response = targets.result(model)
                val result = try {
                    chain.proceed()
                } catch (failure: Throwable) {
                    captures.abort(model, pending)
                    throw failure
                }
                val ticket = captures.complete(model, code, !targets.awaitingResult(model)) { true }
                if (ticket != null && response != null) publishCapture(ticket, response)
                result
            }
        }

    fun clear(generation: Long) = captures.clear(generation)

    private fun installModernOwnership(
        api: XposedInterface,
        target: NativeOfflineTrialReloadOwnerTargets,
    ): Boolean = installGroup("modern request ownership") { handles ->
        handles += RuntimeHooks.builder(api, target.carrierConstructor, TAG, "rememberModernPostRequest").intercept { chain ->
            chain.proceed().also { ownership.remember(chain.thisObject) }
        }
        handles += RuntimeHooks.builder(api, target.scope, TAG, "bindModernPostRequestOwner").intercept { chain ->
            val origin = if (isCapturing()) target.owner(chain.thisObject)?.let { page ->
                visitForPage(page)?.let { NativeOfflineTrialReloadOwnership.Origin(page, it) }
            } else null
            ownership.within(origin) { chain.proceed() }
        }
    }

    private fun installGroup(label: String, install: (MutableList<XposedInterface.HookHandle>) -> Unit): Boolean {
        val handles = ArrayList<XposedInterface.HookHandle>(3)
        return try {
            install(handles)
            true
        } catch (failure: Throwable) {
            handles.asReversed().forEach { runCatching { it.unhook() } }
            XposedCompat.logW("[$TAG] $label hooks unavailable: ${failure.javaClass.simpleName}")
            false
        }
    }

    private fun publishCapture(ticket: NativeOfflineTrialRequestCapture.Ticket, response: Any) {
        runCatching { onCapture(ticket, response) }.onFailure { failure ->
            if (captureFailureLogged.compareAndSet(false, true)) {
                XposedCompat.logW("[$TAG] post capture failed: ${failure.javaClass.simpleName}")
            }
        }
    }

    private companion object {
        const val TAG = "NativeOfflineTrial.Requests"
    }
}

internal class NativeOfflineTrialRequestCapture {
    data class Visit(val generation: Long, val threadId: String, val isCurrentPage: () -> Boolean = { true })

    data class Ticket(
        val visit: Visit,
        val request: NativeOfflineTrialReloadTargets.ReloadRequest,
        val ordinal: Long,
    )

    private val pending = IdentityHashMap<Any, Ticket>()
    private val collected = ReferenceQueue<Any>()
    private val seen = HashSet<ModelReference>()
    private var nextOrdinal = 0L

    @Synchronized
    fun begin(
        model: Any,
        visit: Visit,
        request: NativeOfflineTrialReloadTargets.ReloadRequest,
    ): Ticket? {
        if (request.kind != NativeOfflineTrialReloadTargets.Kind.FULL || request.threadId != visit.threadId) return null
        removeCollectedModels()
        if (!seen.add(ModelReference(model, collected))) {
            pending.remove(model)
            return null
        }
        if (pending.size >= MAX_PENDING) return null
        return Ticket(visit, request, ++nextOrdinal).also { pending[model] = it }
    }

    @Synchronized
    fun peek(model: Any): Ticket? = pending[model]

    @Synchronized
    fun complete(model: Any, resultCode: Int, accepted: Boolean, ready: () -> Boolean): Ticket? {
        val ticket = pending[model] ?: return null
        if (resultCode == 0 && !accepted) return null
        pending.remove(model)
        removeCollectedModels()
        return ticket.takeIf { resultCode == 0 && ready() }
    }

    @Synchronized
    fun abort(model: Any, ticket: Ticket) {
        removeCollectedModels()
        if (pending[model] === ticket) pending.remove(model)
    }

    @Synchronized
    fun clear(generation: Long) {
        removeCollectedModels()
        pending.entries.removeAll { it.value.visit.generation == generation }
    }

    private fun removeCollectedModels() {
        while (true) {
            val reference = collected.poll() as? ModelReference ?: return
            seen.remove(reference)
        }
    }

    private class ModelReference(model: Any, queue: ReferenceQueue<Any>) : WeakReference<Any>(model, queue) {
        private val identityHash = System.identityHashCode(model)

        override fun hashCode(): Int = identityHash

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ModelReference) return false
            val model = get() ?: return false
            return model === other.get()
        }
    }

    private companion object {
        const val MAX_PENDING = 32
    }
}

internal class NativeOfflineTrialReloadOwnership<Page : Any> {
    class Origin<Page : Any>(page: Page, val visit: NativeOfflineTrialRequestCapture.Visit?) {
        private val reference = WeakReference(page)
        val page: Page? get() = reference.get()
        val isReplica: Boolean get() = visit == null
    }

    private val scope = ThreadLocal<Origin<Page>>()
    private val collected = ReferenceQueue<Any>()
    private val owned = HashMap<CarrierReference, Origin<Page>>()
    @Volatile private var tracking = false

    fun mayOwnRequests(): Boolean = tracking

    fun <Result> within(origin: Origin<Page>?, action: () -> Result): Result {
        val previous = scope.get()
        if (origin == null && previous == null) return action()
        if (origin == null) scope.remove() else scope.set(origin)
        return try {
            action()
        } finally {
            if (previous == null) scope.remove() else scope.set(previous)
        }
    }

    fun remember(carrier: Any?) {
        val origin = scope.get() ?: return
        if (carrier == null) return
        synchronized(owned) {
            removeCollected()
            owned.putIfAbsent(CarrierReference(carrier, collected), origin)
            tracking = true
        }
    }

    fun find(carrier: Any?): Origin<Page>? {
        if (!tracking) return null
        return synchronized(owned) {
            removeCollected()
            if (carrier == null) null else owned[CarrierReference(carrier)]
        }
    }

    private fun removeCollected() {
        while (true) {
            val reference = collected.poll() ?: break
            owned.remove(reference)
        }
        tracking = owned.isNotEmpty()
    }

    private class CarrierReference(carrier: Any, queue: ReferenceQueue<Any>? = null) : WeakReference<Any>(carrier, queue) {
        private val identityHash = System.identityHashCode(carrier)

        override fun hashCode(): Int = identityHash

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is CarrierReference) return false
            val carrier = get() ?: return false
            return carrier === other.get()
        }
    }
}
