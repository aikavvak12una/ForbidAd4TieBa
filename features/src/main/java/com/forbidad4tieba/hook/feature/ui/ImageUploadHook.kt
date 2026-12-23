package com.forbidad4tieba.hook.feature.ui

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.forbidad4tieba.hook.InstallOutcome
import com.forbidad4tieba.hook.InstallState
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.ImageUploadSymbols
import com.forbidad4tieba.hook.ui.UiText
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.lang.reflect.Method
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

object ImageUploadHook {
    private const val TAG = "ImageUploadHook"
    private const val IMAGE_TYPE_EMOTION = 1

    private val loggedForceOriginal = AtomicBoolean(false)
    private val loggedOriginalFallback = AtomicBoolean(false)
    private val loggedSanitized = AtomicBoolean(false)
    private val serialFinalCheck = ThreadLocal<Boolean>()

    @Synchronized
    internal fun hook(
        targets: ImageUploadSymbols,
        protect: Boolean = ConfigManager.snapshot().isSafeUploadStripMetadataEnabled,
    ): InstallOutcome? {
        val module = XposedCompat.module ?: return InstallOutcome.skipped("module unavailable")
        // A requested privacy guarantee is a prerequisite for every original-upload callback.
        if (protect) installProtection(module, targets)?.let { return it }

        val isOriginalField = targets.writeImagesInfoIsOriginalField
        val uploadMustAllSucc = targets.uploaderUploadMustAllSuccMethod
        if (targets.parallelWorkerUploadMethod == null && uploadMustAllSucc != null && isOriginalField != null) {
            RuntimeHooks.builder(module, uploadMustAllSucc, TAG, "hook:uploadMustAllSucc").intercept { chain ->
                withForcedOriginalImagesInfo(chain.args.getOrNull(0), isOriginalField, targets, protect) {
                    chain.proceed()
                }
            }
        }

        fun hookOriginalUpload(method: Method, point: String, source: String) {
            val deferToFinalCheck = method != targets.parallelWorkerUploadMethod
            RuntimeHooks.builder(module, method, TAG, point).intercept { chain ->
                val settings = ConfigManager.snapshot()
                val track = protect && settings.isSafeUploadStripMetadataEnabled
                val previous = if (track) serialFinalCheck.get() else null
                if (track) serialFinalCheck.set(deferToFinalCheck)
                try {
                    if (!settings.canForceOriginal(protect) || chain.args[1] != false ||
                        !shouldForceOriginal(chain.args[0], targets)
                    ) {
                        return@intercept chain.proceed()
                    }
                    val forced = chain.args.toTypedArray()
                    forced[1] = true
                    proceedWithForcedOriginalAndFallback(
                        source = source,
                        targets = targets,
                        proceedForced = { chain.proceed(forced) },
                        proceedDefault = { chain.proceed() },
                    )
                } finally {
                    if (track) {
                        if (previous == null) serialFinalCheck.remove() else serialFinalCheck.set(previous)
                    }
                }
            }
        }

        val serial = targets.uploaderUploadInBackgroundMethod
        if (serial != null) {
            hookOriginalUpload(serial, "hook:uploadInBackground", "serial")
        } else {
            targets.uploaderUploadInBackground3Method?.let {
                hookOriginalUpload(it, "hook:uploadInBackground3", "3-arg")
            }
        }
        targets.parallelWorkerUploadMethod?.let {
            hookOriginalUpload(it, "hook:parallelWorkerUpload", "parallel")
        }
        return null // RuntimeHooks measures retained handles, including optional original-upload paths.
    }

    private fun SettingsSnapshot.canForceOriginal(protectedAtInstall: Boolean): Boolean =
        isPreferOriginalUploadEnabled && (!isSafeUploadStripMetadataEnabled || protectedAtInstall)

