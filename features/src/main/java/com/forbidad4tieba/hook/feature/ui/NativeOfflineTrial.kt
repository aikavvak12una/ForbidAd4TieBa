package com.forbidad4tieba.hook.feature.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import android.widget.ImageView
import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.SimpleToggle
import com.forbidad4tieba.hook.symbol.contract.NativeOfflineTrialContract
import com.forbidad4tieba.hook.symbol.contract.ProfileContract
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.TiebaProfileNavigation
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialAvatarSource
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialGalleryRoute
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialImageAccess
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialImageCache
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadOwnerTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReplyCapture
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReplayAccess
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialSubfloorTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialInlineTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialCurrentPageTargets
import com.forbidad4tieba.hook.ui.TiebaAccountIdentity
import com.forbidad4tieba.hook.ui.ModuleForegroundActivityTracker
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as Text
import io.github.libxposed.api.XposedInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal val NativeOfflineTrialFeature = FeatureDefinition.observed(
    id = "NativeOfflineTrial",
    phase = FeaturePhase.SYMBOL,
    process = FeatureProcess.MAIN,
    enabled = { available(HookFeatureKey.NATIVE_OFFLINE_TRIAL) },
    deferAfterLaunch = true,
) { loader, _ ->
    NativeOfflineTrial.profileNavigation = ProfileContract.restoreNavigation(loader)
    NativeOfflineTrialContract.resolve(loader, symbols)?.let { restored ->
        NativeOfflineTrial.install(
            restored,
            NativeOfflineTrialContract.restoreImageCache(loader),
            NativeOfflineTrialContract.restoreReplyCapture(loader, symbols),
            NativeOfflineTrialContract.restoreImageAccess(loader, symbols),
            NativeOfflineTrialContract.restoreSubfloors(loader, symbols),
            NativeOfflineTrialContract.restoreAvatarSource(loader, symbols),
            NativeOfflineTrialContract.restoreReplayAccess(loader, symbols),
            NativeOfflineTrialContract.restorePageParser(loader, symbols),
            NativeOfflineTrialContract.restoreModernReload(loader, symbols),
            NativeOfflineTrialContract.restoreLegacyReload(loader, symbols),
            NativeOfflineTrialContract.restoreReloadOwner(loader, symbols),
            NativeOfflineTrialContract.restoreGalleryRoute(loader, symbols),
        )
    }
}

internal object NativeOfflineTrial {
    private const val TAG = "NativeOfflineTrial"
    private const val MAX_PENDING_AVATAR_ENCODINGS = 8
    @Volatile var profileNavigation: TiebaProfileNavigation? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var archiveToast: Toast? = null
    private val io: ScheduledExecutorService by lazy {
        Executors.newSingleThreadScheduledExecutor { task ->
            Thread(
                {
                    runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
                    task.run()
                },
                TAG,
            ).apply { isDaemon = true }
        }
    }
    private val sequence = AtomicLong()
    private val deletionEpoch = AtomicLong()
    private val pendingAvatarEncodings = AtomicInteger()
    private val replyOwner = AtomicReference<SaveJob?>()
    private val accountPattern = Regex("[1-9][0-9]{0,23}")
    private val repositoryLock = Any()
    @Volatile private var repositoryInstance: NativeOfflineArchiveRepository? = null
    private var imageCache: NativeOfflineTrialImageCache? = null
    private var subfloorTargets: NativeOfflineTrialSubfloorTargets? = null
    private var pageTags: NativeOfflineTrialReplayAccess? = null
    private var requests: NativeOfflineTrialRequests? = null
    private var replyCaptureInstalled = false
    private var replyTargets: NativeOfflineTrialReplyCapture? = null
    @Volatile private var currentPage: NativeOfflineTrialCurrentPageTargets? = null
    private var inlineHandle: XposedInterface.HookHandle? = null
    @Volatile private var onFavoritePagePublished: (() -> Unit)? = null
    @Volatile private var activeVisit: Visit? = null
    private val finishingJobs = ConcurrentHashMap.newKeySet<SaveJob>()
    @Volatile private var targets: NativeOfflineTrialTargets? = null
    private var imageAccess: NativeOfflineTrialImageAccess? = null
    private var avatarAccess: NativeOfflineTrialAvatarSource? = null
    val archiveActions by lazy {
        NativeOfflineArchiveActions(main, io, ::repository, ::archiveAccount, { targets }, { profileNavigation }, ::cancelForDeletion)
    }

