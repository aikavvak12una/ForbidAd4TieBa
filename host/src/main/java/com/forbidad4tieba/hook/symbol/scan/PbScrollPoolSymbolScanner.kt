package com.forbidad4tieba.hook.symbol.scan

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import android.widget.TextView
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.contract.PbFloorPoolApi
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal data class PbScrollPoolScanResult(
    val tbListTextViewSetText: String? = null,
    val commentFloorInit: String? = null,
    val templateViewTypeLookup: String? = null,
)

internal object PbScrollPoolSymbolScanner {
    private const val METHOD_SET_TEXT = "setText"
    private const val CTOR_NAME = "<init>"
    private const val BUFFER_TYPE_CLASS = "android.widget.TextView\$BufferType"

    fun scan(cl: ClassLoader, logger: ScanLogger?): PbScrollPoolScanResult {
        val textViewMethods = ScanDexQueries.methods(StableTiebaHookPoints.TB_LIST_TEXT_VIEW_CLASS, logger)
        val tbListTextViewSetText = uniqueSemanticCandidate(
            "PbScrollPool.TbListTextViewSetText",
            textViewMethods.filter { candidate ->
                candidate.methodName == METHOD_SET_TEXT &&
                    isTextViewSetTextShape(candidate.modifiers, candidate.returnTypeName, candidate.paramTypeNames)
            },
            logger,
        )?.toValidatedDescriptor(cl) { method ->
            method.name == METHOD_SET_TEXT &&
                TextView::class.java.isAssignableFrom(method.declaringClass) &&
                isTextViewSetTextShape(method.modifiers, method.returnType.name, method.parameterTypes.map { it.name })
        }

        val commentFloorInit = scanSubStep("PbScrollPool.CommentFloorInit", logger, null) {
            val descriptor = "${StableTiebaHookPoints.PB_COMMENT_FLOOR_VIEW_CLASS}#$CTOR_NAME"
            restoreCommentFloorInit(cl, descriptor)
            restoreRecyclerViewPoolApi(cl)
            descriptor
        }

        val templateMethods = ScanDexQueries.methods(StableTiebaHookPoints.TEMPLATE_ADAPTER_CLASS, logger)
        val templateViewTypeLookup = uniqueSemanticCandidate(
            "PbScrollPool.TemplateViewTypeLookup",
            templateMethods.filter { candidate ->
                isTemplateViewTypeLookupShape(candidate.modifiers, candidate.returnTypeName, candidate.paramTypeNames) &&
                    candidate.calls("java.util.Map", "get") &&
                    candidate.calls("java.lang.Integer", "intValue")
            },
            logger,
        )?.toValidatedDescriptor(cl) { method ->
            isTemplateViewTypeLookupShape(method.modifiers, method.returnType.name, method.parameterTypes.map { it.name })
        }

        return PbScrollPoolScanResult(
            tbListTextViewSetText = tbListTextViewSetText,
            commentFloorInit = commentFloorInit,
            templateViewTypeLookup = templateViewTypeLookup,
        )
    }

    internal fun isTextViewSetTextShape(modifiers: Int, returnType: String, params: List<String>): Boolean =
        !Modifier.isStatic(modifiers) &&
            !Modifier.isAbstract(modifiers) &&
            returnType == "void" &&
            params.size == 2 &&
            params[0] == "java.lang.CharSequence" &&
            params[1] == BUFFER_TYPE_CLASS

    internal fun isTemplateViewTypeLookupShape(modifiers: Int, returnType: String, params: List<String>): Boolean =
        !Modifier.isStatic(modifiers) &&
            !Modifier.isAbstract(modifiers) &&
            returnType == "int" &&
            params.size == 1 &&
            params[0] == "java.lang.String"

