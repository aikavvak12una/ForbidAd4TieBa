package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialAuthorDetails
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLink
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialTargets.SortMode
import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchiveDb.SubfloorOrder
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as Text
import java.time.Instant
import java.time.Year
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.LinkedHashMap
import org.json.JSONObject
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.ThreadArchive
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.ThreadMetadata
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.Post
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.Asset
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.ContentBlock
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.ReaderPaging
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.ImageLinks
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.ReaderNavigation
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.SubfloorNavigation
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.readerPath
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.repliesPath
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.subfloorPath
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.paging

/** Renders the shared portable values without reading storage or writing ZIP entries. */
internal object NativeOfflineThreadHtml {
    private val shortReaderDate = DateTimeFormatter.ofPattern("MM-dd")

    internal fun readerContent(
        title: String, posts: List<Post>, fragment: Boolean, paging: ReaderPaging,
        endLabel: String = Text.READER_END,
        header: StringBuilder.() -> Unit = {}, body: StringBuilder.() -> Unit,
    ): String {
        val rows = buildString { body() }
        if (fragment) return JSONObject().put("html", "<style>${emoticonStyles(posts)}</style>$rows").put("page", paging.number)
            .put("previous", paging.previous ?: JSONObject.NULL).put("next", paging.next ?: JSONObject.NULL).toString()
        return pageHtml(title, readerStyle, posts, allowLevelIcons = true, script = "/reader.js") {
            append("<main>"); header()
            append("<div id=\"reader-stream\" data-page=\"").append(paging.number)
            append("\" data-previous=\""); appendHtml(this, paging.previous.orEmpty())
            append("\" data-next=\""); appendHtml(this, paging.next.orEmpty())
            append("\" data-error=\""); appendHtml(this, Text.READER_LOAD_FAILED)
            append("\" data-end=\""); appendHtml(this, endLabel)
            append("\"><div id=\"reader-before\"></div><div class=\"reader-batch\" data-page=\"")
                .append(paging.number).append("\">").append(rows)
            append("</div><div id=\"reader-after\"></div></div><button id=\"reader-status\" type=\"button\"></button></main>")
        }
    }

    internal data class PhotoPane(val source: String, val path: String)

    internal fun photoHtml(position: String, panes: List<PhotoPane>, current: Int, fragment: Boolean = false): String {
        if (fragment) return JSONObject().put("current", current).put("panes", org.json.JSONArray().apply {
            panes.forEach { put(JSONObject().put("source", it.source).put("path", it.path)) }
        }).toString()
        return pageHtml(position, photoStyle, script = "/photos.js") {
            append("<main id=\"photos\" data-current=\"").append(current).append("\">")
            panes.forEach { pane ->
                append("<div class=\"photo\" data-path=\""); appendHtml(this, pane.path)
                append("\"><img src=\""); appendHtml(this, pane.source)
                append("\" alt=\"\" draggable=\"false\"></div>")
            }
            append("</main>")
        }
    }