    private fun cancelForDeletion(accountId: String, threadId: String?) {
        deletionEpoch.incrementAndGet()
        fun matches(job: SaveJob) = job.identity.accountId == accountId && (threadId == null || job.threadId == threadId)
        if (activeVisit?.job?.let(::matches) == true) {
            sequence.incrementAndGet()
            cancelVisit()
        }
        finishingJobs.filter(::matches).forEach { it.session.cancel() }
    }

    private data class ParsedFloor(val generation: Long, val data: Any)
    private val parsedFloors = WeakHashMap<Any, ParsedFloor>()

    private data class Identity(val accountId: String)
    private class SaveJob(
        val identity: Identity,
        val threadId: String,
        val context: Context,
        val generation: Long,
        val session: NativeOfflineArchiveSession,
    ) {
        @Volatile var page: WeakReference<Activity>? = null
        @Volatile var currentPageModel: WeakReference<Any>? = null
        @Volatile var pageTag: Any? = null
        val avatarKeys = ConcurrentHashMap.newKeySet<String>()
        @Volatile var subfloorPage: WeakReference<Activity>? = null
    }

    private data class Visit(val job: SaveJob, val lifecycle: NativeOfflineTrialVisit)

    fun install(
        restored: NativeOfflineTrialTargets,
        cache: NativeOfflineTrialImageCache?,
        replyCapture: NativeOfflineTrialReplyCapture?,
        images: NativeOfflineTrialImageAccess?,
        subfloors: NativeOfflineTrialSubfloorTargets?,
        avatarSource: NativeOfflineTrialAvatarSource?,
        replayAccess: NativeOfflineTrialReplayAccess?,
        pageParser: Method?,
        modernReload: NativeOfflineTrialReloadTargets.Modern?,
        legacyReload: NativeOfflineTrialReloadTargets.Legacy?,
        reloadOwnerTargets: NativeOfflineTrialReloadOwnerTargets?,
        galleryRoute: NativeOfflineTrialGalleryRoute?,
    ) {
        if (targets != null) return
        val api = XposedCompat.module ?: return
        val handles = ArrayList<XposedInterface.HookHandle>(2)
        try {
            handles += RuntimeHooks.builder(api, restored.publish, TAG, "captureSuccessfulPost").intercept { chain ->
                val result = chain.proceed()
                if (ConfigManager.snapshot()[SimpleToggle.ARCHIVE_THREAD_ON_FAVORITE]) onFavoritePagePublished?.invoke()
                result
            }
            if (replyCapture != null) runCatching {
                RuntimeHooks.builder(api, replyCapture.result, TAG, "captureLoadedReplies").intercept { chain ->
                    val result = chain.proceed()
                    val job = replyOwner.get()
                    if (job != null && sequence.get() == job.generation) {
                        val reply = runCatching {
                            if (restored.currentAccount() != job.identity.accountId ||
                                currentPage?.ownsThread(job.currentPageModel?.get(), chain.args[1]) != true) null
                            else replyCapture.accept(chain.args[0], chain.args[1], job.threadId, chain.thisObject)
                        }.getOrNull()
                        if (reply != null) job.session.enqueueReply(reply)
                    }
                    result
                }
                replyCaptureInstalled = true
                replyTargets = replyCapture
            }.onFailure { XposedCompat.logW("[$TAG] reply capture unavailable: ${it.javaClass.simpleName}") }
            if (pageParser != null) runCatching {
                RuntimeHooks.builder(api, pageParser, TAG, "capturePagedAuthors").intercept { chain ->
                    val result = chain.proceed()
                    val job = activeVisit?.job
                    if (job != null && current(restored, job)) {
                        val authors = runCatching { restored.pageAuthors(chain.args[0], job.threadId) }.getOrDefault(emptyList())
                        if (authors.isNotEmpty()) job.session.enqueuePageSignals(authors)
                    }
                    result
                }
            }.onFailure { XposedCompat.logW("[$TAG] paged author capture unavailable: ${it.javaClass.simpleName}") }
            if (images != null) runCatching {
                RuntimeHooks.builder(api, images.display, TAG, "captureAvatarSource").intercept { chain ->
                    val visit = activeVisit ?: return@intercept chain.proceed()
                    val view = chain.thisObject as? ImageView ?: return@intercept chain.proceed()
                    val source = chain.args[0] as? String ?: return@intercept chain.proceed()
                    val job = visit.job
                    if (images.isAvatar(view) && visitOwns(visit, view) && current(restored, job)) {
                        NativeOfflineTrialImageFiles.avatarKey(source)?.let { job.session.enqueueAvatarUrl(it, source) }
                    }
                    chain.proceed()
                }
                images.legacyLoad?.let { legacyLoad ->
                    runCatching {
                        RuntimeHooks.builder(api, legacyLoad, TAG, "captureLegacyAvatarSource").intercept { chain ->
                            val visit = activeVisit ?: return@intercept chain.proceed()
                            val view = chain.thisObject as? ImageView ?: return@intercept chain.proceed()
                            val source = chain.args[0] as? String ?: return@intercept chain.proceed()
                            val type = chain.args[1] as? Int ?: return@intercept chain.proceed()
                            val job = visit.job
                            if (visitOwns(visit, view) && current(restored, job)) {
                                if (images.isLegacyAvatar(view)) {
                                    val key = NativeOfflineTrialImageFiles.avatarKey(source)
                                    if (key != null) job.session.enqueueAvatarUrl(key, source, legacyType = type)
                                } else job.session.enqueueLegacyImage(source, type)
                            }
                            chain.proceed()
                        }
                    }.onFailure { XposedCompat.logW("[$TAG] legacy avatar hook unavailable: ${it.javaClass.simpleName}") }
                }
            }.onFailure { XposedCompat.logW("[$TAG] image hook unavailable: ${it.javaClass.simpleName}") }
            if (images != null && images.hasModernAvatar && avatarSource != null) runCatching {
                RuntimeHooks.builder(api, avatarSource.loaded, TAG, "captureDisplayedAvatar").intercept { chain ->
                    val result = chain.proceed()
                    val visit = activeVisit ?: return@intercept result
                    val view = chain.thisObject as? ImageView ?: return@intercept result
                    if (images.isAvatar(view) && Looper.myLooper() == Looper.getMainLooper() &&
                        visitOwns(visit, view) && current(restored, visit.job)) {
                        queueAvatar(visit.job, avatarSource, view, chain.args[0])
                    }
                    result
                }
            }.onFailure { XposedCompat.logW("[$TAG] loaded avatar hook unavailable: ${it.javaClass.simpleName}") }
            if (subfloors != null) installSubfloors(api, restored, subfloors)
            if (replayAccess != null) installCapturePageTags(api, replayAccess)
            if (modernReload != null || legacyReload != null) {
                val observer = NativeOfflineTrialRequests(
                    isCapturing = { activeVisit != null },
                    visitForPage = { page -> requestVisitForPage(restored, page) },
                    visitForRequest = { request, origin -> requestVisit(restored, request, origin) },
                    onCapture = { ticket, response -> captureRequest(restored, ticket, response) },
                )
                if (observer.install(api, modernReload, legacyReload, reloadOwnerTargets)) {
                    requests = observer
                }
            }
            imageCache = cache
            imageAccess = images
            avatarAccess = avatarSource
            targets = restored
            if (galleryRoute != null) runCatching {
                handles += NativeOfflineGalleryTransfer.install(api, galleryRoute, isSaving = { activeVisit != null }, original = { page ->
                    originalReceipt(restored, page)
                }) { page ->
                    val job = activeVisit?.job ?: return@install null
                    if (!current(restored, job) || (job.page?.get() !== page && job.subfloorPage?.get() !== page)) {
                        return@install null
                    }
                    val launchedJob = WeakReference(job)
                    NativeOfflineGalleryTransfer.Accept { photo, openStream, completed ->
                        val activeJob = launchedJob.get()
                        activeJob != null && current(restored, activeJob) &&
                            activeJob.session.enqueueGallery(photo, openStream, completed)
                    }
                }
            }.onFailure { XposedCompat.logW("[$TAG] gallery admission unavailable: ${it.javaClass.simpleName}") }
        } catch (failure: Throwable) {
            handles.asReversed().forEach { runCatching { it.unhook() } }
            throw failure
        }
    }

