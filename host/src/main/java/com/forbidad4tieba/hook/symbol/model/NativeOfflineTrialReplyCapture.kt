package com.forbidad4tieba.hook.symbol.model

import com.forbidad4tieba.hook.contracts.Diagnostics
import com.forbidad4tieba.hook.symbol.scan.NativeOfflineTrialReplyParserSymbolScanner
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class NativeOfflineTrialReplyCapture private constructor(loader: ClassLoader, targets: NativeOfflineTrialReplyParserSymbolScanner.Targets) {
    val result = targets.parser
    class Reply internal constructor(
        val id: String,
        val threadId: String,
        internal val rawPost: Any,
        internal val rawAuthor: Any?,
        internal val displayAuthor: NativeOfflineTrialAuthor?,
    )

    private val postType = Class.forName("tbclient.Post", false, loader)
    private val threadType = Class.forName("com.baidu.tbadk.core.data.ThreadData", false, loader)
    private val userType = Class.forName("tbclient.User", false, loader)
    private val postId = protocolField(postType, "id", java.lang.Long::class.java)
    private val postThreadId = protocolField(postType, "tid", java.lang.Long::class.java)
    private val postFloor = protocolField(postType, "floor", Integer::class.java)
    private val postAuthor = protocolField(postType, "author", userType)
    private val postAuthorId = protocolField(postType, "author_id", java.lang.Long::class.java)
    private val userId = protocolField(userType, "id", java.lang.Long::class.java)
    private val threadIdGetter = threadType.getMethod("getTid").apply {
        require(!Modifier.isStatic(modifiers) && returnType == String::class.java)
    }
    private val threadIsSubPb = runCatching {
        threadType.getField("isSubPb")
            .takeIf { !Modifier.isStatic(it.modifiers) && it.type == Boolean::class.javaPrimitiveType }
    }.getOrNull()
    private val authorField = targets.author
    private val parsedPostId = result.declaringClass.publicString("getId")
    private val parsedAuthorId = authorField?.type?.publicString("getUserId")
    private val displayFields = authorField?.type?.let { metadata ->
        NativeOfflineTrialUser.DISPLAY_FIELDS.map { (_, accessor) -> metadata.publicString(accessor) }
    }

    fun accept(postArg: Any?, threadArg: Any?, threadId: String, parserOwner: Any?): Reply? {
        if (postArg == null || !postType.isInstance(postArg)) return null
        if (threadArg != null && !threadType.isInstance(threadArg)) return null
        if (threadArg != null && threadIsSubPb?.getBoolean(threadArg) == true) return null
        val identity = (postId.get(postArg) as? Number)?.toLong()?.takeIf { it > 0 } ?: return null
        if (!isNativeOfflineTrialReplyFloor(postFloor.get(postArg) as? Int)) return null
        val rawThread = (postThreadId.get(postArg) as? Number)?.toLong()?.takeIf { it > 0 }?.toString()
        val parsedThread = threadArg?.let { threadIdGetter.invoke(it) as? String }?.trim()?.takeIf {
            it.toLongOrNull()?.let { identity -> identity > 0 } == true
        }
        if (rawThread != null && rawThread != threadId) return null
        if (parsedThread != null && parsedThread != threadId) return null
        if (rawThread == null && parsedThread == null) return null
        val author = postAuthor.get(postArg)
        val authorId = (postAuthorId.get(postArg) as? Long)?.takeIf { it > 0 }
            ?: author?.let { userId.get(it) as? Long }?.takeIf { it > 0 }
        return Reply(identity.toString(), threadId, postArg, author, readAuthor(parserOwner, identity.toString(), authorId))
    }

    internal fun readAuthor(parsed: Any?, postId: String, expectedAuthorId: Long?): NativeOfflineTrialAuthor? {
        val owner = authorMetadata(parsed, postId) ?: return null
        val id = (parsedAuthorId?.invoke(owner) as? String)?.toLongOrNull()?.takeIf { it > 0 } ?: return null
        if (expectedAuthorId != null && id != expectedAuthorId) return null
        val values = displayFields.orEmpty().map { displayText(it, owner) }
        return NativeOfflineTrialAuthor(id, values).takeIf { values.any { it != null } }
    }

    internal fun authorMetadata(parsed: Any?, postId: String): Any? {
        if (!result.declaringClass.isInstance(parsed) || parsedPostId.invoke(parsed) != postId) return null
        return authorField?.get(parsed)
    }

    private fun Class<*>.publicString(name: String) = getMethod(name).apply {
        require(returnType == String::class.java && !Modifier.isStatic(modifiers))
    }

    private fun displayText(method: Method, owner: Any): String? = (method.invoke(owner) as? String)?.takeIf(String::isNotBlank)

    private fun protocolField(owner: Class<*>, schemaMember: String, boxedType: Class<*>): Field {
        require(owner.name.startsWith("tbclient."))
        return owner.getDeclaredField(schemaMember).apply {
            require(!Modifier.isStatic(modifiers) && type == boxedType)
            isAccessible = true
        }
    }

    internal companion object {
        fun restore(loader: ClassLoader, targets: NativeOfflineTrialReplyParserSymbolScanner.Targets): NativeOfflineTrialReplyCapture? = try {
            NativeOfflineTrialReplyCapture(loader, targets)
        } catch (failure: Throwable) {
            Diagnostics.log("[NativeOfflineTrial] invalid reply capture: ${failure.message}")
            Diagnostics.log(failure)
            null
        }
    }
}