    private fun pageHtml(
        title: String,
        style: String,
        posts: List<Post> = emptyList(),
        allowLevelIcons: Boolean = false,
        script: String? = null,
        body: StringBuilder.() -> Unit,
    ): String = buildString {
        val faces = emoticonStyles(posts)
        append("<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">")
        append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src 'self'")
        if (faces.isNotEmpty() || allowLevelIcons) append(" data:")
        append("; style-src 'unsafe-inline'")
        if (script != null) append("; script-src 'self'; connect-src 'self'")
        append("\">")
        append("<meta name=\"referrer\" content=\"no-referrer\"><title>")
        appendHtml(this, title)
        append("</title><style>").append(style).append(faces)
        append("</style></head><body>")
        body()
        if (script != null) append("<script src=\"").append(script).append("\" defer></script>")
        append("</body></html>")
    }

    private fun emoticonStyles(posts: List<Post>): String = buildString {
        val faces = LinkedHashMap<String, String>()
        fun collectFaces(rows: List<Post>) {
            rows.forEach { row ->
                row.content.filterIsInstance<ContentBlock.Emoticon>().forEach { face ->
                    faces.putIfAbsent(face.name, face.pngBase64)
                }
                collectFaces(row.subposts)
            }
        }
        collectFaces(posts)
        if (faces.isNotEmpty()) {
            append(".emoticon{display:inline-block;width:var(--face-size,1.4em);height:var(--face-size,1.4em);vertical-align:-.28em;background-size:contain;background-repeat:no-repeat}")
            faces.forEach { (name, png) ->
                append(".emoticon.").append(name).append("{background-image:url(data:image/png;base64,")
                    .append(png).append(")}")
            }
        }
    }

    private val exportStyle = """
        body{font:16px sans-serif;line-height:1.6;max-width:54rem;margin:0 auto;padding:1rem;color:#222}
        header,.post{border-bottom:1px solid #ddd;padding:1rem 0}.author{display:flex;align-items:center;gap:.6rem;font-weight:600}
        .avatar{width:2rem;height:2rem;border-radius:50%;object-fit:cover}.text{white-space:pre-wrap;overflow-wrap:anywhere}
        img.content-image{max-width:100%;height:auto}.subposts{margin:1rem 0 0 1.5rem;padding-left:1rem;border-left:2px solid #ddd}
        .meta,.missing-image{color:#666;font-size:.9rem}
        .forum-level-text,.agree-count{font-size:.75rem;color:#555;margin-inline-start:.3rem}
    """.trimIndent()

    private val readerStyle = """
        :root{color-scheme:light dark;--surface:#fff;--text:#141414;--comment:#000;--heading:#000311;--name:#848691;--muted:#a3a2a8;--divider:#f7f7fa;--preview:#f5f6fa;--link:#2a438c;--face-size:1.28em}
        @media(prefers-color-scheme:dark){:root{--surface:#191919;--text:#eee;--comment:#eee;--heading:#eee;--name:#adafba;--muted:#93959e;--divider:#24262c;--preview:#282a31;--link:#9aafff}}
        *{box-sizing:border-box;-webkit-tap-highlight-color:transparent}body{margin:0;background:var(--surface);color:var(--text);font:.875rem/1.57 Roboto,sans-serif}
        main{max-width:54rem;margin:auto}a{color:var(--link);text-decoration:none}
        h1{margin:0 0 .375rem;font-size:1.25rem;line-height:1.525;overflow-wrap:anywhere}
        .post{padding:.75rem .75rem .375rem;display:grid;grid-template-columns:2rem minmax(0,1fr);column-gap:.6875rem}
        .post>div{min-width:0}.opener{display:block;padding:1.125rem .75rem .5rem}
        .opener>.byline{display:flex;gap:.5rem;align-items:center;margin-bottom:1.0625rem}
        .author{color:var(--name);line-height:1.35;overflow-wrap:anywhere}
        .opener .author{color:var(--heading)}.opener .meta{margin-top:.1875rem;line-height:1.5}
        .post:not(.opener)>div>.author-line{margin:.25rem 0 .6875rem}
        .author-line{display:flex;align-items:center;gap:.5rem}.author-line .author{min-width:0;flex:1;display:flex;align-items:center;flex-wrap:wrap;gap:.25rem}
        .author-name{min-width:0;overflow-wrap:anywhere}
        .avatar{display:block;width:2rem;height:2rem;border-radius:50%;object-fit:cover;background:var(--preview);flex:none}
        .opener .avatar{width:2.5rem;height:2.5rem}
        .avatar-link{display:block;width:fit-content;align-self:start;flex:none;border-radius:50%}
        .owner{display:inline-flex;align-items:center;justify-content:center;vertical-align:middle;color:var(--link);border:1px solid color-mix(in srgb,var(--link) 30%,transparent);border-radius:.2rem;padding:.0625rem .18rem;font-size:.625rem;line-height:1;white-space:nowrap;flex:none}
        .forum-level{display:inline-block;height:.875rem;width:auto;vertical-align:middle;flex:none}
        .forum-level-text{color:var(--link);font-size:.6875rem;line-height:1;white-space:nowrap}
        .agree-count{display:inline-flex;align-items:center;gap:.1875rem;white-space:nowrap;color:var(--name);font-size:.75rem;line-height:1.575}
        .agree-count svg{width:1rem;height:1rem}.opener-agree{display:flex;justify-content:flex-end;margin:.125rem .75rem .25rem 0}
        .meta{display:flex;flex-wrap:wrap;gap:0 .25rem;margin-top:.375rem;color:var(--muted);font-size:.75rem;line-height:1.3333}
        .missing-image,.notice{color:var(--name);font-size:.75rem}.missing-image{display:inline-block;min-height:1rem;min-width:1rem}
        .text{margin:0;white-space:pre-wrap;overflow-wrap:anywhere}.text+.text{margin-top:.25rem}
        .content{display:flow-root}.post:not(.opener)>div>.content{color:var(--comment)}
        .post:not(.opener)>div>.content>.text{line-height:1.5rem;margin-block:-.0625rem}
        .preview-reply>.content>.text{line-height:1.5rem;margin:0}
        .post:not(.opener)>div>.content>.text+.text,.preview-reply>.content>.text+.text{margin-top:.25rem}
        .content a{display:inline-block;max-width:100%}.content .image-link{display:block;width:fit-content}
        .content .rich-link{display:inline}
        .content-image{display:block;max-width:100%;height:auto;aspect-ratio:var(--image-ratio,auto);object-fit:cover;object-position:left top;margin:0 0 .75rem;border-radius:.5rem}
        .content-image[data-meme="true"]{object-fit:contain;object-position:center}
        .preview-reply>.content>.image-link{display:inline-block;width:var(--reader-thumbnail,80px);max-width:calc((100% - .75rem)/3);margin-inline-end:.25rem;vertical-align:top}
        .preview-reply>.content>.image-link>.content-image{width:100%;height:auto;aspect-ratio:1;object-fit:cover;object-position:center;margin-block:.25rem}
        .replies-divider{height:.375rem;background:var(--divider)}
        #replies{position:sticky;top:0;z-index:2;background:var(--surface)}
        .reply-heading{display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;column-gap:.5rem;padding:0 .75rem;background:var(--surface)}
        .thread-heading{padding-top:.375rem}
        .tabs{display:flex;flex-wrap:wrap;gap:0 1.5625rem}.tabs>*{padding:.625rem 0;color:var(--name);white-space:nowrap}
        .reply-heading [aria-current]{color:var(--text);font-weight:600}
        .sort{display:flex;align-items:center;border-radius:2rem;background:var(--preview);padding:2px;white-space:nowrap;font-size:.75rem}
        .sort>*{padding:.25rem .5rem;color:var(--name);line-height:1.2}
        .sort [aria-current]{border-radius:2rem;background:var(--surface)}
        .notice{padding:0 .75rem;margin:.25rem 0}
        .reply-count{margin:0;font-size:.8125rem;font-weight:600;padding:.75rem 0}
        .subposts{margin-top:.5625rem;padding:.5rem .625rem;background:var(--preview);border-radius:.5rem;color:var(--heading)}
        .preview-name{color:var(--name)}.preview-name+.owner{margin-inline-start:.25rem}.preview-reply+.preview-reply{margin-top:.25rem}.preview-reply .subposts{padding-block:0}
        .subfloor-link{display:block;font-size:.8125rem;line-height:1.5rem}.preview-reply+.subfloor-link{margin-top:.25rem}
        #reader-status{display:block;width:100%;border:0;background:var(--surface);color:var(--name);padding:1rem;font:inherit}
        .search-context{display:block;padding:.625rem .75rem 0;font-size:.75rem}.post{scroll-margin-top:3rem}
        .reader-batch{display:flow-root}.emoticon{display:inline-block;width:var(--face-size,1.4em);height:var(--face-size,1.4em);vertical-align:-.28em;background-size:contain;background-repeat:no-repeat}
    """.trimIndent()

    private val photoStyle = """
        :root{color-scheme:dark}html,body{margin:0;overflow:hidden;background:#000;color:#eee;font:16px sans-serif}
        #photos{display:flex;width:100vw;height:100vh;overflow-x:auto;overflow-y:hidden;scroll-snap-type:x mandatory;overscroll-behavior-x:contain;scrollbar-width:none;visibility:hidden}
        #photos::-webkit-scrollbar{display:none}#photos.zoomed{overflow-x:hidden;scroll-snap-type:none;overscroll-behavior:auto}
        #photos.rebasing{scroll-snap-type:none}
        .photo{flex:0 0 100%;height:100%;display:flex;align-items:center;justify-content:center;scroll-snap-align:start;scroll-snap-stop:always}
        img{display:block;max-width:100%;max-height:100%;object-fit:contain;width:auto;height:auto;user-select:none;-webkit-user-drag:none}
    """.trimIndent()

    internal fun exportHtml(archive: ThreadArchive, image: (Asset) -> ImageLinks?): String = pageHtml(archive.metadata.title, exportStyle, archive.posts) {
        append("<header><h1>")
        appendHtml(this, Text.savedThreadTitle(archive.metadata.title, archive.metadata.threadId))
        append("</h1><p>")
        appendHtml(this, archive.metadata.forumName)
        append(" · ID ")
        appendHtml(this, archive.metadata.threadId)
        append("</p></header><main>")
        archive.posts.forEachIndexed { index, post -> renderExportPost(this, post, index.toString(), image) }
        append("</main>")
    }

    internal fun threadHtml(
        metadata: ThreadMetadata,
        posts: List<Post>,
        first: NativeOfflineTrialTargets.PostOrderHint?,
        image: (Asset) -> ImageLinks?,
        navigation: ReaderNavigation,
        hasPortableGap: Boolean,
        subfloorCounts: Map<Long, Int>,
        levelIcon: (Int) -> String?,
        fragment: Boolean,
    ): String {
        val title = Text.savedThreadTitle(metadata.title, metadata.threadId)
        val window = navigation.window
        fun storedReplies(post: Post) = subfloorCounts[post.postId.toLongOrNull()] ?: 0
        val opener = posts.firstOrNull()?.takeIf { it.postId.toLongOrNull() == first?.postId }
        return readerContent(title, posts, fragment, paging(readerPath(window.sortMode, navigation.onlyAuthor, window.number), window.number, window.totalPages),
            endLabel = Text.readerEnd(window.totalReplies), header = {
            if (opener != null) {
                renderReaderPost(opener, image, first?.authorId, levelIcon, storedReplies(opener), title)
            } else if (window.number == 1) {
                append("<header class=\"opener\"><h1>")
                appendHtml(this, title)
                append("</h1></header>")
            }
            append("<div class=\"replies-divider\" aria-hidden=\"true\"></div><header id=\"replies\">")
            appendReaderChoices(this, navigation)
            append("</header>")
        }) {
            if (hasPortableGap) appendPortableNotice()
            posts.drop(if (opener != null) 1 else 0).forEach { post ->
                renderReaderPost(post, image, first?.authorId, levelIcon, storedReplies(post))
            }
        }
    }

    internal fun subfloorHtml(
        title: String,
        parent: Post,
        replies: List<Post>,
        image: (Asset) -> ImageLinks?,
        ownerId: Long?,
        hasPortableGap: Boolean,
        navigation: SubfloorNavigation,
        levelIcon: (Int) -> String?,
        fragment: Boolean,
    ): String = readerContent(title, listOf(parent) + replies, fragment,
        paging(subfloorPath(navigation.parentId, navigation.order, navigation.page), navigation.page, navigation.totalPages),
        endLabel = Text.readerEnd(navigation.count), header = {
        renderReaderPost(parent, image, ownerId, levelIcon)
        append("<div class=\"replies-divider\" aria-hidden=\"true\"></div><header id=\"replies\" class=\"reply-heading\"><h1 class=\"reply-count\">")
        appendHtml(this, Text.portableSubfloorCount(navigation.count))
        append("</h1>")
        appendSortChoices {
            sortChoice(navigation.order == SubfloorOrder.HOT, subfloorPath(navigation.parentId, SubfloorOrder.HOT) + "#replies", Text.NATIVE_SORT_HOT)
            sortChoice(navigation.order == SubfloorOrder.EARLIEST, subfloorPath(navigation.parentId) + "#replies", Text.SUBFLOOR_SORT_EARLIEST)
        }
        append("</header>")
    }) {
        if (hasPortableGap) appendPortableNotice()
        replies.forEach { renderReaderPost(it, image, ownerId, levelIcon, expandedReply = true) }
    }

    private fun StringBuilder.appendPortableNotice() {
        append("<p class=\"notice\" role=\"note\">")
        appendHtml(this, Text.PORTABLE_PARTIAL_NOTICE)
        append("</p>")
    }

    internal fun StringBuilder.renderReaderPost(
        post: Post,
        image: (Asset) -> ImageLinks?,
        ownerId: Long?,
        levelIcon: (Int) -> String?,
        storedReplies: Int = 0,
        title: String? = null,
        expandedReply: Boolean = false,
        subfloorOrder: SubfloorOrder = SubfloorOrder.HOT,
    ) {
        val avatar = post.author?.avatar?.let(image)
        val profilePath = profilePath(post.authorId)
        val count = post.agreeCount?.takeIf { it > 0L }
        append("<article id=\"post-"); appendHtml(this, post.postId)
        append(if (title == null) "\" class=\"post\">" else "\" class=\"post opener\"><div class=\"byline\">")
        if (profilePath != null) {
            append("<a class=\"avatar-link\" href=\"").append(profilePath).append("\" aria-label=\"")
            appendHtml(this, Text.portableOpenProfile(post.author?.nickname))
            append("\">")
        }
        if (avatar == null) append("<span class=\"avatar\" aria-hidden=\"true\"></span>") else appendAvatar(this, avatar)
        if (profilePath != null) append("</a>")
        append("<div>")
        val author = post.author
        if (author != null && (author.nickname.isNotBlank() || author.details.forumLevel != null) || count != null && title == null) {
            append("<div class=\"author-line\">")
            append("<div class=\"author\">")
            append("<span class=\"author-name\">")
            appendHtml(this, author?.nickname.orEmpty())
            append("</span>")
            if (title == null) appendThreadAuthor(post.authorId, ownerId)
            author?.let { appendForumLevel(it.details, levelIcon) }
            append("</div>")
            if (title == null) count?.let { appendAgreeCount(it) }
            append("</div>")
        }
        if (title != null) {
            appendReaderMetadata(post, showFloor = false)
            append("</div></div><div><h1>")
            appendHtml(this, title)
            append("</h1>")
        }
        val firstText = post.content.firstOrNull() as? ContentBlock.Text
        val content = when {
            title != null && firstText?.value?.trim() == title -> post.content.drop(1)
            expandedReply && firstText?.link == null && firstText?.value?.trim() in setOf(":", "：") -> post.content.drop(1)
            else -> post.content
        }
        renderContent(this, content, image, inReader = true)
        if (title == null) appendReaderMetadata(post, showFloor = true) else if (count != null) {
            append("<div class=\"opener-agree\">")
            appendAgreeCount(count)
            append("</div>")
        }
        if (storedReplies > 0 || post.subposts.isNotEmpty() || (post.subpostCount ?: 0) > 0) appendReaderSubposts(post, image, ownerId, storedReplies, subfloorOrder)
        append("</div></article>")
    }

    private fun StringBuilder.appendReaderMetadata(post: Post, showFloor: Boolean) {
        val floor = post.floor?.takeIf { showFloor && it > 0 }
        val date = post.createdAt.takeIf { it > 0 }?.let { Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).toLocalDate() }
        val details = post.author?.details
        val location = details?.location
        val staff = details?.let(::staffLabel)
        if (floor == null && date == null && location == null && staff == null) return
        append("<div class=\"meta\">")
        floor?.let {
            append("<span>")
            appendHtml(this, Text.portableFloor(it))
            append("</span>")
        }
        date?.let {
            append("<time datetime=\"").append(it).append("\">")
            append(if (it.year == Year.now().value) it.format(shortReaderDate) else it.toString())
            append("</time>")
        }
        staff?.let {
            append("<span>")
            appendHtml(this, it)
            append("</span>")
        }
        location?.let {
            append("<span aria-label=\"")
            appendHtml(this, Text.portableLocation(it))
            append("\">")
            appendHtml(this, it)
            append("</span>")
        }
        append("</div>")
    }

