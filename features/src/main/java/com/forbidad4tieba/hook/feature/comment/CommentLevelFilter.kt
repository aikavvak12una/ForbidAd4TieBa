package com.forbidad4tieba.hook.feature.comment

import com.forbidad4tieba.hook.config.CommentLevelFilterSettings
import com.forbidad4tieba.hook.symbol.model.CommentProtoField
import com.forbidad4tieba.hook.symbol.model.CommentProtocol

/** One response-local pass. Original counts/cursors survive; only changed branches are copied. */
internal class CommentLevelFilter(private val p: CommentProtocol) {
    fun filter(response: Any, nestedPage: Boolean, settings: CommentLevelFilterSettings): Any {
        if (!settings.isActive || (nestedPage && !settings.hasNestedRule)) return response
        return if (nestedPage) floor(response, settings) else page(response, settings)
    }

    private fun floor(response: Any, settings: CommentLevelFilterSettings): Any {
        val changes = linkedMapOf<CommentProtoField, Any?>()
        val children = p.floorChildren.list(response)
        val filtered = filterList(children) { child ->
            if (hidesItem(child, nested = true, hasReplies = false, users = emptyMap(), settings = settings)) null else child
        }
        if (filtered !== children) changes[p.floorChildren] = filtered
        // Context parent always stays, but its inline preview must obey the same child policy.
        p.floorPost.get(response)?.let { parent ->
            val updated = filterChildren(parent, emptyMap(), settings)
            if (updated !== parent) changes[p.floorPost] = updated
        }
        return p.floor.copy(response, changes)
    }

    private fun page(response: Any, settings: CommentLevelFilterSettings): Any {
        val users = if (settings.enabled) {
            HashMap<Long, Any>().also { map ->
                p.pageUsers.list(response)?.forEach { user ->
                    if (user != null && p.user.type.isInstance(user)) {
                        p.userId.number(user)?.takeIf { it > 0 }?.let { map[it] = user }
                    }
                }
            }
        } else {
            emptyMap()
        }
        val bodyIds = p.pageFirstPosts.mapNotNull { field ->
            field.get(response)?.let { p.postId.number(it) }?.takeIf { it > 0 }
        }.toSet()
        fun post(value: Any): Any? {
            if (!p.post.type.isInstance(value)) return value
            val body = p.postFloor.number(value) == 1L || p.postId.number(value) in bodyIds
            if (!body) {
                val hasReplies = settings.enabled && settings.keepWithReplies &&
                    ((p.postChildCount.number(value) ?: 0) > 0 ||
                        p.postChildren.get(value)?.let { !p.childList.list(it).isNullOrEmpty() } == true)
                if (hidesItem(value, nested = false, hasReplies = hasReplies, users = users, settings = settings)) return null
            }
            return filterChildren(value, users, settings)
        }
        val changes = linkedMapOf<CommentProtoField, Any?>()
        val posts = p.pagePosts.list(response)
        val filtered = filterList(posts, ::post)
        if (filtered !== posts) changes[p.pagePosts] = filtered
        p.pageFirstPosts.forEach { field ->
            field.get(response)?.let { value ->
                val updated = filterChildren(value, users, settings)
                if (updated !== value) changes[field] = updated
            }
        }
        p.pageAnswer.get(response)?.let { value ->
            val updated = post(value)
            if (updated !== value) changes[p.pageAnswer] = updated
        }
        p.pageHot.get(response)?.let { value ->
            val updates = linkedMapOf<CommentProtoField, Any?>()
            p.hotLists.forEach { field ->
                val old = field.list(value)
                val updated = filterList(old, ::post)
                if (updated !== old) updates[field] = updated
            }
            if (updates.isNotEmpty()) changes[p.pageHot] = p.hot.copy(value, updates)
        }
        p.pageTop.get(response)?.let { value ->
            val old = p.topList.list(value)
            val updated = filterList(old, ::post)
            if (updated !== old) changes[p.pageTop] = p.top.copy(value, mapOf(p.topList to updated))
        }
        return p.page.copy(response, changes)
    }