    private fun originalReceipt(restored: NativeOfflineTrialTargets, page: Activity): ((Long?, NativeOfflineViewedOriginals.Entry) -> Unit)? {
        val job = activeVisit?.job?.takeIf { current(restored, it) &&
            (it.page?.get() === page || it.subfloorPage?.get() === page) } ?: return null
        val retained = WeakReference(job)
        return receipt@{ receivedThread, entry ->
            val saving = retained.get() ?: return@receipt
            if (!current(restored, saving) || receivedThread != null && receivedThread.toString() != saving.threadId) return@receipt
            saving.session.originalReady(entry)
        }
    }

    private fun installCapturePageTags(api: XposedInterface, access: NativeOfflineTrialReplayAccess) {
        runCatching {
            RuntimeHooks.builder(api, access.pageContext, TAG, "rememberCapturePageTag").intercept { chain ->
                val result = chain.proceed()
                val visit = activeVisit ?: return@intercept result
                val activity = chain.thisObject as? Activity ?: return@intercept result
                if (visit.lifecycle.owns(activity)) access.pageId(result)?.let { visit.job.pageTag = it }
                result
            }
            pageTags = access
        }.onFailure { failure ->
            XposedCompat.logW("[$TAG] capture page tags unavailable: ${failure.javaClass.simpleName}")
        }
    }

