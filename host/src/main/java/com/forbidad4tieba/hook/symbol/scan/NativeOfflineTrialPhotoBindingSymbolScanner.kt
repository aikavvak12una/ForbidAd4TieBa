package com.forbidad4tieba.hook.symbol.scan

import android.widget.ImageView
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialPhotoBinding
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.json.JSONArray
import org.json.JSONObject
import org.luckypray.dexkit.result.MethodData

internal object NativeOfflineTrialPhotoBindingSymbolScanner {
    private const val VIEW = "com.baidu.tbadk.widget.richText.TbRichTextView"
    private const val DATA = "com.baidu.tbadk.widget.richText.TbRichTextData"
    private const val INFO = "com.baidu.tbadk.widget.richText.TbRichTextImageInfo"
    private const val URL_GETTER = "getImageUrl"
    private val parameters = listOf(DATA, "android.widget.ImageView", "int", "int", "boolean")

    fun scan(cl: ClassLoader, logger: ScanLogger?): String? = ScanDexQueries.query("NativeOfflineTrial.PhotoBinding", logger) { bridge ->
        val candidates = bridge.getClassData(VIEW)?.methods.orEmpty().filter { method ->
            !method.isConstructor && !Modifier.isStatic(method.modifiers) && method.returnTypeName == "boolean" &&
                method.paramTypeNames in listOf(parameters, parameters + "int") && method.calls(DATA, "getIconType") &&
                method.invokes.any { it.methodName == "setBorderSurroundContent" && it.paramTypeNames == listOf("boolean") }
        }
        val binders = candidates.groupBy { it.paramTypeNames.size }.mapNotNull { (arity, methods) ->
            uniqueSemanticCandidate("NativeOfflineTrial.PhotoBinding.$arity", methods, logger)
        }
        if (binders.isEmpty()) return@query null
        val getters = binders.flatMap { it.invokes }.filter { it.paramTypeNames.isEmpty() && !Modifier.isStatic(it.modifiers) }
            .distinctBy { it.descriptor }
        val viewUrl = getters.singleOrNull { it.methodName == URL_GETTER && it.returnTypeName == "java.lang.String" }
            ?: return@query null
        val imageInfo = getters.singleOrNull { it.declaredClassName == DATA && it.returnTypeName == INFO } ?: return@query null
        fun urlHelperCalls(methods: List<MethodData>): List<MethodData> = methods.flatMap { it.invokes }.filter {
            !it.isConstructor && Modifier.isStatic(it.modifiers) &&
                it.returnTypeName == "java.lang.String" &&
                INFO in it.paramTypeNames &&
                it.declaredClassName.startsWith("com.baidu.")
        }.distinctBy { it.descriptor }
        val firstHelpers = urlHelperCalls(binders)
        val secondHelpers = urlHelperCalls(firstHelpers)
        val urlCallers = (binders + firstHelpers + secondHelpers).distinctBy { it.descriptor }
        val sourceUrls = urlCallers.flatMap { it.invokes }.filter {
            it.paramTypeNames.isEmpty() && !Modifier.isStatic(it.modifiers) &&
                it.declaredClassName == INFO && it.returnTypeName == "java.lang.String"
        }.distinctBy { it.descriptor }
        if (sourceUrls.isEmpty() || sourceUrls.size > 8) return@query null
        val methods = binders.map { JSONObject().put("name", it.methodName).put("arity", it.paramTypeNames.size) }
        JSONObject().put("bind", JSONArray(methods)).put("view", viewUrl.declaredClassName).put("info", imageInfo.methodName)
            .put("urls", JSONArray(sourceUrls.map { it.methodName })).toString().also { restore(it, cl) }
    }

    fun restore(encoded: String, cl: ClassLoader): NativeOfflineTrialPhotoBinding {
        val fields = JSONObject(encoded)
        val view = Class.forName(VIEW, false, cl)
        val data = Class.forName(DATA, false, cl)
        val info = Class.forName(INFO, false, cl)
        val urlView = Class.forName(fields.getString("view"), false, cl)
        require(urlView.isInterface || ImageView::class.java.isAssignableFrom(urlView))
        val methods = fields.getJSONArray("bind")
        require(methods.length() in 1..2)
        val binders = List(methods.length()) { index ->
            val entry = methods.getJSONObject(index)
            val types = listOf(data, ImageView::class.java, Int::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!)
            val parameterTypes = when (entry.getInt("arity")) {
                5 -> types
                6 -> types + Int::class.javaPrimitiveType!!
                else -> error("Unsupported archive picture binder")
            }
            view.getDeclaredMethod(entry.getString("name"), *parameterTypes.toTypedArray()).checked(Boolean::class.javaPrimitiveType!!)
        }
        require(binders.distinctBy(Method::getParameterCount).size == binders.size)
        val viewUrl = urlView.getMethod(URL_GETTER).checked(String::class.java, allowAbstract = urlView.isInterface)
        val imageInfo = data.getDeclaredMethod(fields.getString("info")).checked(info)
        val urls = fields.getJSONArray("urls")
        require(urls.length() in 1..8)
        val sources = List(urls.length()) { index -> info.getDeclaredMethod(urls.getString(index)).checked(String::class.java) }
        require(sources.distinct().size == sources.size)
        return NativeOfflineTrialPhotoBinding(binders, viewUrl, imageInfo, sources)
    }

    private fun Method.checked(result: Class<*>, allowAbstract: Boolean = false): Method = apply {
        require(!isBridge && !Modifier.isStatic(modifiers) && (allowAbstract || !Modifier.isAbstract(modifiers)) && returnType == result)
        isAccessible = true
    }
}