    private fun installProtection(module: XposedInterface, targets: ImageUploadSymbols): InstallOutcome? {
        val upload = targets.uploaderUploadFileOrByteMethod
        val processor = targets.processorProcessMethod
        if (upload == null || processor == null) {
            return InstallOutcome(InstallState.FAILED, reason = UiText.Settings.SAFE_UPLOAD_UNAVAILABLE)
        }
        var finalGuard: XposedInterface.HookHandle? = null
        try {
            // Serial calls and direct byte transfers use this final entry.
            fun registerGuard() = RuntimeHooks.builder(module, upload, TAG, "hook:uploadFileOrByte").intercept { chain ->
                if (!ConfigManager.snapshot().isSafeUploadStripMetadataEnabled) return@intercept chain.proceed()
                val args = chain.args.toTypedArray()
                if (!prepareSafePayload(args, targets)) {
                    // The host returns its local invalid-image result before starting a transfer.
                    args[0] = null
                    args[1] = null
                    notifyUploadBlocked()
                }
                chain.proceed(args)
            }
            // Release an inert handle left by a failed rollback before retrying the pair.
            val guard = registerGuard()
            finalGuard = if (RuntimeHooks.ownsActiveHandle(guard)) guard else {
                guard.unhook()
                registerGuard()
            }
            // Parallel workers send their own chunks directly after processing.
            RuntimeHooks.builder(module, processor, TAG, "hook:processorProcess").intercept { chain ->
                val result = chain.proceed()
                if (!ConfigManager.snapshot().isSafeUploadStripMetadataEnabled || serialFinalCheck.get() == true ||
                    result !is String || result.isBlank()
                ) {
                    return@intercept result
                }
                SafeUploadSanitizer.sanitizeForUpload(
                    result, isGifImageFileInfo(chain.args[1], targets), targets, chain.args[2] == true,
                ) ?: run {
                    notifyUploadBlocked()
                    ""
                }
            }
            return null
        } catch (failure: Throwable) {
            val state = when {
                finalGuard == null -> InstallState.FAILED
                runCatching { finalGuard.unhook() }.isSuccess -> InstallState.ROLLED_BACK
                else -> InstallState.ROLLBACK_FAILED
            }
            XposedCompat.log(failure)
            return InstallOutcome(state, reason = UiText.Settings.SAFE_UPLOAD_UNAVAILABLE)
        }
    }

    internal fun prepareSafePayload(args: Array<Any?>, targets: ImageUploadSymbols): Boolean {
        val path = args[0] as? String
        val bytes = args[1] as? ByteArray
        if (path != null) {
            val safe = SafeUploadSanitizer.sanitizeForUpload(path, false, targets, args[2] == true) ?: return false
            args[0] = safe
            args[1] = null
            if (safe == path) return true
        } else if (bytes != null) {
            val stripped = runCatching { ImageMetadataStripper.strip(bytes) }.getOrNull()
            if (stripped !is MetadataStripResult.Stripped) return false
            args[1] = stripped.bytes
            if (!stripped.modified) return true
        } else {
            return false
        }
        if (loggedSanitized.compareAndSet(false, true)) {
            XposedCompat.log("[$TAG] stripped privacy metadata on upload")
        }
        return true
    }

    private fun notifyUploadBlocked() {
        runCatching {
            val context = ConfigManager.getAppContext() ?: return
            Handler(Looper.getMainLooper()).post {
                runCatching { Toast.makeText(context, UiText.Settings.SAFE_UPLOAD_BLOCKED, Toast.LENGTH_LONG).show() }
            }
        }
    }

    internal inline fun proceedWithForcedOriginalAndFallback(
        source: String,
        targets: ImageUploadSymbols,
        proceedForced: () -> Any?,
        proceedDefault: () -> Any?,
    ): Any? {
        if (loggedForceOriginal.compareAndSet(false, true)) {
            XposedCompat.log("[$TAG] forcing original image upload ($source)")
        }
        val forcedResult = proceedForced()
        if (isLocalOriginalFileError(forcedResult, targets)) {
            if (loggedOriginalFallback.compareAndSet(false, true)) {
                XposedCompat.logW("[$TAG] forced original rejected locally ($source), falling back to host default")
            } else {
                XposedCompat.logD { "[$TAG] forced original fallback to host default ($source)" }
            }
            return proceedDefault()
        }
        return forcedResult
    }