    private fun StringBuilder.appendAgreeCount(count: Long) {
        append("<span class=\"agree-count\" role=\"img\" aria-label=\"")
        appendHtml(this, Text.portableAgreeCount(count))
        append("\"><span aria-hidden=\"true\">").append(count).append("</span>")
        append("<svg aria-hidden=\"true\" focusable=\"false\" viewBox=\"0 0 24 24\" width=\"16\" height=\"16\" fill=\"none\" stroke=\"currentColor\" stroke-width=\"1.5\" stroke-linecap=\"round\" stroke-linejoin=\"round\">")
        append("<path d=\"M7 10v11H3V10zm0 10 2 1h9a2 2 0 0 0 2-1.6l1.7-7A2 2 0 0 0 19.8 10H15l.7-4.2a2.8 2.8 0 0 0-2.2-3.3L12 2l-1 5-4 4\"/></svg></span>")
    }

    private fun staffLabel(details: NativeOfflineTrialAuthorDetails): String? = details.staffDescription ?: when (details.staffRole) {
        "manager" -> Text.PORTABLE_FORUM_MANAGER
        null -> null
        else -> Text.PORTABLE_FORUM_STAFF
    }

    private fun StringBuilder.appendForumLevel(details: NativeOfflineTrialAuthorDetails, levelIcon: (Int) -> String?) {
        val label = Text.portableForumLevel(details.forumLevel, details.forumLevelName) ?: return
        val png = details.forumLevel?.let(levelIcon)
        if (png == null) {
            append("<span class=\"forum-level-text\">")
            appendHtml(this, label)
            append("</span>")
        } else {
            append("<img class=\"forum-level\" src=\"data:image/png;base64,").append(png).append("\" alt=\"")
            appendHtml(this, label)
            append("\">")
        }
    }