    private fun queueAvatar(job: SaveJob, capture: NativeOfflineTrialAvatarSource, view: ImageView, result: Any?) {
        val url = runCatching { capture.source(view) }.getOrNull() ?: return
        val key = NativeOfflineTrialImageFiles.avatarKey(url) ?: return
        job.session.enqueueAvatarUrl(key, url)
        if (!job.avatarKeys.add(key)) return
        if (pendingAvatarEncodings.incrementAndGet() > MAX_PENDING_AVATAR_ENCODINGS) {
            pendingAvatarEncodings.decrementAndGet()
            job.avatarKeys.remove(key)
            return
        }
        val lease = runCatching { capture.retainStaticBitmap(result) }.getOrNull()
        if (lease == null) {
            pendingAvatarEncodings.decrementAndGet()
            job.avatarKeys.remove(key)
            return
        }
        val accepted = job.session.enqueueRenderedAvatar(key, encode = {
                    val bytes = ByteArrayOutputStream(16 * 1024)
                    val bitmap = lease.bitmap
                    val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                    if (bitmap.compress(format, 88, bytes) &&
                        bytes.size().toLong() in 1..NativeOfflineArchiveMedia.MAX_SINGLE_AVATAR_BYTES
                    ) {
                        bytes.toByteArray()
                    } else null
        }, completed = { saved ->
            try { lease.close() } finally {
                if (!saved) job.avatarKeys.remove(key)
                pendingAvatarEncodings.decrementAndGet()
            }
        })
        if (!accepted) {
            try { lease.close() } finally {
                job.avatarKeys.remove(key)
                pendingAvatarEncodings.decrementAndGet()
            }
        }
    }

