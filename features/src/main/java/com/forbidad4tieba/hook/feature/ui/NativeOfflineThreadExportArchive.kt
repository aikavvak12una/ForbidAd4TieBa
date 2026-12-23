package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialAuthorDetails
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLink
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.SortMode
import com.forbidad4tieba.hook.symbol.model.nativeOfflineTrialSortMode
import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchiveDb.SubfloorOrder
import com.forbidad4tieba.hook.utils.toLowerHex
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as Text
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadHtml.readerContent
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadHtml.exportHtml
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadHtml.threadHtml
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadHtml.subfloorHtml
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadHtml.appendReaderLink
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadHtml.appendHtml
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadHtml.renderReaderPost
import java.io.File
import java.io.OutputStream
import java.util.IdentityHashMap
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.Asset
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.ContentBlock
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.Post
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.ReaderPage
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.ReaderPhoto
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.ReaderSubfloors
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.HotOrder

internal object NativeOfflineThreadExportArchive {
    internal const val ARCHIVE_COMMENT = "FA4TB_THREAD"
    const val FORMAT_VERSION = 1
    private const val FORMAT_NAME = "native-offline-thread"
    private const val BUFFER_SIZE = 16 * 1024
    private const val ASSETS_PREFIX = "assets/"
    private val assetSegment = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")
    private val readerRoute = Regex("/page/(asc|desc|hot)/(all|author)/([1-9][0-9]*)\\.html")
    private val subfloorRoute = Regex("/replies/([1-9][0-9]*)/(hot/)?([1-9][0-9]*)\\.html")
    private val searchRoute = Regex("/search/([0-9a-f]{2,1600})/([1-9][0-9]*)\\.html")
    private val readerSortModes = mapOf("asc" to SortMode.ASC, "desc" to SortMode.DESC, "hot" to SortMode.HOT)

    data class ThreadMetadata(
        val threadId: String,
        val title: String,
        val forumName: String,
        val savedAt: Long,
        val updatedAt: Long,
        val firstSaveInfo: NativeOfflineArchiveSaveInfo? = null,
        val lastSaveInfo: NativeOfflineArchiveSaveInfo? = null,
    )

    data class ThreadArchive(
        val metadata: ThreadMetadata,
        val posts: List<Post>,
    )

    data class Author(
        val nickname: String,
        val avatar: Asset? = null,
        val details: NativeOfflineTrialAuthorDetails = NativeOfflineTrialAuthorDetails(),
    )

    data class Post(
        val postId: String,
        val floor: Int?,
        val createdAt: Long,
        val author: Author? = null,
        val content: List<ContentBlock>,
        val subposts: List<Post> = emptyList(),
        val authorId: Long? = null,
        val agreeCount: Long? = null,
        val subpostCount: Int? = null,
    )

    sealed interface ContentBlock {
        data class Text(val value: String, val link: NativeOfflineTrialLink? = null) : ContentBlock
        data class Image(val asset: Asset, val alt: String = "", val width: Int? = null, val height: Int? = null, val meme: Boolean = false) : ContentBlock
        data class Emoticon(val name: String, val pngBase64: String) : ContentBlock
        data class Missing(val label: String) : ContentBlock
    }

    data class Asset(
        val relativePath: String,
        val file: File,
        val preview: Asset? = null,
        val original: Asset? = null,
        val sourceUrl: String? = null,
    )

    class ReaderDocument(
        val startPath: String,
        val images: Map<String, File>,
        private val photo: (String) -> ReaderPhoto?,
        private val page: (String) -> ReaderRoute?,
        private val alive: AtomicBoolean,
        private val onClose: () -> Unit = {},
    ) {
        fun acceptsPage(path: String): Boolean = page(path) != null
        fun screen(path: String): ReaderScreen? = page(path)?.screen
        fun render(path: String, fragment: Boolean = false): String? = page(path)?.render?.invoke(fragment)
        fun photo(path: String): ReaderPhoto? = photo.invoke(path)
        fun close() = synchronized(alive) { if (alive.getAndSet(false)) onClose() }
        fun paging(path: String): ReaderPaging? = page(path)?.paging
        fun jump(path: String, number: Int): String? {
            val paging = paging(path) ?: return null
            if (number !in 1..paging.total) return null
            return path.substringBeforeLast('/') + "/$number.html"
        }
    }