    private fun StringBuilder.appendThreadAuthor(authorId: Long?, ownerId: Long?) {
        if (authorId == null || authorId != ownerId) return
        append("<span class=\"owner\">")
        appendHtml(this, Text.PORTABLE_THREAD_AUTHOR)
        append("</span>")
    }

    private fun StringBuilder.appendReaderSubposts(post: Post, image: (Asset) -> ImageLinks?, ownerId: Long?, storedReplies: Int = 0,
        order: SubfloorOrder = SubfloorOrder.HOT) {
        append("<div class=\"subposts\">")
        val previews = post.subposts.distinctBy { it.postId }
        previews.forEach { renderReaderPreview(it, image, ownerId) }
        val count = maxOf(storedReplies, previews.size, post.subpostCount ?: 0)
        if (count > previews.size) post.postId.toLongOrNull()?.let { parentId ->
            appendReaderLink(this, subfloorPath(parentId, order), Text.portableOpenSubfloor(count), "subfloor-link")
        }
        append("</div>")
    }

    private fun StringBuilder.renderReaderPreview(post: Post, image: (Asset) -> ImageLinks?, ownerId: Long?) {
        val blocks = post.content
        val first = (blocks.firstOrNull() as? ContentBlock.Text)?.value.orEmpty()
        fun startsWithColon(text: String) = text.trimStart().firstOrNull().let { it == ':' || it == '：' }
        val afterName = 2
        val addressee = (blocks.getOrNull(1) as? ContentBlock.Text)?.takeIf {
            first.trim() == Text.PORTABLE_REPLY_TO && startsWithColon((blocks.getOrNull(afterName) as? ContentBlock.Text)?.value.orEmpty())
        }
        val name = post.author?.nickname?.takeIf(String::isNotBlank)
        append("<div class=\"preview-reply\">")
        val lead: (StringBuilder.() -> Unit)? = if (name == null && addressee == null) null else {
            {
                name?.let {
                    appendPreviewName(it, profilePath(post.authorId))
                    appendThreadAuthor(post.authorId, ownerId)
                }
                if (addressee != null) {
                    appendHtml(this, first)
                    appendPreviewName(addressee.value, addressee.link?.let(NativeOfflineReaderLink::path))
                } else if (!startsWithColon(first)) {
                    appendHtml(this, Text.PORTABLE_REPLY_SEPARATOR)
                }
            }
        }
        renderContent(this, if (addressee == null) blocks else blocks.drop(afterName), image, inReader = true, lead = lead)
        if (post.subposts.isNotEmpty()) appendReaderSubposts(post, image, ownerId)
        append("</div>")
    }