    private fun seedAvatars(activity: Activity, job: SaveJob) {
        val images = imageAccess ?: return
        val queue = ArrayList<View>()
        queue += activity.window.decorView
        var index = 0
        while (index < queue.size) {
            val view = queue[index++]
            if (view is ViewGroup) for (child in 0 until view.childCount) queue += view.getChildAt(child)
            if (view !is ImageView) continue
            runCatching {
                val legacy = images.legacyImage(view)
                if (legacy != null) {
                    if (images.isLegacyAvatar(view)) {
                        NativeOfflineTrialImageFiles.avatarKey(legacy.source)?.let { key ->
                            job.session.enqueueAvatarUrl(key, legacy.source, legacy.resourceType)
                        }
                    } else job.session.enqueueLegacyImage(legacy.source, legacy.resourceType)
                } else if (images.isAvatar(view)) {
                    avatarAccess?.source(view)?.let { source ->
                        NativeOfflineTrialImageFiles.avatarKey(source)?.let { job.session.enqueueAvatarUrl(it, source) }
                    }
                }
            }.onFailure { XposedCompat.logD { "[$TAG] cached avatar unavailable: ${it.javaClass.simpleName}" } }
        }
    }

    private fun installSubfloors(api: XposedInterface, restored: NativeOfflineTrialTargets, floor: NativeOfflineTrialSubfloorTargets) {
        val handles = ArrayList<XposedInterface.HookHandle>(2)
        runCatching {
            handles += RuntimeHooks.builder(api, floor.parse, TAG, "identifyLoadedSubfloor").intercept { chain ->
                val job = activeVisit?.job ?: return@intercept chain.proceed()
                if (!current(restored, job)) return@intercept chain.proceed()
                val parsed = chain.proceed()
                val data = chain.args[0]
                if (parsed != null && data != null && current(restored, job)) {
                    synchronized(parsedFloors) {
                        if (parsedFloors.size < 32) parsedFloors[parsed] = ParsedFloor(job.generation, data)
                    }
                }
                parsed
            }
            handles += RuntimeHooks.builder(api, floor.apply, TAG, "captureDisplayedSubfloor").intercept { chain ->
                val job = activeVisit?.job ?: return@intercept chain.proceed()
                if (!current(restored, job)) return@intercept chain.proceed()
                val parsed = synchronized(parsedFloors) { parsedFloors.remove(chain.args[0]) }
                    ?: return@intercept chain.proceed()
                if (parsed.generation != job.generation) return@intercept chain.proceed()
                val owner = runCatching { floor.identity(chain.thisObject) }.getOrNull()
                if (owner == null || owner.activity.isFinishing || owner.activity.isDestroyed ||
                    owner.threadId != job.threadId || job.page?.get()?.taskId != owner.activity.taskId) return@intercept chain.proceed()
                val page = runCatching { floor.accept(parsed.data, owner.threadId) }.getOrNull()
                    ?: return@intercept chain.proceed()
                if (owner.parentId != page.parentId) return@intercept chain.proceed()
                job.subfloorPage = WeakReference(owner.activity)
                chain.proceed().also {
                    if (current(restored, job)) job.session.enqueueSubfloor(page)
                }
            }
            subfloorTargets = floor
        }.onFailure { failure ->
            handles.asReversed().forEach { runCatching { it.unhook() } }
            XposedCompat.logW("[$TAG] subfloor hooks unavailable: ${failure.javaClass.simpleName}")
        }
    }