    data class ReaderPhoto(
        val file: File, val previous: String?, val next: String?,
        val onlyAuthor: Boolean = false, val all: String? = null, val author: String? = null,
    )

    enum class ReaderScreenKind { THREAD, SUBFLOOR, SEARCH, PHOTO }
    data class ReaderScreen(val kind: ReaderScreenKind, val title: String)
    data class ReaderPaging(val number: Int, val total: Int, val previous: String?, val next: String?)
    class ReaderRoute(val screen: ReaderScreen, val paging: ReaderPaging? = null, val render: (Boolean) -> String?)
    data class ReaderPage(val posts: List<Post>, val hasPortableGap: Boolean)
    data class ReaderSubfloorPage(val parent: Post, val replies: List<Post>, val hasPortableGap: Boolean)
    class ReaderSubfloors(val counts: Map<Long, Int>, val load: (Long, SubfloorOrder, Int, Int) -> ReaderSubfloorPage?)
    data class ReaderSearchHit(val post: Post, val parentId: Long?, val parentFloor: Int, val page: Int)
    data class ReaderSearchPage(val hits: List<ReaderSearchHit>, val hasMore: Boolean)

    internal data class ImageLinks(val source: String, val open: String? = null, val original: String? = null)
    internal data class ReaderNavigation(
        val window: NativeOfflineReaderOrder.Window,
        val onlyAuthor: Boolean,
        val otherScopeMode: SortMode?,
    )
    internal data class SubfloorNavigation(
        val parentId: Long, val page: Int, val totalPages: Int, val count: Int, val order: SubfloorOrder,
    )

