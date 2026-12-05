package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.json.JSONObject

internal object NativeOfflineTrialReplyParserSymbolScanner {
    private const val POST = "tbclient.Post"
    private const val THREAD = "com.baidu.tbadk.core.data.ThreadData"
    private const val METADATA = "com.baidu.tbadk.core.data.MetaData"
    internal data class Targets(val parser: Method, val author: Field?)

    fun scan(cl: ClassLoader, logger: ScanLogger?): String? = ScanDexQueries.query("NativeOfflineTrial.ReplyParser", logger) { bridge ->
        val candidates = bridge.getClassData(StableTiebaHookPoints.PB_POST_DATA_CLASS)?.methods.orEmpty().filter { method ->
            !method.isConstructor && !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
                method.returnTypeName == "void" && method.paramTypeNames == listOf(POST, THREAD) &&
                method.calls(THREAD, "getTid") && method.usingFields.filter { it.usingType.isRead() }
                    .map { it.field }.filter { it.declaredClassName == POST }.map { it.fieldName }.toSet()
                    .containsAll(setOf("id", "tid", "floor", "content"))
        }.filter { valid(it.getMethodInstance(cl)) }
        val parser = uniqueSemanticCandidate("NativeOfflineTrial.ReplyParser", candidates, logger) ?: return@query null
        val author = if (parser.invokes.any { it.methodName == "parserProtobuf" && it.paramTypeNames == listOf("tbclient.User") }) {
            uniqueSemanticCandidate("NativeOfflineTrial.ReplyAuthor", parser.usingFields.filter { it.usingType.isWrite() }
                .map { it.field }.filter {
                    it.declaredClassName == parser.declaredClassName && it.typeName == METADATA && !Modifier.isStatic(it.modifiers)
                }.distinctBy { it.descriptor }, logger)
        } else null
        JSONObject().put("parser", parser.methodName).put("author", author?.fieldName ?: JSONObject.NULL).toString()
            .also { restore(it, cl) }
    }

    fun restore(descriptor: String, cl: ClassLoader): Targets {
        val data = JSONObject(descriptor)
        val owner = Class.forName(StableTiebaHookPoints.PB_POST_DATA_CLASS, false, cl)
        val parser = owner.getDeclaredMethod(data.getString("parser"),
            Class.forName(POST, false, cl), Class.forName(THREAD, false, cl)).apply {
            require(valid(this)) { "Invalid native reply parser signature" }
            isAccessible = true
        }
        val author = if (data.isNull("author")) null else owner.getDeclaredField(data.getString("author")).apply {
            require(type.name == METADATA && !Modifier.isStatic(modifiers))
            isAccessible = true
        }
        return Targets(parser, author)
    }

    private fun valid(method: Method): Boolean = method.declaringClass.name == StableTiebaHookPoints.PB_POST_DATA_CLASS &&
        !method.isBridge && !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
        Modifier.isPublic(method.modifiers) && method.returnType == Void.TYPE &&
        method.parameterTypes.map { it.name } == listOf(POST, THREAD)
}