    fun installInlineReplies(inline: NativeOfflineTrialInlineTargets?) {
        val restored = targets ?: return
        val access = currentPage ?: return
        val replies = replyTargets ?: return
        val api = XposedCompat.module ?: return
        if (inline == null || inlineHandle != null) return
        var enabled = true
        fun disable(failure: Throwable) {
            enabled = false
            XposedCompat.logW("[$TAG] inline capture disabled: ${failure.javaClass.simpleName}: ${failure.message}")
        }
        runCatching {
            inlineHandle = RuntimeHooks.builder(api, inline.apply, TAG, "captureInlineSubfloor").intercept { chain ->
                if (!enabled || currentPage !== access) return@intercept chain.proceed()
                val job = activeVisit?.job ?: return@intercept chain.proceed()
                val admission = runCatching {
                    if (!current(restored, job)) null else inline.admit(chain.thisObject, chain.args[0])?.takeIf {
                        access.ownsComments(job.currentPageModel?.get(), it.comments)
                    }
                }.onFailure(::disable).getOrNull()
                    ?: return@intercept chain.proceed()
                val result = chain.proceed()
                runCatching {
                    if (currentPage === access && current(restored, job) && inline.isApplied(admission)) {
                        val append = access.snapshotInlineTail(admission.parent, job.threadId, admission.added, replies)
                        job.session.enqueueCachedSubfloor(admission.parentId, append.posts, append.hotPositions)
                    }
                }.onFailure(::disable)
                result
            }
        }.onFailure { XposedCompat.logW("[$TAG] inline hook unavailable: ${it.javaClass.simpleName}") }
    }

    private fun current(restored: NativeOfflineTrialTargets, job: SaveJob): Boolean =
        activeVisit?.job === job && sequence.get() == job.generation && restored.currentAccount() == job.identity.accountId

    private fun requestVisitForPage(restored: NativeOfflineTrialTargets, page: Activity): NativeOfflineTrialRequestCapture.Visit? {
        val visit = activeVisit ?: return null
        val job = visit.job
        if (!visit.lifecycle.owns(page) || !current(restored, job)) return null
        val pageRef = WeakReference(page)
        val isCurrentPage = {
            val owner = pageRef.get()
            owner != null && !owner.isFinishing && !owner.isDestroyed && activeVisit?.job?.page?.get() === owner
        }
        return NativeOfflineTrialRequestCapture.Visit(job.generation, job.threadId, isCurrentPage)
    }

    private fun requestVisit(
        restored: NativeOfflineTrialTargets,
        request: NativeOfflineTrialReloadTargets.ReloadRequest,
        origin: NativeOfflineTrialReloadOwnership.Origin<Activity>?,
    ): NativeOfflineTrialRequestCapture.Visit? {
        val job = activeVisit?.job ?: return null
        if (request.threadId != job.threadId || !current(restored, job)) return null
        if (origin != null) return origin.visit?.takeIf {
            it.generation == job.generation && it.threadId == job.threadId && it.isCurrentPage()
        }
        if (request.pageTag == null || request.pageTag != job.pageTag) return null
        return NativeOfflineTrialRequestCapture.Visit(job.generation, job.threadId)
    }

    private fun captureRequest(
        restored: NativeOfflineTrialTargets,
        ticket: NativeOfflineTrialRequestCapture.Ticket,
        response: Any,
    ) {
        val job = activeVisit?.job ?: return
        if (ticket.visit.generation != job.generation || ticket.visit.threadId != job.threadId ||
            !ticket.visit.isCurrentPage() || !current(restored, job)) return
        val snapshot = runCatching {
            restored.captureResponse(
                response,
                job.threadId,
                NativeOfflineTrialTargets.RequestContext(ticket.request.sortMode, ticket.request.onlyAuthor),
            )
        }.getOrNull() ?: return
        if (current(restored, job)) job.session.enqueueCapture(snapshot, ticket)
    }

    fun currentAccount(): String? = targets?.currentAccount()
    fun archiveDeletionEpoch(): Long = deletionEpoch.get()

    fun enableCurrentPage(access: NativeOfflineTrialCurrentPageTargets): Boolean {
        if (targets == null || replyTargets == null || pageTags == null || requests == null) return false
        currentPage = access
        return true
    }

    fun clearCurrentPage() {
        currentPage = null
        onFavoritePagePublished = null
        inlineHandle?.let { handle ->
            runCatching { handle.unhook(); inlineHandle = null }
                .onFailure { XposedCompat.logW("[$TAG] inline unhook failed: ${it.javaClass.simpleName}") }
        }
    }

    fun observeFavoritePagePublished(onPublished: () -> Unit) { onFavoritePagePublished = onPublished }