    private fun StringBuilder.appendPreviewName(name: String, path: String?) {
        if (path != null) {
            appendReaderLink(this, path, name, "rich-link preview-name")
            return
        }
        append("<span class=\"preview-name\">")
        appendHtml(this, name)
        append("</span>")
    }

    private fun profilePath(id: Long?): String? =
        id?.takeIf { it > 0 }?.let { NativeOfflineReaderLink.path(NativeOfflineTrialLink.User(it)) }

    private fun appendReaderChoices(target: StringBuilder, navigation: ReaderNavigation) {
        val window = navigation.window
        target.append("<header class=\"reply-heading thread-heading\"><nav class=\"tabs\">")
        val otherMode = navigation.otherScopeMode ?: window.sortMode
        target.sortChoice(!navigation.onlyAuthor, repliesPath(otherMode, false), Text.PORTABLE_ALL_REPLIES)
        if (navigation.otherScopeMode != null) target.sortChoice(navigation.onlyAuthor, repliesPath(otherMode, true), Text.SORT_LZ_ONLY)
        target.append("</nav>")
        target.appendSortChoices {
            if (window.hasHot) sortChoice(window.sortMode == SortMode.HOT, repliesPath(SortMode.HOT, navigation.onlyAuthor), Text.NATIVE_SORT_HOT)
            sortChoice(window.sortMode == SortMode.ASC, repliesPath(SortMode.ASC, navigation.onlyAuthor), Text.NATIVE_SORT_ASC)
            sortChoice(window.sortMode == SortMode.DESC, repliesPath(SortMode.DESC, navigation.onlyAuthor), Text.NATIVE_SORT_DESC)
        }
        target.append("</header>")
    }