    fun restoreTbListTextViewSetText(cl: ClassLoader, descriptor: String): Method {
        val (className, methodName) = parseDescriptor(descriptor)
        require(methodName == METHOD_SET_TEXT) { "Unexpected TbListTextView method: $descriptor" }
        val clazz = Class.forName(className, false, cl)
        check(TextView::class.java.isAssignableFrom(clazz)) { "Not a TextView subclass: $className" }
        return clazz.declaredMethods.singleOrNull { method ->
            method.name == METHOD_SET_TEXT &&
                isTextViewSetTextShape(method.modifiers, method.returnType.name, method.parameterTypes.map { it.name })
        }?.apply { isAccessible = true } ?: error("Invalid TbListTextView.setText target: $descriptor")
    }

    fun restoreCommentFloorInit(cl: ClassLoader, descriptor: String): Constructor<*> {
        val (className, memberName) = parseDescriptor(descriptor)
        require(memberName == CTOR_NAME) { "Unexpected CommentFloorView constructor: $descriptor" }
        val clazz = Class.forName(className, false, cl)
        check(ViewGroup::class.java.isAssignableFrom(clazz)) { "Not a ViewGroup subclass: $className" }
        return clazz.getDeclaredConstructor(Context::class.java, AttributeSet::class.java)
            .apply { isAccessible = true }
    }

    fun restoreTemplateViewTypeLookup(cl: ClassLoader, descriptor: String): Method {
        val (className, methodName) = parseDescriptor(descriptor)
        val clazz = Class.forName(className, false, cl)
        return clazz.declaredMethods.singleOrNull { method ->
            method.name == methodName &&
                isTemplateViewTypeLookupShape(method.modifiers, method.returnType.name, method.parameterTypes.map { it.name })
        }?.apply { isAccessible = true } ?: error("Invalid TemplateAdapter view-type lookup target: $descriptor")
    }

    fun restoreFloorPoolApi(
        cl: ClassLoader,
        commentFloorDescriptor: String,
        templateLookupDescriptor: String,
    ): PbFloorPoolApi {
        val ctor = restoreCommentFloorInit(cl, commentFloorDescriptor)
        val resolveViewType = restoreTemplateViewTypeLookup(cl, templateLookupDescriptor)
        val (rvClass, getPool, getAdapter, setMax) = restoreRecyclerViewPoolApi(cl)
        return PbFloorPoolApi(
            commentFloorCtor = ctor,
            recyclerViewClass = rvClass,
            getRecycledViewPool = getPool,
            getAdapter = getAdapter,
            setMaxRecycledViews = setMax,
            templateAdapterClass = resolveViewType.declaringClass,
            resolveViewType = resolveViewType,
        )
    }

    private data class RecyclerPoolApi(
        val recyclerViewClass: Class<*>,
        val getRecycledViewPool: Method,
        val getAdapter: Method,
        val setMaxRecycledViews: Method,
    )

    private fun restoreRecyclerViewPoolApi(cl: ClassLoader): RecyclerPoolApi {
        val rvClass = Class.forName(StableTiebaHookPoints.RECYCLER_VIEW_CLASS, false, cl)
        val poolClass = Class.forName(StableTiebaHookPoints.RECYCLER_VIEW_POOL_CLASS, false, cl)
        val getPool = rvClass.getMethod("getRecycledViewPool").apply { isAccessible = true }
        val getAdapter = rvClass.getMethod("getAdapter").apply { isAccessible = true }
        val setMax = poolClass.getMethod(
            "setMaxRecycledViews",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        ).apply { isAccessible = true }
        return RecyclerPoolApi(rvClass, getPool, getAdapter, setMax)
    }

    private fun org.luckypray.dexkit.result.MethodData.toValidatedDescriptor(
        cl: ClassLoader,
        validator: (Method) -> Boolean,
    ): String {
        val member = getMethodInstance(cl)
        check(validator(member)) { "Resolved method failed shape validation: ${member.declaringClass.name}#${member.name}" }
        return "${member.declaringClass.name}#${member.name}"
    }

    private fun parseDescriptor(descriptor: String): Pair<String, String> {
        val parts = descriptor.split('#')
        require(parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            "Malformed PB scroll pool descriptor: $descriptor"
        }
        return parts[0] to parts[1]
    }
}
