package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.config.ModuleDataFiles
import com.forbidad4tieba.hook.config.backup.SettingsBackupDocument
import com.forbidad4tieba.hook.utils.toLowerHex
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/** Portable backups share content-addressed assets. Raw databases, native payloads and paths never leave the device. */
internal object NativeOfflineArchiveBackup {
    internal const val ARCHIVE_COMMENT = "FA4TB_BACKUP"
    private const val FORMAT = "fa4tb-backup"
    private const val VERSION = 1
    private const val SETTINGS = "settings.json"
    private const val BUFFER_SIZE = 32 * 1024
    private val threadPath = Regex("threads/([1-9][0-9]{0,23})\\.json")
    private val blobPath = Regex("assets/blobs/([0-9a-f]{64})\\.(jpg|png|gif|webp)")
    private val fileTime = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)

    fun defaultFileName(time: LocalDateTime = LocalDateTime.now()): String =
        "FA4TB-backup-${time.format(fileTime)}.zip"

    fun write(output: OutputStream, settings: ByteArray?, threadIds: List<String>, load: (String) -> NativeOfflineArchiveRepository.LoadedPortableThread) {
        require(settings != null || threadIds.isNotEmpty()) { "Empty backup selection" }
        settings?.let { SettingsBackupDocument.checkSize(it.size) }
        require(threadIds.distinct().size == threadIds.size)
        var total = 0L
        val assets = LinkedHashMap<String, File>()
        ZipOutputStream(output.buffered(BUFFER_SIZE)).use { zip ->
            zip.setComment(ARCHIVE_COMMENT)
            fun writeEntry(name: String, bytes: ByteArray) {
                total += bytes.size
                require(total <= NativeOfflineArchiveTransfer.MAX_ARCHIVE_BYTES)
                zip.putNextEntry(entry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            val manifest = JSONObject().put("format", FORMAT).put("version", VERSION)
                .put("settings", settings != null).put("threads", JSONArray(threadIds))
            writeEntry("manifest.json", manifest.toString().toByteArray(Charsets.UTF_8))
            settings?.let { writeEntry(SETTINGS, it) }
            threadIds.forEach { id ->
                require(threadPath.matches("threads/$id.json"))
                val saved = load(id)
                check(saved.thread.threadId == id && saved.content.coverage.canExport) { "Incomplete portable thread" }
                val exported = NativeOfflineArchiveTransfer.export(saved)
                writeEntry("threads/$id.json", exported.model.toByteArray(Charsets.UTF_8))
                exported.paths.forEach { (file, path) -> assets.putIfAbsent(path, file) }
                require(assets.size + threadIds.size + 2 <= NativeOfflineArchiveTransfer.MAX_ENTRIES)
            }
            // Image formats are already compressed; retain text compression and avoid repeating it for image bytes.
            zip.setLevel(Deflater.NO_COMPRESSION)
            val buffer = ByteArray(BUFFER_SIZE)
            assets.forEach { (path, file) ->
                total += file.length()
                require(total <= NativeOfflineArchiveTransfer.MAX_ARCHIVE_BYTES)
                zip.putNextEntry(entry(path))
                file.inputStream().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        zip.write(buffer, 0, read)
                    }
                }
                zip.closeEntry()
            }
        }
    }

    class Selection internal constructor(
        private val staging: File,
        val settings: String?,
        private val models: Map<String, File>,
        private val blobs: Map<String, File>,
    ) : Closeable {
        val threadCount: Int get() = models.size
        private var cachedPlans: List<NativeOfflineArchiveTransfer.ImportPlan>? = null

        fun validatePosts() {
            val shouldCache = models.values.sumOf { it.length() } <= MAX_CACHED_PLAN_MODEL_BYTES
            val plans = if (shouldCache) ArrayList<NativeOfflineArchiveTransfer.ImportPlan>(models.size) else null
            models.forEach { (id, file) ->
                val plan = NativeOfflineArchiveTransfer.prepare(JSONObject(file.readText()), blobs)
                require(plan.threadId == id)
                plans?.add(plan)
            }
            cachedPlans = plans
        }

        fun restorePosts(repository: NativeOfflineArchiveRepository, accountId: String, isCurrent: () -> Boolean) {
            val prepared = cachedPlans
            cachedPlans = null
            if (prepared != null) {
                prepared.forEach { plan ->
                    check(isCurrent()) { "Backup account changed" }
                    NativeOfflineArchiveTransfer.apply(repository, accountId, plan, isCurrent)
                }
            } else {
                models.forEach { (_, file) ->
                    check(isCurrent()) { "Backup account changed" }
                    NativeOfflineArchiveTransfer.apply(
                        repository,
                        accountId,
                        NativeOfflineArchiveTransfer.prepare(JSONObject(file.readText()), blobs),
                        isCurrent,
                    )
                }
            }
        }

        override fun close() {
            cachedPlans = null
            ModuleDataFiles.delete(requireNotNull(staging.parentFile), staging.name)
        }
    }

    private const val MAX_CACHED_PLAN_MODEL_BYTES = 8L * 1024 * 1024

    fun read(input: InputStream, stagingParent: File): Selection {
        val staging = Files.createTempDirectory(stagingParent.toPath(), "offline-backup-").toFile()
        try {
            var total = 0L
            var settings: String? = null
            var manifest: JSONObject? = null
            val models = LinkedHashMap<String, File>()
            val blobs = LinkedHashMap<String, File>()
            val seen = HashSet<String>()
            val buffer = ByteArray(BUFFER_SIZE)
            val header = ByteArray(16)
            ZipInputStream(input.buffered(BUFFER_SIZE)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(!entry.isDirectory && seen.add(entry.name) && seen.size <= NativeOfflineArchiveTransfer.MAX_ENTRIES)
                    val thread = threadPath.matchEntire(entry.name)
                    val blob = blobPath.matchEntire(entry.name)
                    val limit = when {
                        entry.name == SETTINGS -> SettingsBackupDocument.MAX_BYTES.toLong()
                        entry.name == "manifest.json" || thread != null -> NativeOfflineArchiveTransfer.MAX_MODEL_BYTES
                        blob != null -> NativeOfflineArchiveMedia.MAX_SINGLE_IMAGE_BYTES
                        else -> error("Unexpected backup entry")
                    }
                    val file = ModuleDataFiles.resolve(staging, "entry-${seen.size}")
                    val digest = if (blob != null) MessageDigest.getInstance("SHA-256") else null
                    var size = 0L
                    var headerCount = 0
                    file.outputStream().use { out ->
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            if (blob != null && headerCount < header.size) {
                                val take = minOf(count, header.size - headerCount)
                                System.arraycopy(buffer, 0, header, headerCount, take)
                                headerCount += take
                            }
                            size += count; total += count
                            require(size <= limit && total <= NativeOfflineArchiveTransfer.MAX_ARCHIVE_BYTES)
                            digest?.update(buffer, 0, count); out.write(buffer, 0, count)
                        }
                    }
                    when {
                        entry.name == SETTINGS -> settings = file.readText(Charsets.UTF_8)
                        entry.name == "manifest.json" -> manifest = JSONObject(file.readText(Charsets.UTF_8))
                        thread != null -> models[thread.groupValues[1]] = file
                        blob != null -> {
                            val hash = checkNotNull(digest).digest().toLowerHex()
                            require(hash == blob.groupValues[1]) { "Backup asset digest mismatch" }
                            require(NativeOfflineTrialImageFiles.detectExtension(header, headerCount, size) == blob.groupValues[2])
                            val named = ModuleDataFiles.resolve(staging, "${blob.groupValues[1]}.${blob.groupValues[2]}")
                            Files.move(file.toPath(), named.toPath())
                            blobs[entry.name] = named
                        }
                    }
                    zip.closeEntry()
                }
            }
            val info = requireNotNull(manifest)
            require(info.opt("format") == FORMAT && info.opt("version") == VERSION && info.getBoolean("settings") == (settings != null))
            val declared = info.getJSONArray("threads")
            require(declared.length() == models.size && (0 until declared.length()).map { declared.getString(it) }.toSet() == models.keys)
            require(settings != null || models.isNotEmpty())
            return Selection(staging, settings, models, blobs)
        } catch (failure: Throwable) {
            ModuleDataFiles.delete(stagingParent, staging.name)
            throw failure
        }
    }

    private fun entry(name: String): ZipEntry = ZipEntry(name)
}