    private fun StringBuilder.appendSortChoices(choices: StringBuilder.() -> Unit) {
        append("<nav class=\"sort\" aria-label=\"")
        appendHtml(this, Text.PORTABLE_SORT)
        append("\">")
        choices()
        append("</nav>")
    }

    private fun StringBuilder.sortChoice(active: Boolean, path: String, label: String) {
        if (active) {
            append("<strong aria-current=\"true\">")
            appendHtml(this, label)
            append("</strong>")
        } else {
            appendReaderLink(this, path, label)
        }
    }

    internal fun appendReaderLink(target: StringBuilder, path: String, label: String, cssClass: String? = null) {
        target.append("<a href=\"")
        appendHtml(target, path)
        target.append('"')
        cssClass?.let { target.append(" class=\"").append(it).append('"') }
        target.append('>')
        appendHtml(target, label)
        target.append("</a>")
    }

    private fun renderExportPost(
        target: StringBuilder,
        post: Post,
        index: String,
        image: (Asset) -> ImageLinks?,
    ) {
        target.append("<article class=\"post\" id=\"post-").append(index).append("\"><div class=\"meta\">")
        post.floor?.takeIf { it > 0 }?.let { floor ->
            appendHtml(target, Text.exportFloor(floor))
            target.append(" · ")
        }
        appendHtml(target, post.postId)
        post.agreeCount?.takeIf { it > 0L }?.let { target.appendAgreeCount(it) }
        target.append("</div>")
        post.author?.let { author ->
            target.append("<div class=\"author\">")
            author.avatar?.let(image)?.let { appendAvatar(target, it) }
            target.append("<span>")
            appendHtml(target, author.nickname)
            target.append("</span>")
            if (author.details.badges.any { it.type == "thread_author" }) {
                target.append("<span>")
                appendHtml(target, Text.PORTABLE_THREAD_AUTHOR)
                target.append("</span>")
            }
            target.appendForumLevel(author.details) { null }
            staffLabel(author.details)?.let {
                target.append("<span class=\"meta\">")
                appendHtml(target, it)
                target.append("</span>")
            }
            author.details.location?.let {
                target.append("<span class=\"meta\">")
                appendHtml(target, Text.portableLocation(it))
                target.append("</span>")
            }
            target.append("</div>")
        }
        renderContent(target, post.content, image)
        if (post.subposts.isNotEmpty()) {
            target.append("<section class=\"subposts\"><h3>")
            appendHtml(target, Text.EXPORT_SUBPOSTS)
            target.append("</h3>")
            post.subposts.forEachIndexed { childIndex, subpost -> renderExportPost(target, subpost, "$index-$childIndex", image) }
            target.append("</section>")
        }
        target.append("</article>")
    }