    fun saveCurrentPage(activity: Activity, threadId: String, accountId: String) = withIdentity(activity) { restored, identity ->
        if (accountId != identity.accountId) {
            toast(activity, Text.UPDATE_ACCOUNT_CHANGED)
            return@withIdentity
        }
        if (activity.isFinishing || activity.isDestroyed) return@withIdentity
        if (activeVisit?.let { it.job.threadId == threadId && it.lifecycle.owns(activity) && current(restored, it.job) } == true) return@withIdentity
        val replies = replyTargets ?: return@withIdentity
        val loaded = try {
            currentPage?.snapshot(activity, threadId, replies)
        } catch (failure: Throwable) {
            XposedCompat.logW("[$TAG] cached page unavailable: ${failure.javaClass.simpleName}")
            null
        }
        val capture = loaded?.response?.let { restored.captureResponse(it, threadId, loaded.request) }
        if (loaded == null || capture == null) {
            toast(activity, Text.UNSUPPORTED_POST)
            return@withIdentity
        }
        val intent = activity.intent
        val pageTag = pageTags?.let { it.pageId(it.pageContext.invoke(activity)) }
        if (pageTag == null) {
            toast(activity, Text.UNSUPPORTED_POST)
            return@withIdentity
        }
        activeVisit?.let { previous ->
            previous.lifecycle.cancel()
            releaseVisit(previous.job)
            finishSave(restored, previous.job)
        }
        val generation = sequence.incrementAndGet()
        val appContext = activity.applicationContext
        val repo = repository(appContext)
        val isCurrent = { sequence.get() == generation && restored.currentAccount() == identity.accountId }
        val session = NativeOfflineArchiveSession(
            repository = repo,
            targets = restored,
            subfloorTargets = subfloorTargets,
            imageCache = imageCache,
            cacheDir = appContext.cacheDir,
            viewedOriginals = NativeOfflineViewedOriginals(),
            accountId = identity.accountId,
            threadId = threadId,
            worker = io,
            isCurrent = isCurrent,
            captureSaveInfo = { NativeOfflineArchiveSaveInfo.capture(appContext) },
        )
        val job = SaveJob(identity, threadId, appContext, generation, session)
        job.currentPageModel = WeakReference(loaded.model)
        session.startAsync { alreadySaved ->
            main.post {
                if (current(restored, job)) job.page?.get()?.takeIf {
                    ModuleForegroundActivityTracker.currentActivity() === it && !it.isFinishing && !it.isDestroyed
                }?.let { page ->
                    toast(page, if (alreadySaved) Text.ARCHIVE_UPDATING else Text.ARCHIVE_CREATING, Toast.LENGTH_SHORT)
                }
            }
        }
        job.pageTag = pageTag
        val lifecycle = NativeOfflineTrialVisit(
            activity.application, intent,
            onAttached = {
                job.page = WeakReference(it)
            },
            onExit = {
                releaseVisit(job)
                finishSave(restored, job)
            },
            onAbandoned = {
                if (activeVisit?.job === job) {
                    releaseVisit(job)
                    job.session.cancel()
                    toast(job.context, Text.NO_CAPTURE)
                }
            },
        )
        activeVisit = Visit(job, lifecycle)
        if (replyCaptureInstalled) replyOwner.set(job)
        try {
            lifecycle.attach(activity)
            job.session.enqueueCapture(capture, cachedPosts = loaded.posts, seedOrdering = true)
            seedOpenSubfloors(activity, job)
            seedAvatars(activity, job)
        } catch (failure: Throwable) {
            if (activeVisit?.job === job) cancelVisit()
            throw failure
        }
    }

    private fun cancelVisit() {
        val visit = activeVisit ?: return
        visit.lifecycle.cancel()
        releaseVisit(visit.job)
        visit.job.session.cancel()
    }