    internal fun isLocalOriginalFileError(result: Any?, targets: ImageUploadSymbols): Boolean {
        if (result == null) return false
        val errorCodeField = targets.uploadResultErrorCodeField ?: return false
        val errorCode = runCatching { errorCodeField.getInt(result) }.getOrNull() ?: return false
        if (errorCode != targets.interErrorFileErrorCode) return false
        val picInfo = targets.uploadResultPicInfoField ?: return false
        return runCatching { picInfo.get(result) == null }.getOrDefault(false)
    }

    private inline fun withForcedOriginalImagesInfo(
        writeImagesInfo: Any?,
        isOriginalField: java.lang.reflect.Field,
        targets: ImageUploadSymbols,
        protect: Boolean,
        proceed: () -> Any?,
    ): Any? {
        if (!ConfigManager.snapshot().canForceOriginal(protect) || writeImagesInfo == null) {
            return proceed()
        }
        if (!canForceBatchOriginal(writeImagesInfo, targets)) {
            return proceed()
        }
        val previous = runCatching { isOriginalField.getBoolean(writeImagesInfo) }.getOrNull()
        if (previous != false) {
            return proceed()
        }
        val updated = runCatching {
            isOriginalField.setBoolean(writeImagesInfo, true)
            true
        }.getOrDefault(false)
        if (!updated) {
            return proceed()
        }
        if (loggedForceOriginal.compareAndSet(false, true)) {
            XposedCompat.log("[$TAG] forcing original image upload (batch)")
        }
        return try {
            proceed()
        } finally {
            runCatching { isOriginalField.setBoolean(writeImagesInfo, false) }
        }
    }

    private fun canForceBatchOriginal(writeImagesInfo: Any, targets: ImageUploadSymbols): Boolean {
        val getImages = targets.writeImagesInfoGetImagesMethod ?: return true
        val list = runCatching { getImages.invoke(writeImagesInfo) as? List<*> }.getOrNull() ?: return false
        if (list.isEmpty()) return false
        return list.all { item -> item != null && shouldForceOriginal(item, targets) }
    }

    internal fun shouldForceOriginal(imageFileInfo: Any?, targets: ImageUploadSymbols): Boolean {
        if (imageFileInfo == null) return false
        val getImageType = targets.imageFileInfoGetImageTypeMethod ?: return false
        val imageType = runCatching { getImageType.invoke(imageFileInfo) as? Int }.getOrNull() ?: return false
        if (imageType == IMAGE_TYPE_EMOTION) return false

        val getFilePath = targets.imageFileInfoGetFilePathMethod ?: return true
        val filePath = runCatching { getFilePath.invoke(imageFileInfo) as? String }.getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return false
        val file = File(filePath)
        if (!file.isFile || file.length() <= 0L) return false

        if (isUncompressibleOriginFormat(file, isGifImageFileInfo(imageFileInfo, targets))) {
            val maxOriginSize = SafeUploadSanitizer.resolveMaxOriginSize(targets)
            if (file.length() > maxOriginSize) {
                return false
            }
        }
        return true
    }

    private fun isUncompressibleOriginFormat(file: File, isGifHint: Boolean): Boolean {
        if (isGifHint) return true
        val lowerName = file.name.lowercase(Locale.ROOT)
        if (lowerName.endsWith(".gif") || lowerName.endsWith(".webp")) return true
        val header = SafeUploadSanitizer.readFileHeader(file, 16)
        return when (ImageMetadataStripper.detectFormat(header)) {
            DetectedImageFormat.GIF,
            DetectedImageFormat.WEBP,
            -> true
            else -> false
        }
    }

    private fun isGifImageFileInfo(imageFileInfo: Any?, targets: ImageUploadSymbols): Boolean {
        if (imageFileInfo == null) return false
        val isGifMethod = targets.imageFileInfoIsGifMethod ?: return false
        return runCatching { isGifMethod.invoke(imageFileInfo) as? Boolean ?: false }.getOrDefault(false)
    }
}