    private fun filterChildren(post: Any, users: Map<Long, Any>, settings: CommentLevelFilterSettings): Any {
        if (!settings.hasNestedRule) return post
        val group = p.postChildren.get(post) ?: return post
        val original = p.childList.list(group)
        val updated = filterList(original) { child ->
            if (hidesItem(child, nested = true, hasReplies = false, users = users, settings = settings)) null else child
        }
        if (updated === original) return post
        return p.post.copy(post, mapOf(p.postChildren to p.children.copy(group, mapOf(p.childList to updated))))
    }

    private fun hidesItem(
        value: Any,
        nested: Boolean,
        hasReplies: Boolean,
        users: Map<Long, Any>,
        settings: CommentLevelFilterSettings,
    ): Boolean {
        val type = if (nested) p.child else p.post
        if (!type.type.isInstance(value)) return false
        if (settings.blockedUserIds.isNotEmpty()) {
            val uid = authorId(value, nested)
            if (uid != null && uid in settings.blockedUserIds) return true
        }
        if (settings.enabled && settings.hides(level(value, nested, users), nested, hasReplies)) {
            return true
        }
        if (settings.contentKeywords.isNotEmpty() && matchesKeyword(value, nested, settings.contentKeywords)) {
            return true
        }
        return false
    }

    private fun authorId(value: Any, nested: Boolean): Long? {
        val idField = if (nested) p.childAuthorId else p.postAuthorId
        idField.number(value)?.takeIf { it > 0 }?.let { return it }
        val authorField = if (nested) p.childAuthor else p.postAuthor
        val author = authorField.get(value) ?: return null
        if (!p.user.type.isInstance(author)) return null
        return p.userId.number(author)?.takeIf { it > 0 }
    }

    private fun matchesKeyword(value: Any, nested: Boolean, keywords: List<String>): Boolean {
        val contentField = if (nested) p.childContent else p.postContent
        val parts = contentField.list(value) ?: return false
        if (parts.isEmpty()) return false
        var nonEmptyCount = 0
        for (part in parts) {
            if (part != null && p.content.type.isInstance(part)) {
                val text = p.contentText.text(part)
                if (!text.isNullOrEmpty()) {
                    nonEmptyCount++
                    if (keywords.any { text.contains(it, ignoreCase = true) }) return true
                }
            }
        }
        if (nonEmptyCount <= 1) return false
        val sb = StringBuilder()
        for (part in parts) {
            if (part != null && p.content.type.isInstance(part)) {
                val text = p.contentText.text(part)
                if (!text.isNullOrEmpty()) sb.append(text)
            }
        }
        val combined = sb.toString()
        return keywords.any { combined.contains(it, ignoreCase = true) }
    }

    private fun level(value: Any, nested: Boolean, users: Map<Long, Any>): Int? {
        val authorField = if (nested) p.childAuthor else p.postAuthor
        val idField = if (nested) p.childAuthorId else p.postAuthorId
        val user = users[idField.number(value)] ?: authorField.get(value) ?: return null
        // Wire may fill an absent level_id with zero; both represent an ungraded author for filtering.
        return p.userLevel.number(user)?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()
    }

    private inline fun filterList(original: List<*>?, transform: (Any) -> Any?): List<*>? {
        if (original.isNullOrEmpty()) return original
        var output: ArrayList<Any?>? = null
        original.forEachIndexed { index, value ->
            val replacement = if (value == null) null else transform(value)
            if (replacement !== value && output == null) {
                output = ArrayList(original.size)
                val prefix = original.iterator()
                repeat(index) { output.add(prefix.next()) }
            }
            if (output != null && (replacement != null || value == null)) output.add(replacement)
        }
        return output ?: original
    }
}
