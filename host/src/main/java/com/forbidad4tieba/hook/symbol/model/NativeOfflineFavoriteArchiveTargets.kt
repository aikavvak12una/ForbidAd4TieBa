package com.forbidad4tieba.hook.symbol.model

import org.json.JSONObject
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class NativeOfflineFavoriteArchiveTargets internal constructor(cl: ClassLoader, descriptor: String) {
    private val json = JSONObject(descriptor)
    val collectCallback: Method
    private val collect: Field
    private val model: Field
    private val data: Field
    private val currentTask: Field
    private val isSuccess: Method
    private val threadId: Method

    init {
        val keys = setOf("owner", "name", "collect", "model", "data", "currentTask")
        require(json.keys().asSequence().toSet() == keys)
        val modelClass = Class.forName(MODEL_CLASS, false, cl)
        val resultClass = Class.forName(RESULT_CLASS, false, cl)
        val dataClass = Class.forName(DATA_CLASS, false, cl)
        val owner = Class.forName(json.getString("owner"), false, cl)
        require(owner.enclosingClass == modelClass && resultClass.enclosingClass == modelClass)
        owner.getDeclaredConstructor(modelClass, Boolean::class.javaPrimitiveType)
        collectCallback = method(owner, json.getString("name"), Void.TYPE, resultClass)
        isSuccess = method(resultClass, "isSuccess", Boolean::class.javaPrimitiveType!!)
        threadId = method(dataClass, "getThreadId", String::class.java)
        collect = field(owner, "collect", Boolean::class.javaPrimitiveType!!)
        model = field(owner, "model", modelClass)
        data = field(modelClass, "data", dataClass)
        currentTask = field(modelClass, "currentTask", owner)
    }

    /** Read before the host callback clears its current task; page refresh events never reach this seam. */
    fun successfulCollectThreadId(task: Any?, result: Any?): String? {
        if (!collectCallback.declaringClass.isInstance(task) || !isSuccess.declaringClass.isInstance(result)) return null
        if (!collect.getBoolean(task) || isSuccess.invoke(result) != true) return null
        val requestModel = model.get(task) ?: return null
        if (currentTask.get(requestModel) !== task) return null
        val markData = data.get(requestModel) ?: return null
        return (threadId.invoke(markData) as? String)?.trim()?.takeIf(String::isNotEmpty)
    }

    private fun field(owner: Class<*>, key: String, type: Class<*>): Field =
        owner.getDeclaredField(json.getString(key)).apply {
            require(this.type == type && !Modifier.isStatic(modifiers))
            require(owner.declaredFields.count { it.type == type && !Modifier.isStatic(it.modifiers) } == 1)
            isAccessible = true
        }

    private fun method(owner: Class<*>, name: String, returns: Class<*>, vararg params: Class<*>): Method =
        owner.getDeclaredMethod(name, *params).apply {
            require(returnType == returns && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
            isAccessible = true
        }

    companion object {
        internal const val MODEL_CLASS = "com.baidu.tieba.myCollection.baseEditMark.MarkModel"
        internal const val RESULT_CLASS = "$MODEL_CLASS\$Result"
        internal const val DATA_CLASS = "com.baidu.tbadk.baseEditMark.MarkData"
    }
}
