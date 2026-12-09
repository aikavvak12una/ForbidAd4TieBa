package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialAuthorBadge
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialAuthorDetails
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportAuthor
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock.Text
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLink
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as UiText
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal object NativeOfflinePortableArchive {
    const val STORAGE_KEY = "portable-v1"
    private const val VERSION = 1
    private val missingContent = listOf(NativeOfflineTrialExportBlock.Missing)

    enum class Coverage {
        NONE, PARTIAL, COMPLETE;

        val canRead: Boolean get() = this != NONE
        val canExport: Boolean get() = this == COMPLETE

        companion object {
            fun fromPresence(hasProjection: Boolean, hasGap: Boolean) = when {
                !hasProjection -> NONE
                hasGap -> PARTIAL
                else -> COMPLETE
            }
        }
    }

    data class Content(
        val posts: List<NativeOfflineTrialExportPost>,
        val subposts: Map<Long, List<NativeOfflineTrialExportPost>>,
        val coverage: Coverage,
    )

    /** The host's inline name separator is presentation, not a second body fragment. */
    fun mergeReplyForReading(
        expanded: NativeOfflineTrialExportPost,
        preview: NativeOfflineTrialExportPost,
    ): NativeOfflineTrialExportPost = mergePost(expanded, inlineReplyBody(preview), readingPreview = true)

    /** Only inline captures carry the host's author separator; expanded punctuation is content. */
    fun inlineReplyBody(post: NativeOfflineTrialExportPost): NativeOfflineTrialExportPost {
        val first = post.content.firstOrNull() as? Text ?: return post
        if (first.link != null || post.content.size < 2) return post
        val prefix = first.value.trim()
        return when {
            prefix == ":" || prefix == "：" -> post.copy(content = post.content.drop(1))
            prefix == UiText.PORTABLE_REPLY_TO && (post.content.getOrNull(1) as? Text)?.link is NativeOfflineTrialLink.User &&
                (post.content.getOrNull(2) as? Text)?.value?.trimStart()?.firstOrNull() in listOf(':', '：') ->
                post.copy(content = listOf(first.copy(value = first.value.trimStart())) + post.content.drop(1))
            else -> post
        }
    }

    fun mergePost(
        preferred: NativeOfflineTrialExportPost,
        fallback: NativeOfflineTrialExportPost,
    ): NativeOfflineTrialExportPost = mergePost(preferred, fallback, readingPreview = false)

    private fun mergePost(
        preferred: NativeOfflineTrialExportPost,
        fallback: NativeOfflineTrialExportPost,
        readingPreview: Boolean,
    ): NativeOfflineTrialExportPost {
        require(preferred.postId == fallback.postId)
        val authorId = preferred.authorId ?: fallback.authorId
        val primaryAuthor = preferred.author?.takeIf { authorId == null || it.userId == authorId }
        val backupAuthor = fallback.author?.takeIf { authorId == null || it.userId == authorId }
        val preferredText = preferred.content.bodyText()
        val fallbackText = fallback.content.bodyText()
        val primary = preferred.content.withoutPreviewEcho(preferredText, fallbackText, readingPreview)
        val backup = fallback.content.withoutPreviewEcho(fallbackText, preferredText, readingPreview = false)
        val primaryText = if (primary === preferred.content) preferredText else primary.bodyText()
        val backupText = if (backup === fallback.content) fallbackText else backup.bodyText()
        val preferredBlocks = primary.filterNot { it == NativeOfflineTrialExportBlock.Missing }
        val fallbackBlocks = backup.filterNot { it == NativeOfflineTrialExportBlock.Missing }
        val primaryStem = primaryText.previewStem()
        val backupStem = backupText.previewStem()
        val shorterPrimary = primaryStem.isStrictPrefixOf(backupStem)
        val shorterBackup = backupStem.isStrictPrefixOf(primaryStem)
        val incomplete = !shorterBackup && fallbackBlocks.isNotEmpty() &&
            (shorterPrimary || preferredBlocks.isEmpty() || primary.size != preferredBlocks.size)
        val base = mergeTextLinks(if (incomplete) backup else primary, if (incomplete) preferredBlocks else fallbackBlocks)
        val donor = if (incomplete) preferredBlocks else fallbackBlocks
        val donorImages = donor.filterIsInstance<NativeOfflineTrialExportBlock.Image>().associateBy { it.key }
        val enriched = base.map { block ->
            if (block !is NativeOfflineTrialExportBlock.Image) block else donorImages[block.key]?.let { other ->
                block.copy(alt = block.alt.ifBlank { other.alt }, width = block.width ?: other.width, height = block.height ?: other.height,
                    meme = block.meme || other.meme)
            } ?: block
        }
        val imageKeys = enriched.filterIsInstance<NativeOfflineTrialExportBlock.Image>().mapTo(HashSet()) { it.key }
        val baseText = if (incomplete) backupText else primaryText
        val donorText = if (incomplete) primaryText else backupText
        val samePreview = primaryStem.isNotEmpty() && primaryStem == backupStem
        val redundantText = shorterPrimary || shorterBackup || samePreview || donorText.isBlank() || baseText.contains(donorText)
        val textValues = enriched.filterIsInstance<Text>().mapTo(HashSet()) { it.value }
        val content = enriched + donor.filter { block ->
            when (block) {
                is NativeOfflineTrialExportBlock.Image -> imageKeys.add(block.key)
                is Text -> !redundantText && textValues.add(block.value)
                NativeOfflineTrialExportBlock.Missing -> false
            }
        }
        val replies = LinkedHashMap<Long, NativeOfflineTrialExportPost>()
        (preferred.subposts + fallback.subposts).forEach { reply -> replies.merge(reply.postId, reply, ::mergePost) }
        return preferred.copy(
            floor = preferred.floor.takeIf { it > 0 } ?: fallback.floor,
            createdAt = preferred.createdAt.takeIf { it > 0 } ?: fallback.createdAt,
            authorId = authorId,
            author = if (primaryAuthor == null) backupAuthor else mergeAuthor(primaryAuthor, backupAuthor),
            content = content,
            subposts = replies.values.toList(),
            agreeCount = preferred.agreeCount ?: fallback.agreeCount,
            subpostCount = listOfNotNull(preferred.subpostCount, fallback.subpostCount).maxOrNull(),
        )
    }

    private fun List<NativeOfflineTrialExportBlock>.bodyText(): String = buildString {
        for (block in this@bodyText) if (block is Text) append(block.value)
    }

    private fun String.previewStem(): String {
        val trimmed = trimEnd()
        return when {
            trimmed.endsWith("...") -> trimmed.dropLast(3)
            trimmed.endsWith('…') -> trimmed.trimEnd('…')
            else -> trimmed
        }.trimEnd()
    }

    private fun String.isStrictPrefixOf(other: String): Boolean = isNotEmpty() && length < other.length && other.startsWith(this)

    /** Reading can hide a matching inline echo. Persisted repairs also require an independent full body. */
    private fun List<NativeOfflineTrialExportBlock>.withoutPreviewEcho(
        text: String, other: String, readingPreview: Boolean,
    ): List<NativeOfflineTrialExportBlock> {
        if (other.isEmpty() || text.length <= other.length) return this
        val trimmed = text.trimEnd()
        if (!trimmed.endsWith("...") && !trimmed.endsWith('…')) return this
        val boundary = when {
            readingPreview && text.endsWith(other) && other.previewStem().isStrictPrefixOf(text.dropLast(other.length).previewStem()) -> text.length - other.length
            other.previewStem() == other.trimEnd() && text.startsWith(other) && text.substring(other.length).previewStem().isStrictPrefixOf(other) -> other.length
            else -> return this
        }
        var offset = 0
        for ((index, block) in withIndex()) {
            if (block !is Text) continue
            if (offset == boundary) return filterIndexed { i, part -> i < index || part !is Text }
            offset += block.value.length
            if (offset > boundary) break
        }
        return this
    }

    private fun mergeTextLinks(base: List<NativeOfflineTrialExportBlock>, donor: List<NativeOfflineTrialExportBlock>): List<NativeOfflineTrialExportBlock> {
        val donorText = donor.filterIsInstance<Text>()
        if (donorText.none { it.link != null } || base.filterIsInstance<Text>().map { it.value } != donorText.map { it.value }) return base
        var textIndex = 0
        return base.map { block ->
            if (block !is Text) block else donorText[textIndex++].let { other ->
                if (block.link == null && other.link != null) other else block
            }
        }
    }

    fun mergeAuthor(preferred: NativeOfflineTrialExportAuthor, fallback: NativeOfflineTrialExportAuthor?) =
        if (fallback?.userId != preferred.userId) preferred else preferred.copy(
            nickname = preferred.nickname.ifBlank { fallback.nickname },
            portraits = (preferred.portraits + fallback.portraits).distinct(),
            details = mergeDetails(preferred.details, fallback.details),
        )

    private fun mergeDetails(primary: NativeOfflineTrialAuthorDetails, backup: NativeOfflineTrialAuthorDetails) = primary.copy(
        location = primary.location ?: backup.location,
        forumLevel = primary.forumLevel ?: backup.forumLevel,
        forumLevelName = primary.forumLevelName ?: backup.forumLevelName.takeIf {
            primary.forumLevel == null || primary.forumLevel == backup.forumLevel
        },
        staffRole = primary.staffRole ?: backup.staffRole,
        staffDescription = primary.staffDescription ?: backup.staffDescription.takeIf {
            primary.staffRole == null || primary.staffRole == backup.staffRole
        },
        badges = (primary.badges + backup.badges).distinct(),
    )

    fun readPost(value: String): NativeOfflineTrialExportPost? = decodeReadable { readPost(JSONObject(value)) }

    fun readPost(value: JSONObject): NativeOfflineTrialExportPost? = decodePost(value) {}

    class ContentReader {
        private val posts = ArrayList<NativeOfflineTrialExportPost>()
        private val postIds = HashSet<Long>()
        private val subposts = LinkedHashMap<Long, MutableList<NativeOfflineTrialExportPost>>()
        private var hasProjection = false
        private var hasGap = false

        fun add(postId: Long, floor: Int, createdAt: Int, authorId: Long?, json: String?, parentPostId: Long? = null) {
            val stored = json?.let { decodeReadable { decodePost(JSONObject(it), floor, createdAt) { hasGap = true } } }
                ?.takeIf { it.postId == postId }
            val post = if (stored == null) {
                hasGap = true
                missingPost(postId, floor, createdAt, authorId)
            } else {
                hasProjection = true
                stored.copy(authorId = authorId ?: stored.authorId)
            }
            if (parentPostId == null) {
                posts += post
                postIds += postId
            }
            else subposts.getOrPut(parentPostId, ::ArrayList) += post
        }

        fun addAbsentParent(postId: Long) {
            if (postIds.add(postId)) {
                posts += missingPost(postId, 0, 0, null)
                hasGap = true
            }
        }

        fun result(
            archiveCoverage: Coverage = Coverage.fromPresence(hasProjection, hasGap),
            loadAuthors: (Set<Long>) -> Map<Long, NativeOfflineTrialExportAuthor>,
        ): Content? {
            if (!archiveCoverage.canRead || posts.isEmpty() && subposts.isEmpty()) return null
            val missingParents = if (subposts.isEmpty()) emptySet() else subposts.keys - posts.mapTo(HashSet()) { it.postId }
            val authors = loadAuthors(buildSet {
                fun addAuthorIds(post: NativeOfflineTrialExportPost) {
                    post.authorId?.let(::add)
                    post.subposts.forEach(::addAuthorIds)
                }
                posts.forEach(::addAuthorIds)
                subposts.values.forEach { it.forEach(::addAuthorIds) }
            })
            return Content(
                posts.map { resolveAuthors(it, authors) } + missingParents.map { missingPost(it, 0, 0, null) },
                subposts.mapValues { (_, children) -> children.map { resolveAuthors(it, authors) } },
                if (hasGap || missingParents.isNotEmpty()) Coverage.PARTIAL else archiveCoverage,
            )
        }
    }

    fun encodePost(post: NativeOfflineTrialExportPost): String = encodePostBody(post).put("v", VERSION).toString()

    private fun decodePost(
        value: JSONObject,
        floor: Int? = null,
        createdAt: Int? = null,
        onGap: () -> Unit,
    ): NativeOfflineTrialExportPost? = decodeReadable {
        val body = versioned(value)
        val content = decodeContent(body, onGap)
        val post = decodePostBody(body, content ?: missingContent, floor ?: body.optInt("floor"), createdAt ?: body.optInt("time"))
        if (content == null) onGap()
        if (!body.has("replies")) return@decodeReadable post
        val replies = body.optJSONArray("replies")
        if (replies == null) {
            onGap()
            return@decodeReadable post
        }
        val children = buildList {
            for (index in 0 until replies.length()) {
                val reply = replies.optJSONObject(index)
                val child = reply?.let {
                    val blocks = decodeContent(it, onGap)
                    if (blocks == null) onGap()
                    decodeReadable { decodePostBody(it, blocks ?: missingContent) }
                }
                if (child != null) {
                    add(child)
                } else {
                    onGap()
                    val id = reply?.positiveId("id") ?: continue
                    add(missingPost(id, reply.optInt("floor"), reply.optInt("time"), reply.positiveId("uid")))
                }
            }
        }
        post.copy(subposts = children)
    }

    private fun missingPost(postId: Long, floor: Int, createdAt: Int, authorId: Long?) =
        NativeOfflineTrialExportPost(postId, floor, createdAt, authorId, null, missingContent)

    fun encodeAuthor(author: NativeOfflineTrialExportAuthor): String =
        encodeAuthorBody(author, includeDetails = false).put("v", VERSION).toString()

    fun decodeAuthor(value: String, userId: Long): NativeOfflineTrialExportAuthor? =
        decodeReadable { decodeAuthorBody(versioned(value)) }
            ?.takeIf { it.userId == userId }

    private inline fun <Value> decodeReadable(decode: () -> Value): Value? = try {
        decode()
    } catch (_: JSONException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    fun resolveAuthors(post: NativeOfflineTrialExportPost, authors: Map<Long, NativeOfflineTrialExportAuthor>): NativeOfflineTrialExportPost {
        val shared = post.authorId?.let(authors::get)
        val inline = post.author?.takeIf { post.authorId == null || it.userId == post.authorId }
        return post.copy(
            author = when {
                shared == null -> inline
                inline == null -> shared
                else -> mergeAuthor(shared, inline).copy(details = inline.details)
            },
            subposts = post.subposts.map { resolveAuthors(it, authors) },
        )
    }

    private fun versioned(value: String): JSONObject = versioned(JSONObject(value))

    private fun versioned(value: JSONObject): JSONObject = value.also {
        require(integer(it.opt("v")) == VERSION.toLong())
    }

    private fun encodePostBody(post: NativeOfflineTrialExportPost): JSONObject = JSONObject().apply {
        put("id", post.postId)
        put("floor", post.floor)
        put("time", post.createdAt)
        post.agreeCount?.let { put("agreeCount", it) }
        post.subpostCount?.let { put("replyCount", it) }
        post.authorId?.let { put("uid", it) }
        post.author?.let { put("author", encodeAuthorBody(it)) }
        put("content", JSONArray(post.content.map { block ->
            when (block) {
                is Text -> JSONArray(listOf("text", block.value)).apply {
                    when (val link = block.link) {
                        is NativeOfflineTrialLink.User -> put("user").put(link.id)
                        is NativeOfflineTrialLink.Portrait -> put("portrait").put(link.value)
                        is NativeOfflineTrialLink.Web -> put("web").put(link.uri.toASCIIString())
                        null -> Unit
                    }
                }
                is NativeOfflineTrialExportBlock.Image -> JSONArray(listOf("image", block.key, block.alt)).apply {
                    if (block.width != null && block.height != null || block.meme) {
                        put(block.width ?: JSONObject.NULL).put(block.height ?: JSONObject.NULL)
                        if (block.meme) put(true)
                    }
                }
                NativeOfflineTrialExportBlock.Missing -> JSONArray(listOf("missing"))
            }
        }))
        if (post.subposts.isNotEmpty()) put("replies", JSONArray(post.subposts.map(::encodePostBody)))
    }

    private fun JSONObject.positiveId(field: String): Long? = positiveId(opt(field))

    private fun positiveId(value: Any?): Long? = integer(value)?.takeIf { it > 0L }

    private fun integer(value: Any?): Long? = when (value) {
        is Int -> value.toLong()
        is Long -> value
        else -> null
    }

    private fun decodePostBody(
        value: JSONObject,
        content: List<NativeOfflineTrialExportBlock>,
        floor: Int = value.optInt("floor"),
        createdAt: Int = value.optInt("time"),
    ): NativeOfflineTrialExportPost = NativeOfflineTrialExportPost(
        postId = requireNotNull(value.positiveId("id")),
        floor = floor,
        createdAt = createdAt,
        authorId = value.positiveId("uid"),
        author = value.optJSONObject("author")?.let { decodeReadable { decodeAuthorBody(it) } },
        content = content,
        agreeCount = integer(value.opt("agreeCount"))?.takeIf { it >= 0L },
        subpostCount = (value.opt("replyCount") as? Int)?.takeIf { it >= 0 },
    )

    private fun decodeContent(value: JSONObject, onGap: () -> Unit): List<NativeOfflineTrialExportBlock>? {
        val blocks = value.optJSONArray("content") ?: return null
        var hasReadableBlock = blocks.length() == 0
        return blocks.mapItems { items, index ->
            val decoded = decodeReadable {
                val block = items.getJSONArray(index)
                when (block.get(0)) {
                    "text" -> Text((block.opt(1) as? String).orEmpty(), when (block.opt(2)) {
                        "user" -> positiveId(block.opt(3))?.let { NativeOfflineTrialLink.User(it) }
                        "portrait" -> NativeOfflineTrialLink.Portrait.parse(block.opt(3) as? String)
                        "web" -> NativeOfflineTrialLink.Web.parse(block.opt(3) as? String)
                        else -> null
                    })
                    "image" -> NativeOfflineTrialExportBlock.Image(block.blockString(1), (block.opt(2) as? String).orEmpty(),
                        (block.opt(3) as? Int)?.takeIf { it > 0 }, (block.opt(4) as? Int)?.takeIf { it > 0 }, block.opt(5) == true)
                    "missing" -> NativeOfflineTrialExportBlock.Missing
                    else -> throw JSONException("Unknown portable archive block")
                }
            }
            if (decoded == null) {
                onGap()
                NativeOfflineTrialExportBlock.Missing
            } else {
                hasReadableBlock = true
                decoded
            }
        }.takeIf { hasReadableBlock }
    }

    private fun JSONArray.blockString(index: Int): String =
        get(index) as? String ?: throw JSONException("Invalid portable archive block field")

    private fun encodeAuthorBody(author: NativeOfflineTrialExportAuthor, includeDetails: Boolean = true): JSONObject = JSONObject().apply {
        put("id", author.userId)
        put("name", author.nickname)
        put("avatars", JSONArray(author.portraits.mapNotNull { portrait ->
            portrait.takeIf(mediaKey::matches) ?: NativeOfflineTrialImageFiles.avatarKey(portrait)
        }.distinct()))
        if (includeDetails) with(author.details) {
            location?.let { put("location", it) }
            forumLevel?.let { put("forumLevel", it) }
            forumLevelName?.let { put("forumLevelName", it) }
            staffRole?.let { put("staffRole", it) }
            staffDescription?.let { put("staffDescription", it) }
            if (badges.isNotEmpty()) put("badges", JSONArray(badges.map { badge ->
                JSONArray(listOf(badge.type, badge.description)).apply { badge.label?.let { put(it) } }
            }))
        }
    }

    private fun decodeAuthorBody(value: JSONObject): NativeOfflineTrialExportAuthor = NativeOfflineTrialExportAuthor(
        userId = requireNotNull(value.positiveId("id")),
        nickname = (value.opt("name") as? String).orEmpty(),
        portraits = value.optJSONArray("avatars")?.mapItems { avatars, index -> avatars.opt(index) as? String }
            .orEmpty().filterNotNull(),
        details = NativeOfflineTrialAuthorDetails(
            location = value.nonblankString("location"),
            forumLevel = (value.opt("forumLevel") as? Int)?.takeIf { it > 0 },
            forumLevelName = value.nonblankString("forumLevelName"),
            staffRole = value.nonblankString("staffRole"),
            staffDescription = value.nonblankString("staffDescription"),
            badges = value.optJSONArray("badges")?.mapItems { items, index ->
                val badge = items.optJSONArray(index) ?: return@mapItems null
                val type = (badge.opt(0) as? String)?.takeIf(String::isNotBlank) ?: return@mapItems null
                val description = (badge.opt(1) as? String)?.takeIf(String::isNotBlank) ?: return@mapItems null
                NativeOfflineTrialAuthorBadge(type, description, (badge.opt(2) as? String)?.takeIf(String::isNotBlank))
            }.orEmpty().filterNotNull(),
        ),
    )

    private fun JSONObject.nonblankString(field: String): String? = (opt(field) as? String)?.takeIf(String::isNotBlank)

    private inline fun <Value> JSONArray.mapItems(transform: (JSONArray, Int) -> Value): List<Value> =
        List(length()) { index -> transform(this, index) }

    private val mediaKey = Regex("[0-9a-f]{64}")
}