    fun write(archive: ThreadArchive, output: OutputStream, transfer: NativeOfflineArchiveTransfer.Export? = null) {
        val assets = planAssets(archive, transfer)
        ZipOutputStream(output.buffered(BUFFER_SIZE), Charsets.UTF_8).use { zip ->
        zip.setComment(ARCHIVE_COMMENT)
        zip.putNextEntry(exportEntry("manifest.json"))
        zip.write(manifest(archive, assets).toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        zip.putNextEntry(exportEntry("index.html"))
        zip.write(exportHtml(archive, assets.imageLinks).toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        transfer?.let {
            zip.putNextEntry(exportEntry(NativeOfflineArchiveTransfer.MODEL_PATH))
            zip.write(it.model.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        zip.setLevel(Deflater.NO_COMPRESSION)
        assets.entries.forEach { (entryName, asset) ->
            zip.putNextEntry(exportEntry(entryName))
            asset.file.inputStream().buffered(BUFFER_SIZE).use { input -> input.copyTo(zip, BUFFER_SIZE) }
            zip.closeEntry()
        }
        }
    }

    private fun exportEntry(name: String): ZipEntry = ZipEntry(name)

    internal fun readerPath(mode: SortMode, onlyAuthor: Boolean, page: Int = 1): String =
        "/page/${mode.name.lowercase()}/${if (onlyAuthor) "author" else "all"}/$page.html"

    internal fun repliesPath(mode: SortMode, onlyAuthor: Boolean, page: Int = 1) =
        "${readerPath(mode, onlyAuthor, page)}#replies"

    internal fun subfloorPath(parentId: Long, order: SubfloorOrder = SubfloorOrder.EARLIEST, page: Int = 1) =
        "/replies/$parentId/${if (order == SubfloorOrder.HOT) "hot/" else ""}$page.html"

    fun searchPath(query: String): String? = query.trim().takeIf { it.isNotEmpty() && it.length <= 200 }?.let {
        "/search/${it.toByteArray(Charsets.UTF_8).toLowerHex()}/1.html"
    }

    fun readerDocument(
        metadata: ThreadMetadata,
        postHints: List<NativeOfflineTrialTargets.PostOrderHint>,
        defaultSortType: Int = NativeOfflineTrialTargets.SORT_TYPE_ASC,
        hotOrders: List<NativeOfflineTrialTargets.HotOrder> = emptyList(),
        canonical: Boolean = false,
        subfloors: ReaderSubfloors? = null,
        levelIcon: (Int) -> String? = { null },
        search: ((String, Int, Int, () -> Boolean) -> ReaderSearchPage)? = null,
        onClose: () -> Unit = {},
        loadPage: (List<Long>) -> ReaderPage?,
    ): ReaderDocument {
        val files = ConcurrentHashMap<String, File>()
        val inlineCounts = ConcurrentHashMap<Long, Int>()
        val hintsById = postHints.associateBy { it.postId }
        val chronologicalHints = hintsById.values.sortedWith(compareBy(
            { if (it.createdAt > 0) it.createdAt else Int.MAX_VALUE }, { it.postId },
        ))
        val localFloors = chronologicalHints.withIndex().associate { (index, hint) -> hint.postId to index + 1 }
        fun localPost(post: Post) = localFloors[post.postId.toLongOrNull()]?.let { post.copy(floor = it) } ?: post
        val alive = AtomicBoolean(true)
        val first = chronologicalHints.firstOrNull { it.floor == 1 }
        val gallery = NativeOfflineReaderGallery(chronologicalHints.map { it.postId }, first?.authorId, subfloors, loadPage, alive::get) { asset ->
            validateAsset(asset)
            asset.takeIf { isUsableFile(it.file) }?.let {
                val path = "/$ASSETS_PREFIX${it.relativePath}"
                synchronized(alive) {
                    if (!alive.get()) null else { files.putIfAbsent(path, it.file); path }
                }
            }
        }
        fun photoLinks(posts: List<Post>, preferFull: Boolean = false): (Asset) -> ImageLinks? {
            val image = readerImageLinks(posts, files, alive, preferFull)
            return { asset -> image(asset)?.let { it.copy(open = gallery.link(asset)) } }
        }
        val subfloorTitles = postHints.filter { it.postId in subfloors?.counts.orEmpty() }.associate {
            it.postId to Text.portableSubfloorTitle(localFloors[it.postId])
        }
        val threadTitle = metadata.forumName.takeIf(String::isNotBlank)?.let(Text::portableForum) ?: Text.PORTABLE_TITLE
        val threadScreen = ReaderScreen(ReaderScreenKind.THREAD, threadTitle)
        val order = NativeOfflineReaderOrder(
            chronologicalHints.asSequence().filter { it.postId != first?.postId }
                .map { NativeOfflineReaderOrder.Reply(it.postId, it.createdAt, it.authorId) }.toList(),
            first?.authorId, if (canonical) hotOrders.filter { it.current } else hotOrders,
            nativeOfflineTrialSortMode(defaultSortType) ?: SortMode.ASC,
        )
        val start = checkNotNull(order.window(SortMode.DEFAULT, onlyAuthor = false, pageNumber = 1))
        return ReaderDocument(readerPath(start.sortMode, false), files, gallery::photo, resolve@{ path ->
            if (!alive.get()) return@resolve null
            if (gallery.accepts(path)) {
                return@resolve ReaderRoute(ReaderScreen(ReaderScreenKind.PHOTO, gallery.title(path))) { fragment -> gallery.render(path, fragment) }
            }
            searchRoute.matchEntire(path)?.let { route ->
                if (search == null) return@resolve null
                val hex = route.groupValues[1]
                if (hex.length % 2 != 0) return@resolve null
                val query = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray().toString(Charsets.UTF_8)
                if (searchPath(query)?.substringBeforeLast('/') != path.substringBeforeLast('/')) return@resolve null
                val number = route.groupValues[2].toIntOrNull()?.takeIf { it <= Int.MAX_VALUE / 24 } ?: return@resolve null
                val screen = ReaderScreen(ReaderScreenKind.SEARCH, Text.readerSearchTitle(query))
                return@resolve ReaderRoute(screen) render@{ fragment ->
                    val found = search(query, (number - 1) * 24, 24, alive::get)
                    val next = if (found.hasMore) path.substringBeforeLast('/') + "/${number + 1}.html" else null
                    val previous = if (number > 1) path.substringBeforeLast('/') + "/${number - 1}.html" else null
                    val paging = ReaderPaging(number, number, previous, next)
                    val posts = found.hits.map { it.post }
                    val links = photoLinks(posts)
                    fun context(hit: ReaderSearchHit): String? {
                        val id = hit.parentId ?: hit.post.postId.toLongOrNull() ?: return null
                        if (hit.parentId != null && hit.page > 0) return subfloorPath(id, page = hit.page) + "#post-${hit.post.postId}"
                        if (id == first?.postId) return null
                        val floor = localFloors[id] ?: return null
                        // Reuse the displayed chronology, excluding the opener from reply pagination.
                        val precedingOpener = first?.let { localFloors.getValue(it.postId) < floor } == true
                        val replyIndex = floor - 1 - if (precedingOpener) 1 else 0
                        val page = replyIndex / NativeOfflineReaderOrder.REPLIES_PER_PAGE + 1
                        return readerPath(SortMode.ASC, false, page) + "#post-$id"
                    }
                    readerContent(screen.title, posts, fragment, paging) {
                        if (found.hits.isEmpty()) { append("<p class=\"notice\">"); appendHtml(this, Text.READER_SEARCH_EMPTY); append("</p>") }
                        found.hits.forEach { hit ->
                            context(hit)?.let { appendReaderLink(this, it, Text.readerSearchSource(
                                localFloors[hit.parentId ?: hit.post.postId.toLongOrNull()] ?: hit.parentFloor, hit.parentId != null), "search-context") }
                            renderReaderPost(if (hit.parentId == null) localPost(hit.post) else hit.post, links, first?.authorId, levelIcon, expandedReply = hit.parentId != null)
                        }
                    }
                }
            }
            subfloorRoute.matchEntire(path)?.let { route ->
                val parentId = route.groupValues[1].toLongOrNull() ?: return@resolve null
                val sort = if (route.groupValues[2].isNotEmpty()) SubfloorOrder.HOT else SubfloorOrder.EARLIEST
                val page = route.groupValues[3].toIntOrNull() ?: return@resolve null
                val storedCount = subfloors?.counts?.get(parentId)?.takeIf { it > 0 }
                val hint = hintsById[parentId] ?: return@resolve null
                val count = storedCount ?: inlineCounts[parentId] ?: 0
                val perPage = 24
                val totalPages = maxOf(1, (count - 1) / perPage + 1)
                if (count > 0 && page > totalPages) return@resolve null
                val screen = ReaderScreen(ReaderScreenKind.SUBFLOOR, subfloorTitles[parentId] ?: Text.portableSubfloorTitle(localFloors[hint.postId]))
                return@resolve ReaderRoute(screen, paging(path, page, totalPages)) render@{ fragment ->
                    val inline = if (storedCount == null) loadPage(listOf(parentId))?.posts?.singleOrNull() else null
                    val inlineReplies = inline?.subposts?.distinctBy { it.postId }
                    val actualCount = storedCount ?: inlineReplies?.size ?: return@render null
                    val actualPages = maxOf(1, (actualCount - 1) / perPage + 1)
                    if (page > actualPages) return@render null
                    synchronized(alive) { if (alive.get()) inlineCounts[parentId] = actualCount }
                    val loaded = if (storedCount != null) {
                        subfloors?.load?.invoke(parentId, sort, (page - 1) * perPage, perPage)
                    } else inline?.let { post ->
                        val chronological = inlineReplies.orEmpty().sortedWith(compareBy<Post>(
                            { if (it.createdAt > 0) it.createdAt else Long.MAX_VALUE }, { it.postId.toLongOrNull() ?: Long.MAX_VALUE }))
                        val ordered = when (sort) {
                            SubfloorOrder.HOT -> inlineReplies.orEmpty()
                            SubfloorOrder.EARLIEST -> chronological
                        }
                        ReaderSubfloorPage(post, ordered.drop((page - 1) * perPage).take(perPage), (post.subpostCount ?: 0) > actualCount)
                    }
                    if (loaded == null) return@render null
                    val parent = localPost(loaded.parent).copy(subposts = emptyList(), subpostCount = null)
                    val posts = listOf(parent) + loaded.replies
                    val links = photoLinks(posts, preferFull = true)
                    subfloorHtml(screen.title, parent, loaded.replies, links, first?.authorId,
                        loaded.hasPortableGap, SubfloorNavigation(parentId, page, actualPages, actualCount, sort), levelIcon, fragment)
                }
            }
            val route = readerRoute.matchEntire(path)?.groupValues ?: return@resolve null
            val mode = readerSortModes.getValue(route[1])
            val onlyAuthor = route[2] == "author"
            if (onlyAuthor && first?.authorId == null) return@resolve null
            val pageNumber = route[3].toIntOrNull() ?: return@resolve null
            val window = order.window(mode, onlyAuthor, pageNumber)?.takeIf { it.sortMode == mode } ?: return@resolve null
            val otherScopeMode = if (first?.authorId == null) null else order.window(mode, !onlyAuthor, 1)?.sortMode
            val navigation = ReaderNavigation(window, onlyAuthor, otherScopeMode)
            ReaderRoute(threadScreen, paging(path, window.number, window.totalPages)) render@{ fragment ->
                val ids = buildList {
                    if (first != null && !fragment) add(first.postId)
                    addAll(window.replyIds)
                }
                val page = if (ids.isEmpty()) ReaderPage(emptyList(), false) else loadPage(ids) ?: return@render null
                val posts = page.posts.associateBy { it.postId.toLong() }
                val visible = ids.map { id ->
                    val post = posts[id] ?: Post(id.toString(), null, 0, content = listOf(ContentBlock.Missing("")))
                    localPost(post)
                }
                visible.filter { it.subposts.isNotEmpty() || (it.subpostCount ?: 0) > 0 }
                    .forEach { synchronized(alive) { if (alive.get()) inlineCounts[it.postId.toLong()] = it.subposts.distinctBy { child -> child.postId }.size } }
                val links = photoLinks(visible)
                threadHtml(metadata, visible, first, links, navigation, page.hasPortableGap, subfloors?.counts.orEmpty(), levelIcon, fragment)
            }
        }, alive) { gallery.close(); files.clear(); inlineCounts.clear(); onClose() }
    }

    internal fun paging(path: String, number: Int, total: Int): ReaderPaging {
        fun route(page: Int) = path.substringBeforeLast('/') + "/$page.html"
        return ReaderPaging(number, total, if (number > 1) route(number - 1) else null, if (number < total) route(number + 1) else null)
    }

    private fun readerImageLinks(posts: List<Post>, files: ConcurrentHashMap<String, File>, alive: AtomicBoolean,
        preferFull: Boolean = false): (Asset) -> ImageLinks? =
        collectImageLinks(posts, preferFull = preferFull) { asset ->
            val path = "/$ASSETS_PREFIX${asset.relativePath}"
            val prior = files[path]
            require(prior == null || prior == asset.file || prior.canonicalFile == asset.file.canonicalFile) {
                "Multiple source files use the same reader asset path"
            }
            // File validation stays outside the close/publication lock.
            synchronized(alive) {
                if (!alive.get()) null else { files.putIfAbsent(path, asset.file); path }
            }
        }

    private fun collectImageLinks(
        posts: List<Post>,
        includeOriginal: Boolean = false,
        preferFull: Boolean = false,
        registerFile: (Asset) -> String?,
    ): (Asset) -> ImageLinks? {
        val references = IdentityHashMap<Asset, ImageLinks>()
        fun registerUsable(asset: Asset): String? = asset.takeIf { isUsableFile(it.file) }?.let(registerFile)
        forEachAsset(posts) { asset ->
            validateAsset(asset)
            val main = registerUsable(asset)
            val preview = asset.preview?.let(::registerUsable)
            val source = if (preferFull) main ?: preview else preview ?: main
            if (source != null) {
                val original = asset.original?.takeIf { includeOriginal }?.let(::registerUsable)
                references[asset] = ImageLinks(source, main ?: source, original)
            }
        }
        return references::get
    }

    private data class AssetPlan(
        val entries: LinkedHashMap<String, Asset>,
        val imageLinks: (Asset) -> ImageLinks?,
    )

    private fun planAssets(archive: ThreadArchive, transfer: NativeOfflineArchiveTransfer.Export?): AssetPlan {
        val entries = LinkedHashMap<String, Asset>()
        val imageLinks = collectImageLinks(archive.posts, includeOriginal = transfer != null) { asset ->
            val entryName = transfer?.paths?.getValue(asset.file) ?: (ASSETS_PREFIX + asset.relativePath)
            addAsset(entries, entryName, asset)
            entryName
        }
        transfer?.paths?.forEach { (file, path) -> entries.putIfAbsent(path, Asset(path, file)) }
        return AssetPlan(entries, imageLinks)
    }

    private fun addAsset(entries: MutableMap<String, Asset>, path: String, asset: Asset) {
        val prior = entries.putIfAbsent(path, asset)
        require(prior == null || path.startsWith(NativeOfflineArchiveTransfer.BLOB_PREFIX) || prior.file == asset.file || prior.file.canonicalFile == asset.file.canonicalFile) {
            "Multiple source files use the same export asset path"
        }
    }

    private fun forEachAsset(posts: List<Post>, register: (Asset) -> Unit) {
        posts.forEach { post ->
            post.author?.avatar?.let(register)
            post.content.forEach { block ->
                if (block is ContentBlock.Image) register(block.asset)
            }
            forEachAsset(post.subposts, register)
        }
    }

    private fun validateAsset(asset: Asset) {
        validateRelativePath(asset.relativePath)
        asset.preview?.let {
            require(it.preview == null) { "Only one image preview fallback is supported" }
            validateRelativePath(it.relativePath)
        }
        asset.original?.let { validateRelativePath(it.relativePath) }
    }

    private fun validateRelativePath(path: String) {
        require(path.length in 1..512 && '\u0000' !in path && '\\' !in path && ':' !in path && '?' !in path && '#' !in path) {
            "Invalid export asset path"
        }
        require(!path.startsWith('/')) { "Export asset path must be relative" }
        val segments = path.split('/')
        require(segments.all { it != "." && it != ".." && assetSegment.matches(it) }) {
            "Invalid export asset path"
        }
    }

    private fun isUsableFile(file: File): Boolean = file.isFile && file.canRead() && file.length() > 0L

    private fun manifest(archive: ThreadArchive, assets: AssetPlan): String {
        val subpostCount = archive.posts.sumOf { countPosts(it.subposts) }
        return buildString {
            append("{\"format\":")
            appendJsonString(this, FORMAT_NAME)
            append(",\"version\":").append(FORMAT_VERSION)
            append(",\"thread\":{\"threadId\":")
            appendJsonString(this, archive.metadata.threadId)
            append(",\"title\":")
            appendJsonString(this, archive.metadata.title)
            append(",\"forumName\":")
            appendJsonString(this, archive.metadata.forumName)
            append(",\"savedAt\":").append(archive.metadata.savedAt)
            append(",\"updatedAt\":").append(archive.metadata.updatedAt)
            archive.metadata.firstSaveInfo?.let { append(",\"firstSaveInfo\":").append(it.toJson()) }
            archive.metadata.lastSaveInfo?.let { append(",\"lastSaveInfo\":").append(it.toJson()) }
            append("},\"counts\":{\"posts\":").append(archive.posts.size)
            append(",\"subposts\":").append(subpostCount)
            append(",\"assets\":").append(assets.entries.size)
            append("},\"assets\":[")
            assets.entries.keys.forEachIndexed { index, path ->
                if (index > 0) append(',')
                appendJsonString(this, path)
            }
            append(']')
            val assetUrls = assets.entries.mapNotNull { (path, asset) ->
                asset.sourceUrl?.takeIf { it.isNotBlank() }?.let { path to it }
            }
            if (assetUrls.isNotEmpty()) {
                append(",\"assetUrls\":{")
                assetUrls.forEachIndexed { index, (path, url) ->
                    if (index > 0) append(',')
                    appendJsonString(this, path)
                    append(':')
                    appendJsonString(this, url)
                }
                append('}')
            }
            append('}')
        }
    }

    private fun countPosts(posts: List<Post>): Int = posts.sumOf { 1 + countPosts(it.subposts) }

    private fun appendJsonString(target: StringBuilder, value: String) {
        target.append('"')
        value.forEach { char ->
            when (char) {
                '"' -> target.append("\\\"")
                '\\' -> target.append("\\\\")
                '\b' -> target.append("\\b")
                '\u000C' -> target.append("\\f")
                '\n' -> target.append("\\n")
                '\r' -> target.append("\\r")
                '\t' -> target.append("\\t")
                '<' -> target.append("\\u003c")
                '>' -> target.append("\\u003e")
                '&' -> target.append("\\u0026")
                '\u2028' -> target.append("\\u2028")
                '\u2029' -> target.append("\\u2029")
                else -> if (char.code < 0x20) {
                    target.append("\\u").append(char.code.toString(16).padStart(4, '0'))
                } else {
                    target.append(char)
                }
            }
        }
        target.append('"')
    }
}

/** The first photo render builds one local index on the reader worker, never on a UI query. */
private class NativeOfflineReaderGallery(
    private val postIds: List<Long>,
    private val ownerId: Long?,
    private val subfloors: ReaderSubfloors?,
    private val loadPage: (List<Long>) -> ReaderPage?,
    private val active: () -> Boolean,
    private val register: (Asset) -> String?,
) {
    private data class Entry(val key: String, val source: String, val file: File, val quality: Int, val owner: Boolean,
        val position: Int = -1, val authorPosition: Int = -1)
    private data class Index(val all: List<Entry>, val author: List<Entry>, val byKey: Map<String, Entry>)
    private val registered = ConcurrentHashMap.newKeySet<String>()
    private val indexLock = Any()
    @Volatile private var index: Index? = null
    private val route = Regex("/photo/(all|author)/(.+)\\.html")

    fun link(asset: Asset): String {
        synchronized(indexLock) { if (active()) registered.add(asset.relativePath) }
        return path(asset.relativePath, false)
    }

    fun accepts(path: String): Boolean {
        val parsed = parse(path) ?: return false
        val cached = index
        return if (cached == null) !parsed.first && parsed.second in registered
        else cached.byKey[parsed.second]?.let { !parsed.first || it.owner } == true
    }

    fun title(path: String): String = selection(path)?.let { (entries, position) ->
        Text.portableImagePosition(position + 1, entries.size)
    } ?: Text.PORTABLE_OPEN_IMAGE

    fun photo(path: String): ReaderPhoto? {
        val (entries, position) = selection(path) ?: return null
        val entry = entries[position]
        val onlyAuthor = parse(path)?.first == true
        return ReaderPhoto(entry.file,
            entries.getOrNull(position - 1)?.let { path(it.key, onlyAuthor) },
            entries.getOrNull(position + 1)?.let { path(it.key, onlyAuthor) },
            onlyAuthor, path(entry.key, false),
            (if (entry.owner) entry else index?.author?.firstOrNull())?.let { path(it.key, true) })
    }

    fun render(path: String, fragment: Boolean): String? {
        if (!active()) return null
        if (index == null && !buildIndex()) return null
        val (entries, position) = selection(path) ?: return null
        val author = parse(path)?.first == true
        val first = (position - 2).coerceAtLeast(0)
        val panes = (first..(position + 2).coerceAtMost(entries.lastIndex)).map { offset ->
            entries[offset].let { NativeOfflineThreadHtml.PhotoPane(it.source, path(it.key, author)) }
        }
        return NativeOfflineThreadHtml.photoHtml(title(path), panes, position - first, fragment)
    }

    private fun buildIndex(): Boolean {
        val entries = LinkedHashMap<String, Entry>()
        fun gather(posts: List<Post>) {
            posts.forEach { post ->
                post.content.filterIsInstance<ContentBlock.Image>().forEach { block ->
                    val asset = block.asset
                    val selected = sequenceOf(3 to asset.original, 2 to asset, 1 to asset.preview)
                        .firstNotNullOfOrNull { (quality, candidate) -> candidate?.let {
                            register(it)?.let { source -> Entry(asset.relativePath, source, candidate.file, quality, false) }
                        } }
                    if (selected != null) {
                        val previous = entries[asset.relativePath]
                        val best = if (previous != null && previous.quality > selected.quality) previous else selected
                        entries[asset.relativePath] = best.copy(owner =
                            previous?.owner == true || ownerId != null && post.authorId == ownerId)
                    }
                }
                gather(post.subposts)
            }
        }
        for (ids in postIds.chunked(24)) {
            if (!active()) return false
            val page = loadPage(ids) ?: return false
            if (!active()) return false
            val posts = page.posts.associateBy { it.postId.toLongOrNull() }
            gather(ids.mapNotNull(posts::get))
        }
        for ((parent, count) in subfloors?.counts.orEmpty()) {
            var offset = 0
            while (offset < count) {
                if (!active()) return false
                val page = subfloors?.load?.invoke(parent, SubfloorOrder.EARLIEST, offset, 24) ?: return false
                if (!active()) return false
                gather(page.replies)
                offset += 24
            }
        }
        if (!active()) return false
        var authorPosition = 0
        val all = entries.values.mapIndexed { position, entry ->
            entry.copy(position = position, authorPosition = if (entry.owner) authorPosition++ else -1)
        }
        val built = Index(all, all.filter { it.owner }, all.associateBy { it.key })
        synchronized(indexLock) {
            if (!active()) return false
            index = built
        }
        return true
    }

    private fun selection(path: String): Pair<List<Entry>, Int>? {
        val (author, key) = parse(path) ?: return null
        val cached = index ?: return null
        val entry = cached.byKey[key] ?: return null
        val entries = if (author) cached.author else cached.all
        val position = if (author) entry.authorPosition else entry.position
        return position.takeIf { it >= 0 }?.let { entries to it }
    }

    private fun parse(path: String): Pair<Boolean, String>? = route.matchEntire(path)?.let {
        (it.groupValues[1] == "author") to it.groupValues[2]
    }
    private fun path(key: String, author: Boolean) = "/photo/${if (author) "author" else "all"}/$key.html"
    fun close() = synchronized(indexLock) { index = null; registered.clear() }
}

internal class NativeOfflineReaderOrder(
    replies: List<Reply>,
    firstAuthorId: Long?,
    hotOrders: List<HotOrder>,
    private val defaultMode: SortMode,
) {
    data class Reply(val id: Long, val time: Int, val authorId: Long?)

    data class Window(
        val replyIds: List<Long>,
        val sortMode: SortMode,
        val hasHot: Boolean,
        val totalReplies: Int,
        val number: Int,
        val totalPages: Int,
    )

    private val all = Scope(replies, hotOrders.filterNot { it.onlyAuthor })
    private val author = Scope(replies.filter { firstAuthorId != null && it.authorId == firstAuthorId }, hotOrders.filter { it.onlyAuthor })

    fun window(sortMode: SortMode, onlyAuthor: Boolean, pageNumber: Int): Window? {
        val scope = if (onlyAuthor || sortMode == SortMode.LZ_ONLY) author else all
        val hasHot = scope.ranked.isNotEmpty()
        val requested = when (sortMode) {
            SortMode.DEFAULT -> defaultMode
            SortMode.LZ_ONLY -> SortMode.ASC
            else -> sortMode
        }
        val mode = if (requested == SortMode.HOT && !hasHot) SortMode.ASC else requested
        val ordered = when (mode) {
            SortMode.HOT -> scope.hot
            SortMode.DESC -> scope.descending
            else -> scope.ascending
        }
        val totalPages = if (ordered.isEmpty()) 1 else (ordered.size - 1) / REPLIES_PER_PAGE + 1
        if (pageNumber !in 1..totalPages) return null
        val from = (pageNumber - 1) * REPLIES_PER_PAGE
        val end = from + minOf(REPLIES_PER_PAGE, ordered.size - from)
        return Window(ordered.subList(from, end), mode, hasHot, ordered.size, pageNumber, totalPages)
    }

    private class Scope(replies: List<Reply>, hotOrders: List<HotOrder>) {
        val ascending = replies.distinctBy(Reply::id).sortedWith(
            compareBy<Reply> { it.time.withUnknownLast() }.thenBy(Reply::id),
        ).map(Reply::id)
        val descending = ascending.asReversed()
        val ranked: List<Long> = if (hotOrders.isEmpty()) emptyList() else {
            val byId = replies.associateBy(Reply::id)
            hotOrders.asSequence().filter { it.current && it.page > 0 && it.position > 0 && it.postId in byId }
                .sortedWith(compareBy({ it.page }, { it.position },
                    { byId.getValue(it.postId).time.withUnknownLast() }, HotOrder::postId))
                .map(HotOrder::postId).distinct().toList()
        }
        val hot: List<Long> = ranked.toHashSet().let { rankedIds -> ranked + ascending.filterNot(rankedIds::contains) }
    }

    companion object {
        const val REPLIES_PER_PAGE = 24
        private fun Int.withUnknownLast() = if (this > 0) this else Int.MAX_VALUE
    }
}
