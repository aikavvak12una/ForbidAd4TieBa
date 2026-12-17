package com.forbidad4tieba.hook.symbol.contract

import android.content.Intent
import com.forbidad4tieba.hook.contracts.Diagnostics
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialAvatarSource
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialGalleryReady
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialGalleryRoute
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialImageCache
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialImageAccess
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLongViewer
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialNativeViewer
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadOwnerTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReloadTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReplyCapture
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialReplayAccess
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialSubfloorTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialPhotoBinding
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialOriginalAction
import com.forbidad4tieba.hook.symbol.scan.NativeOfflineTrialOriginalActionSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.NativeOfflineTrialGalleryReadySymbolScanner
import com.forbidad4tieba.hook.symbol.scan.NativeOfflineTrialGalleryRouteSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.NativeOfflineTrialPhotoBindingSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.NativeOfflineTrialReloadOwnerSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.NativeOfflineTrialReloadSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.NativeOfflineTrialReplyParserSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.NativeOfflineTrialSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.CommentFilterSymbolScanner
import com.forbidad4tieba.hook.symbol.status.HookPointStatus
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.json.JSONObject

object NativeOfflineTrialContract : SymbolContract("NativeOfflineTrial") {
    internal val targetsDescriptor = text("nativeOfflineTrialTargets")
    internal val replyParserDescriptor = text("nativeOfflineTrialReplyParser")
    internal val photoBindingDescriptor = text("nativeOfflineTrialPhotoBinding")
    internal val privateViewerDescriptor = text("nativeOfflineTrialPrivateViewer")
    internal val longViewerDescriptor = text("nativeOfflineTrialLongViewer")
    internal val originalActionDescriptor = text("nativeOfflineTrialOriginalAction")
    internal val galleryRouteDescriptor = text("nativeOfflineTrialGalleryRoute")
    internal val galleryReadyDescriptor = text("nativeOfflineTrialGalleryReady")
    internal val imageAccessDescriptor = text("nativeOfflineTrialImageAccess")
    internal val subfloorDescriptor = text("nativeOfflineTrialSubfloor")
    internal val avatarSourceDescriptor = text("nativeOfflineTrialAvatarSource")
    internal val replayAccessDescriptor = text("nativeOfflineTrialReplayAccess")
    internal val modernReloadDescriptor = text("nativeOfflineTrialModernReload")
    internal val legacyReloadDescriptor = text("nativeOfflineTrialLegacyReload")
    internal val reloadOwnerDescriptor = text("nativeOfflineTrialReloadOwner")
    private val required = SymbolDependencies(targetsDescriptor)
    private val gallery = SymbolDependencies(
        privateViewerDescriptor, longViewerDescriptor, originalActionDescriptor, galleryRouteDescriptor, galleryReadyDescriptor,
    )

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) = with(scan) {
        output[targetsDescriptor] = runScanStep("NativeOfflineTrial", logger, scanErrors, null as String?) {
            NativeOfflineTrialSymbolScanner.scan(cl, logger)
        }
        output[replyParserDescriptor] = runScanStep("NativeOfflineTrial.ReplyParser", logger, scanErrors, null as String?) {
            NativeOfflineTrialReplyParserSymbolScanner.scan(cl, logger)
        }
        output[photoBindingDescriptor] = runScanStep("NativeOfflineTrial.PhotoBinding", logger, scanErrors, null as String?) {
            NativeOfflineTrialPhotoBindingSymbolScanner.scan(cl, logger)
        }
        output[imageAccessDescriptor] = runScanStep("NativeOfflineTrial.ImageAccess", logger, scanErrors, null as String?) {
            NativeOfflineTrialImageAccess.scan(cl, logger)
        }
        output[avatarSourceDescriptor] = runScanStep("NativeOfflineTrial.AvatarSource", logger, scanErrors, null as String?) {
            NativeOfflineTrialAvatarSource.scan(cl, logger)
        }
        output[replayAccessDescriptor] = runScanStep("NativeOfflineTrial.ReplayAccess", logger, scanErrors, null as String?) {
            NativeOfflineTrialReplayAccess(cl)
            TAGGED_REPLAY
        }
        val subfloor = runScanStep("NativeOfflineTrial.Subfloor", logger, scanErrors, null as String?) {
            NativeOfflineTrialSubfloorTargets.scan(cl, logger)
        }
        output[subfloorDescriptor] = subfloor
        val privateViewer = runScanStep("NativeOfflineTrial.PrivateViewer", logger, scanErrors, null as String?) {
            if (!NativeOfflineTrialNativeViewer.trustedComponent(context)) null
            else {
                NativeOfflineTrialNativeViewer(cl)
                StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS
            }
        }
        output[privateViewerDescriptor] = privateViewer
        val longViewer = runScanStep("NativeOfflineTrial.LongViewer", logger, scanErrors, null as String?) {
            NativeOfflineTrialLongViewer.scan(cl, logger)
        }
        output[longViewerDescriptor] = longViewer
        val originalAction = runScanStep("NativeOfflineTrial.OriginalAction", logger, scanErrors, null as String?) {
            NativeOfflineTrialOriginalActionSymbolScanner.scan(cl, logger)
        }
        output[originalActionDescriptor] = originalAction
        if (privateViewer != null && longViewer != null && originalAction != null) {
            val route = runScanStep("NativeOfflineTrial.GalleryRoute", logger, scanErrors, null as String?) {
                NativeOfflineTrialGalleryRouteSymbolScanner.scan(cl, logger)
            }
            val ready = if (route != null) runScanStep("NativeOfflineTrial.GalleryReady", logger, scanErrors, null as String?) {
                NativeOfflineTrialGalleryReadySymbolScanner.scan(cl, logger, longViewer)
            } else null
            if (ready != null) {
                output[galleryRouteDescriptor] = route
                output[galleryReadyDescriptor] = ready
            }
        }
        val modernReload = runScanStep("NativeOfflineTrial.Reload.Modern", logger, scanErrors, null as String?) {
            NativeOfflineTrialReloadSymbolScanner.scanModern(cl, logger)
        }
        output[modernReloadDescriptor] = modernReload
        output[legacyReloadDescriptor] = runScanStep("NativeOfflineTrial.Reload.Legacy", logger, scanErrors, null as String?) {
            NativeOfflineTrialReloadSymbolScanner.scanLegacy(cl, logger)
        }
        if (modernReload != null) {
            output[reloadOwnerDescriptor] = runScanStep("NativeOfflineTrial.ReloadOwner", logger, scanErrors, null as String?) {
                NativeOfflineTrialReloadOwnerSymbolScanner.scan(cl, logger)
            }
        }

    }

    fun resolve(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialTargets? {
        val descriptor = symbols?.get(targetsDescriptor) ?: return null
        return try {
            NativeOfflineTrialCodec.restore(descriptor, cl).also {
                if (!it.imageProjectionAvailable) {
                    Diagnostics.log("[NativeOfflineTrial] image projection unavailable; base archive remains enabled")
                }
            }
        } catch (failure: Throwable) {
            Diagnostics.log("[NativeOfflineTrial] invalid targets: ${failure.message}")
            Diagnostics.log(failure)
            null
        }
    }

    fun restoreImageCache(cl: ClassLoader): NativeOfflineTrialImageCache? {
        val result = NativeOfflineTrialImageCache.restore(cl)
        result.sources.filterNot(NativeOfflineTrialImageCache.SourceStatus::available).forEach { source ->
            Diagnostics.log("[NativeOfflineTrial] image cache ${source.name} unavailable: ${source.failure}")
        }
        if (result.cache == null) {
            Diagnostics.log("[NativeOfflineTrial] no image cache source is available")
        }
        return result.cache
    }

    fun restoreReplayAccess(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialReplayAccess? {
        if (symbols?.get(replayAccessDescriptor) != TAGGED_REPLAY) return null
        return runCatching { NativeOfflineTrialReplayAccess(cl) }.onFailure {
            Diagnostics.log("[NativeOfflineTrial] replay access unavailable: ${it.javaClass.simpleName}")
        }.getOrNull()
    }

    fun restorePageParser(cl: ClassLoader, symbols: HookSymbols?): Method? =
        symbols?.get(CommentFilterContract.pageNative)?.let { descriptor ->
            runCatching { CommentFilterSymbolScanner.restore(descriptor, CommentFilterSymbolScanner.Path.PAGE_NATIVE, cl) }
                .onFailure { Diagnostics.log("[NativeOfflineTrial] page author parser unavailable: ${it.javaClass.simpleName}") }
                .getOrNull()
        }

    fun restoreAvatarSource(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialAvatarSource? =
        symbols?.get(avatarSourceDescriptor)?.let { descriptor ->
            runCatching { NativeOfflineTrialAvatarSource(cl, descriptor) }.onFailure {
                Diagnostics.log("[NativeOfflineTrial] avatar capture unavailable: ${it.javaClass.simpleName}")
            }.getOrNull()
        }

    fun restoreImageAccess(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialImageAccess? =
        symbols?.get(imageAccessDescriptor)?.let { descriptor ->
            runCatching { NativeOfflineTrialImageAccess(cl, descriptor) }.onFailure {
                Diagnostics.log("[NativeOfflineTrial] image access unavailable: ${it.javaClass.simpleName}")
            }.getOrNull()
        }

    fun restoreReplyCapture(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialReplyCapture? {
        val descriptor = symbols?.get(replyParserDescriptor) ?: return null
        return try {
            NativeOfflineTrialReplyCapture.restore(cl, NativeOfflineTrialReplyParserSymbolScanner.restore(descriptor, cl))
        } catch (failure: Throwable) {
            Diagnostics.log("[NativeOfflineTrial] invalid reply parser: ${failure.message}")
            Diagnostics.log(failure)
            null
        }
    }

    fun restorePrivateViewer(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialNativeViewer? {
        if (symbols?.get(privateViewerDescriptor) != StableTiebaHookPoints.IMAGE_VIEWER_ACTIVITY_CLASS) return null
        return runCatching { NativeOfflineTrialNativeViewer(cl) }.onFailure {
            Diagnostics.log("[NativeOfflineTrial] invalid private image viewer: ${it.message}")
        }.getOrNull()
    }

    fun restoreSubfloors(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialSubfloorTargets? =
        symbols?.get(subfloorDescriptor)?.let { descriptor ->
            runCatching { NativeOfflineTrialSubfloorTargets(cl, descriptor) }.onFailure {
                Diagnostics.log("[NativeOfflineTrial] invalid subfloor access: ${it.message}")
            }.getOrNull()
        }

    fun restoreLongViewer(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialLongViewer? =
        symbols?.get(longViewerDescriptor)?.let { descriptor ->
            runCatching { NativeOfflineTrialLongViewer(cl, descriptor) }.onFailure {
                Diagnostics.log("[NativeOfflineTrial] invalid long image viewer: ${it.message}")
            }.getOrNull()
        }

    fun restoreGalleryRoute(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialGalleryRoute? {
        if (symbols == null || gallery.checks(symbols).any { !it.second }) return null
        return runCatching { NativeOfflineTrialGalleryRoute(cl, requireNotNull(symbols[galleryRouteDescriptor])) }
            .onFailure { Diagnostics.log("[NativeOfflineTrial] invalid gallery route: ${it.message}") }.getOrNull()
    }

    fun restoreGalleryReady(cl: ClassLoader, symbols: HookSymbols?, longViewer: NativeOfflineTrialLongViewer?): NativeOfflineTrialGalleryReady? {
        if (symbols == null || longViewer == null || gallery.checks(symbols).any { !it.second }) return null
        return runCatching { NativeOfflineTrialGalleryReady(cl, requireNotNull(symbols[galleryReadyDescriptor]), longViewer) }
            .onFailure { Diagnostics.log("[NativeOfflineTrial] invalid gallery ready: ${it.message}") }.getOrNull()
    }

    fun restoreOriginalAction(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialOriginalAction? =
        symbols?.get(originalActionDescriptor)?.let { descriptor ->
            runCatching { NativeOfflineTrialOriginalAction(cl, descriptor) }.onFailure {
                Diagnostics.log("[NativeOfflineTrial] invalid original image action: ${it.message}")
            }.getOrNull()
        }

    fun restorePhotoBinding(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialPhotoBinding? =
        symbols?.get(photoBindingDescriptor)?.let { descriptor ->
            runCatching { NativeOfflineTrialPhotoBindingSymbolScanner.restore(descriptor, cl) }.onFailure {
                Diagnostics.log("[NativeOfflineTrial] invalid photo binding: ${it.message}")
            }.getOrNull()
        }

    fun restoreModernReload(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialReloadTargets.Modern? =
        symbols?.get(modernReloadDescriptor)?.let { descriptor ->
            runCatching { NativeOfflineTrialReloadTargets.Modern(cl, descriptor) }.onFailure {
                Diagnostics.log("[NativeOfflineTrial] invalid modern reload access: ${it.message}")
            }.getOrNull()
        }

    fun restoreLegacyReload(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialReloadTargets.Legacy? =
        symbols?.get(legacyReloadDescriptor)?.let { descriptor ->
            runCatching { NativeOfflineTrialReloadTargets.Legacy(cl, descriptor) }.onFailure {
                Diagnostics.log("[NativeOfflineTrial] invalid legacy reload access: ${it.message}")
            }.getOrNull()
        }

    fun restoreReloadOwner(cl: ClassLoader, symbols: HookSymbols?): NativeOfflineTrialReloadOwnerTargets? =
        symbols?.get(reloadOwnerDescriptor)?.let { descriptor ->
            runCatching { NativeOfflineTrialReloadOwnerTargets(cl, descriptor) }.onFailure {
                Diagnostics.log("[NativeOfflineTrial] invalid reload owner: ${it.message}")
            }.getOrNull()
        }

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        val descriptor = symbols[targetsDescriptor]
        return try {
            descriptor?.let { NativeOfflineTrialCodec.restore(it, cl) }
            symbols[replyParserDescriptor]?.let {
                requireNotNull(NativeOfflineTrialReplyCapture.restore(cl, NativeOfflineTrialReplyParserSymbolScanner.restore(it, cl)))
            }
            symbols[photoBindingDescriptor]?.let { NativeOfflineTrialPhotoBindingSymbolScanner.restore(it, cl) }
            symbols[imageAccessDescriptor]?.let { NativeOfflineTrialImageAccess(cl, it) }
            symbols[avatarSourceDescriptor]?.let { NativeOfflineTrialAvatarSource(cl, it) }
            symbols[replayAccessDescriptor]?.let { requireNotNull(restoreReplayAccess(cl, symbols)) }
            symbols[subfloorDescriptor]?.let { NativeOfflineTrialSubfloorTargets(cl, it) }
            symbols[privateViewerDescriptor]?.let { requireNotNull(restorePrivateViewer(cl, symbols)) }
            symbols[longViewerDescriptor]?.let { NativeOfflineTrialLongViewer(cl, it) }
            symbols[originalActionDescriptor]?.let { NativeOfflineTrialOriginalAction(cl, it) }
            if (symbols[galleryRouteDescriptor] != null || symbols[galleryReadyDescriptor] != null) {
                requireNotNull(restoreGalleryRoute(cl, symbols))
                requireNotNull(restoreGalleryReady(cl, symbols, restoreLongViewer(cl, symbols)))
            }
            symbols[modernReloadDescriptor]?.let { NativeOfflineTrialReloadTargets.Modern(cl, it) }
            symbols[legacyReloadDescriptor]?.let { NativeOfflineTrialReloadTargets.Legacy(cl, it) }
            symbols[reloadOwnerDescriptor]?.let {
                requireNotNull(symbols[modernReloadDescriptor])
                NativeOfflineTrialReloadOwnerTargets(cl, it)
            }
            true
        } catch (failure: Throwable) {
            Diagnostics.log("[NativeOfflineTrial] invalid cache: ${failure.message}")
            false
        }
    }

    internal override fun capabilities(symbols: HookSymbols): Map<String, HookFeatureStatus> =
        mapOf(HookFeatureKey.NATIVE_OFFLINE_TRIAL to required.requiredStatus(symbols))

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        add("NativeOfflineTrial.Request", symbols[targetsDescriptor] ?: "-", required.checks(symbols))
        add("NativeOfflineTrial.Dispatch", symbols[targetsDescriptor] ?: "-", required.checks(symbols))
        add("NativeOfflineTrial.Publish", symbols[targetsDescriptor] ?: "-", required.checks(symbols))
        addOptional("NativeOfflineTrial.ReplyParser", symbols[replyParserDescriptor] ?: "-", listOf(replyParserDescriptor.check(symbols)))
        addOptional("NativeOfflineTrial.PhotoBinding", symbols[photoBindingDescriptor] ?: "-", listOf(photoBindingDescriptor.check(symbols)))
        addOptional("NativeOfflineTrial.PrivateViewer", symbols[privateViewerDescriptor] ?: "-", listOf(privateViewerDescriptor.check(symbols)))
        addOptional("NativeOfflineTrial.LongViewer", symbols[longViewerDescriptor] ?: "-", listOf(longViewerDescriptor.check(symbols)))
        addOptional("NativeOfflineTrial.Gallery", symbols[galleryReadyDescriptor] ?: "-", gallery.checks(symbols))
        addOptional("NativeOfflineTrial.OriginalAction", symbols[originalActionDescriptor] ?: "-", listOf(originalActionDescriptor.check(symbols), longViewerDescriptor.check(symbols)))
        val originalLabel = symbols[originalActionDescriptor]?.let { runCatching { NativeOfflineTrialOriginalAction.labelName(it) }.getOrNull() }
        addOptional("NativeOfflineTrial.OriginalAction.Label", originalLabel ?: "-", listOf(
            "${originalActionDescriptor.cacheKey}.label" to (originalLabel != null),
            privateViewerDescriptor.check(symbols), longViewerDescriptor.check(symbols),
        ))
        addOptional("NativeOfflineTrial.ImageAccess", symbols[imageAccessDescriptor] ?: "-", listOf(imageAccessDescriptor.check(symbols)))
        addOptional("NativeOfflineTrial.AvatarSource", symbols[avatarSourceDescriptor] ?: "-", listOf(avatarSourceDescriptor.check(symbols)))
        addOptional("NativeOfflineTrial.ReplayAccess", symbols[replayAccessDescriptor] ?: "-", listOf(replayAccessDescriptor.check(symbols)))
        addOptional("NativeOfflineTrial.PageAuthors", symbols[CommentFilterContract.pageNative] ?: "-", listOf(CommentFilterContract.pageNative.check(symbols)))
        addOptional("NativeOfflineTrial.Subfloor", symbols[subfloorDescriptor] ?: "-", listOf(subfloorDescriptor.check(symbols)))
        addOptional("NativeOfflineTrial.Reload.Modern", symbols[modernReloadDescriptor] ?: "-", listOf(modernReloadDescriptor.check(symbols)))
        addOptional("NativeOfflineTrial.Reload.Legacy", symbols[legacyReloadDescriptor] ?: "-", listOf(legacyReloadDescriptor.check(symbols)))
        addOptional("NativeOfflineTrial.ReloadOwner", symbols[reloadOwnerDescriptor] ?: "-", listOf(reloadOwnerDescriptor.check(symbols)))
    }.build()

    internal override val pointOwners = listOf(PointOwner("NativeOfflineTrial.", true, listOf(HookFeatureKey.NATIVE_OFFLINE_TRIAL)))
    private const val TAGGED_REPLAY = "tagged-page-replay"
}

internal object NativeOfflineTrialCodec {
    const val RESPONSE = "tbclient.PbPage.PbPageResIdl"
    private val methodKeys = setOf("request", "dispatch", "publish", "prime", "register", "observer")
    private val fieldKeys = setOf("threadId", "stage", "response", "started")

    fun restore(value: String, cl: ClassLoader): NativeOfflineTrialTargets {
        val root = JSONObject(value)
        require(root.getInt("v") == 1 && keys(root) == setOf("v", "methods", "fields"))
        val methods = root.getJSONObject("methods")
        val fields = root.getJSONObject("fields")
        require(keys(methods) == methodKeys && keys(fields) == fieldKeys)
        fun method(key: String): Method {
            val spec = methods.getJSONObject(key)
            require(keys(spec) == setOf("owner", "name", "params", "return", "static"))
            val params = spec.getJSONArray("params")
            return type(spec.getString("owner"), cl).getDeclaredMethod(spec.getString("name"),
                *Array(params.length()) { type(params.getString(it), cl) }).apply {
                require(returnType == type(spec.getString("return"), cl) &&
                    Modifier.isStatic(modifiers) == spec.getBoolean("static") &&
                    !isBridge && !Modifier.isAbstract(modifiers) == !declaringClass.isInterface)
                isAccessible = true
            }
        }
        fun field(key: String): Field {
            val spec = fields.getJSONObject(key)
            require(keys(spec) == setOf("owner", "name", "type"))
            return type(spec.getString("owner"), cl).getDeclaredField(spec.getString("name")).apply {
                require(this.type == type(spec.getString("type"), cl) &&
                    !Modifier.isStatic(modifiers) && !Modifier.isFinal(modifiers))
                isAccessible = true
            }
        }
        val request = method("request")
        val dispatch = method("dispatch")
        val publish = method("publish")
        val prime = method("prime")
        val register = method("register")
        val observer = method("observer")
        val threadId = field("threadId")
        val stage = field("stage")
        val response = field("response")
        val started = field("started")
        val owner = request.declaringClass
        require(!owner.isInterface && !Modifier.isAbstract(owner.modifiers))
        require(listOf(request, dispatch, publish, register).all {
            it.declaringClass == owner && !Modifier.isStatic(it.modifiers) && Modifier.isPublic(it.modifiers)
        })
        require(request.returnType == Boolean::class.javaPrimitiveType && request.parameterCount == 2 &&
            request.parameterTypes[0] == Intent::class.java && request.parameterTypes[1].isInterface)
        require(dispatch.returnType == Void.TYPE && dispatch.parameterCount == 0)
        require(publish.returnType in setOf(Void.TYPE, Long::class.javaPrimitiveType) && publish.parameterCount == 0)
        require(listOf(request, dispatch, publish, register).distinct().size == 4)
        require(Modifier.isStatic(prime.modifiers) && prime.parameterTypes.contentEquals(arrayOf(Intent::class.java)) &&
            prime.returnType in setOf(Void.TYPE, Boolean::class.javaPrimitiveType))
        require(observer.declaringClass.isInterface && observer.returnType == Void.TYPE &&
            observer.parameterTypes.map { it.name } == listOf("int", "int", RESPONSE))
        require(register.returnType == Void.TYPE && register.parameterTypes.contentEquals(arrayOf(observer.declaringClass)))
        require(listOf(threadId, stage, response, started).all { it.declaringClass == owner })
        require(threadId.type == String::class.java && stage.type == Int::class.javaPrimitiveType &&
            response.type.name == RESPONSE && started.type == Boolean::class.javaPrimitiveType)
        return NativeOfflineTrialTargets(request, dispatch, publish, prime, threadId, stage, response, started, cl)
    }

    private fun type(name: String, cl: ClassLoader): Class<*> = if (name == "void") Void.TYPE else
        requireNotNull(CacheTargetValidation.resolveCachedParameterClass(name, cl)) { "Missing native offline type: $name" }

    private fun keys(value: JSONObject): Set<String> = value.keys().asSequence().toSet()
}
