package com.forbidad4tieba.hook.symbol.model

import java.lang.reflect.Modifier
import org.json.JSONObject

/** A successful inline append is admitted only while the host still owns its request state. */
class NativeOfflineTrialInlineTargets internal constructor(cl: ClassLoader, descriptor: String) {
    private val encoded = JSONObject(descriptor)
    private val collector = cl.loadClass(encoded.getString("collector"))
    private val result = cl.loadClass(encoded.getString("result"))
    private val state = cl.loadClass(encoded.getString("state"))
    private val commentsType = cl.loadClass(NativeOfflineTrialCurrentPageTargets.COMMENTS)
    private val postType = cl.loadClass(NativeOfflineTrialCurrentPageTargets.POST_DATA)
    val apply = collector.getDeclaredMethod(encoded.getString("apply"), result, cl.loadClass("kotlin.coroutines.Continuation"))
        .apply { require(returnType == Any::class.java && !Modifier.isStatic(modifiers)); isAccessible = true }
    private fun field(type: Class<*>, key: String, expected: Class<*>, final: Boolean = true) =
        type.getDeclaredField(encoded.getString(key)).apply {
            require(this.type == expected && !Modifier.isStatic(modifiers) && (!final || Modifier.isFinal(modifiers)))
            isAccessible = true
        }
    private val comments = field(collector, "comments", commentsType)
    private val parent = field(collector, "parent", postType)
    private val key = field(collector, "key", String::class.java)
    private val request = field(collector, "request", state)
    private val states = commentsType.getDeclaredField(encoded.getString("states")).apply {
        require(Map::class.java.isAssignableFrom(type) && !Modifier.isStatic(modifiers)); isAccessible = true
    }
    private val added = field(result, "added", Int::class.javaPrimitiveType!!)
    private val success = result.getDeclaredMethod(encoded.getString("success")).apply {
        require(returnType == Boolean::class.javaPrimitiveType && !Modifier.isStatic(modifiers)); isAccessible = true
    }
    private val nextState = result.getDeclaredMethod(encoded.getString("nextState")).apply {
        require(returnType == state && !Modifier.isStatic(modifiers)); isAccessible = true
    }
    private val postId = postType.getMethod("getId")

    init {
        require(encoded.getInt("v") == 1 && encoded.keys().asSequence().toSet() == setOf(
            "v", "collector", "result", "state", "apply", "comments", "parent", "key", "request", "states",
            "added", "success", "nextState",
        ))
        require(postId.returnType == String::class.java)
        require(result.declaredConstructors.any { it.parameterTypes.toList() ==
            listOf(Boolean::class.javaPrimitiveType, state, Int::class.javaPrimitiveType) })
    }

    class Admission internal constructor(
        val comments: Any, val parent: Any, val parentId: String, val added: Int, internal val nextState: Any,
    )

    fun admit(callback: Any?, value: Any?): Admission? {
        if (!collector.isInstance(callback) || !result.isInstance(value) || success.invoke(value) != true) return null
        val count = added.getInt(value)
        if (count <= 0) return null
        val owner = comments.get(callback) ?: return null
        val id = key.get(callback) as? String ?: return null
        if (id.toLongOrNull()?.takeIf { it > 0 } == null) return null
        val post = parent.get(callback) ?: return null
        if (postId.invoke(post) != id || (states.get(owner) as? Map<*, *>)?.get(id) !== request.get(callback)) return null
        return Admission(owner, post, id, count, nextState.invoke(value) ?: return null)
    }

    fun isApplied(admission: Admission): Boolean =
        (states.get(admission.comments) as? Map<*, *>)?.get(admission.parentId) === admission.nextState
}