    private fun seedOpenSubfloors(activity: Activity, job: SaveJob) {
        val access = currentPage ?: return
        val replies = replyTargets ?: return
        runCatching {
            subfloorTargets?.snapshotOpenPages(activity, job.threadId)?.forEach { page ->
                val posts = access.snapshotSubposts(page.posts, job.threadId, replies)
                job.session.enqueueCachedSubfloor(page.owner.parentId, posts, inline = false)
                job.subfloorPage = WeakReference(page.owner.activity)
                seedAvatars(page.owner.activity, job)
            }
        }.onFailure { XposedCompat.logW("[$TAG] live subfloor cache unavailable: ${it.javaClass.simpleName}") }
    }

    private fun visitOwns(visit: Visit, view: View): Boolean =
        nativeOfflineTrialActivity(view.context)?.let { visit.lifecycle.owns(it) || visit.job.subfloorPage?.get() === it } == true ||
            visit.job.page?.get()?.let { view.rootView === it.window.decorView } == true

    private fun releaseVisit(job: SaveJob) {
        if (activeVisit?.job !== job) return
        activeVisit = null
        replyOwner.compareAndSet(job, null)
        requests?.clear(job.generation)
        synchronized(parsedFloors) { parsedFloors.clear() }
    }

    private fun finishSave(restored: NativeOfflineTrialTargets, job: SaveJob) {
        val isCurrent = { sequence.get() == job.generation && restored.currentAccount() == job.identity.accountId }
        if (!finishingJobs.add(job)) return
        if (isCurrent()) toast(job.context, Text.ARCHIVE_SAVING, Toast.LENGTH_SHORT)
        job.session.finishAndFlush { result ->
            finishingJobs -= job
            result.fold(
                onSuccess = { summary ->
                    val message = if (!summary.saved) {
                        Text.NO_CAPTURE
                    } else {
                        Text.savedSummary(
                            summary.addedReplyCount,
                            summary.addedSubreplyCount,
                            summary.addedImageCount,
                        )
                    }
                    notifySaved(job.context, message, isCurrent)
                },
                onFailure = { failure -> main.post { if (isCurrent()) report(job.context, Text.SAVE_FAILED, failure) } },
            )
        }
    }

    private fun notifySaved(context: Context, message: String, isCurrent: () -> Boolean) {
        XposedCompat.log("[$TAG] $message")
        main.post { if (isCurrent()) toast(context, message) }
    }

    private inline fun withIdentity(activity: Activity, action: (NativeOfflineTrialTargets, Identity) -> Unit) {
        val restored = targets ?: run {
            toast(activity, Text.NOT_AVAILABLE)
            return
        }
        withArchiveIdentity(activity) { action(restored, it) }
    }

    private fun archiveAccount(context: Context): String? = TiebaAccountIdentity.currentAccountId(context)?.takeIf(accountPattern::matches)

    private inline fun withArchiveIdentity(activity: Activity, action: (Identity) -> Unit) {
        runCatching {
            val account = archiveAccount(activity)
            if (account == null) {
                toast(activity, Text.ACCOUNT_REQUIRED)
                return
            }
            action(Identity(account))
        }.onFailure { report(activity, Text.ACTION_FAILED, it) }
    }

    private fun repository(context: Context): NativeOfflineArchiveRepository {
        repositoryInstance?.let { return it }
        return synchronized(repositoryLock) {
            repositoryInstance ?: NativeOfflineArchiveRepository(
                File(context.noBackupFilesDir, NativeOfflineArchiveRepository.ROOT_DIR_NAME),
            ).also { repositoryInstance = it }
        }
    }

    private fun report(context: Context, message: String, failure: Throwable) {
        XposedCompat.logW("[$TAG] ${failure.javaClass.simpleName}")
        toast(context, message)
    }

    private fun toast(context: Context, text: String, duration: Int = Toast.LENGTH_LONG) {
        archiveToast?.cancel()
        archiveToast = Toast.makeText(context.applicationContext, text, duration).also { it.show() }
    }
}

internal fun nativeOfflineTrialActivity(source: Context): Activity? {
    var context = source
    repeat(8) {
        (context as? Activity)?.let { return it }
        val base = (context as? ContextWrapper)?.baseContext ?: return null
        if (base === context) return null
        context = base
    }
    return null
}