    private fun appendAvatar(target: StringBuilder, image: ImageLinks) {
        target.append("<img class=\"avatar\" src=\"")
        appendHtml(target, image.source)
        target.append("\" alt=\"\">")
    }

    private fun appendEmoticon(target: StringBuilder, block: ContentBlock.Emoticon) {
        target.append("<span class=\"emoticon ").append(block.name).append("\" role=\"img\" aria-label=\"")
        appendHtml(target, Text.PORTABLE_EMOTICON)
        target.append("\"></span>")
    }

    private fun appendRichText(target: StringBuilder, block: ContentBlock.Text, inReader: Boolean) {
        val path = if (inReader) block.link?.let(NativeOfflineReaderLink::path)
            else (block.link as? NativeOfflineTrialLink.Web)?.uri?.toASCIIString()
        if (path == null) appendHtml(target, block.value)
        else appendReaderLink(target, path, block.value, "rich-link")
    }

    private fun renderContent(
        target: StringBuilder,
        blocks: List<ContentBlock>,
        image: (Asset) -> ImageLinks?,
        inReader: Boolean = false,
        lead: (StringBuilder.() -> Unit)? = null,
    ) {
        target.append("<div class=\"content\">")
        var paragraphOpen = false
        fun openParagraph() {
            if (!paragraphOpen) target.append("<p class=\"text\">")
            paragraphOpen = true
        }
        fun closeParagraph() {
            if (paragraphOpen) target.append("</p>")
            paragraphOpen = false
        }
        if (lead != null) {
            openParagraph()
            target.lead()
        }
        blocks.forEachIndexed { index, block ->
            when (block) {
                is ContentBlock.Text -> {
                    val startsParagraph = if (inReader) {
                        index > 0 && block.link == null && blocks.getOrNull(index + 1) is ContentBlock.Missing
                    } else {
                        block.link == null && blocks.getOrNull(index - 1) !is ContentBlock.Emoticon &&
                            (blocks.getOrNull(index - 1) as? ContentBlock.Text)?.link == null
                    }
                    if (startsParagraph) closeParagraph()
                    openParagraph()
                    appendRichText(target, block, inReader)
                }
                is ContentBlock.Emoticon -> {
                    openParagraph()
                    appendEmoticon(target, block)
                }
                is ContentBlock.Image -> {
                    closeParagraph()
                    val links = image(block.asset)
                    if (links == null) {
                        target.append("<span class=\"missing-image\">")
                        if (!inReader) appendHtml(target, Text.EXPORT_MISSING_IMAGE)
                        target.append("</span>")
                    } else {
                        links.open?.let { path ->
                            target.append("<a href=\"")
                            appendHtml(target, path)
                            target.append("\" class=\"image-link\" aria-label=\"")
                            appendHtml(target, Text.PORTABLE_OPEN_IMAGE)
                            target.append("\">")
                        }
                        target.append("<img class=\"content-image\"")
                        if (block.meme) target.append(" data-meme=\"true\"")
                        block.asset.sourceUrl?.takeIf { it.isNotBlank() }?.let { sourceUrl ->
                            target.append(" data-url=\"")
                            appendHtml(target, sourceUrl)
                            target.append('"')
                        }
                        target.append(" loading=\"lazy\" src=\"")
                        appendHtml(target, links.source)
                        target.append("\" alt=\"")
                        appendHtml(target, block.alt)
                        if (block.width != null && block.height != null) {
                            target.append("\" width=\"").append(block.width).append("\" height=\"").append(block.height)
                            target.append("\" style=\"--image-ratio:").append(block.width).append('/').append(block.height)
                        } else if (block.meme) {
                            val side = maxOf(block.width ?: 0, block.height ?: 0)
                            if (side > 0) target.append("\" width=\"").append(side).append("\" height=\"").append(side)
                        }
                        target.append("\">")
                        if (links.open != null) target.append("</a>")
                        links.original?.let { appendReaderLink(target, it, Text.VIEW_ORIGINAL) }
                    }
                }
                is ContentBlock.Missing -> {
                    closeParagraph()
                    target.append("<span class=\"missing-image\">")
                    if (!inReader) appendHtml(target, block.label)
                    target.append("</span>")
                }
            }
        }
        closeParagraph()
        target.append("</div>")
    }

    internal fun appendHtml(target: StringBuilder, value: String) {
        value.forEach { char ->
            target.append(
                when (char) {
                    '&' -> "&amp;"
                    '<' -> "&lt;"
                    '>' -> "&gt;"
                    '"' -> "&quot;"
                    '\'' -> "&#39;"
                    else -> char.toString()
                },
            )
        }
    }

}
