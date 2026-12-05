package com.forbidad4tieba.hook.symbol.model

import android.net.Uri
import android.widget.ImageView
import com.forbidad4tieba.hook.symbol.scan.ScanDexQueries
import com.forbidad4tieba.hook.symbol.scan.instanceFields
import com.forbidad4tieba.hook.symbol.scan.uniqueSemanticCandidate
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.json.JSONObject
import org.luckypray.dexkit.result.FieldUsingType

class NativeOfflineTrialImageAccess internal constructor(cl: ClassLoader, descriptor: String) {
    private val parsed = parseDescriptor(descriptor)
    private val image = cl.loadClass(IMAGE).asSubclass(ImageView::class.java)
    private val head = if (parsed.modernAvatar) cl.loadClass(MODERN_HEAD).asSubclass(image) else null
    val hasModernAvatar: Boolean get() = head != null
    val display = image.getDeclaredMethod(parsed.display, String::class.java).apply {
        require(returnType == Void.TYPE && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
        isAccessible = true
    }
    private val setUri = image.getDeclaredMethod(SET_URI, Uri::class.java, Any::class.java).apply {
        require(returnType == Void.TYPE && !Modifier.isStatic(modifiers))
    }
    private val controller = image.getMethod("setController", cl.loadClass("com.facebook.drawee.interfaces.DraweeController"))
        .apply { require(returnType == Void.TYPE && !Modifier.isStatic(modifiers)) }
    private val legacyImage: Class<out ImageView>? = parsed.legacyLoad?.let {
        cl.loadClass(LEGACY_IMAGE).asSubclass(ImageView::class.java)
    }
    private val legacyHead: Class<out ImageView>? = legacyImage?.let { base ->
        cl.loadClass(LEGACY_HEAD).asSubclass(base)
    }
    val legacyLoad: Method? = parsed.legacyLoad?.let { name ->
        val owner = requireNotNull(legacyImage)
        val uniqueId = cl.loadClass(UNIQUE_ID)
        val primitiveInt = Int::class.javaPrimitiveType!!
        val primitiveBoolean = Boolean::class.javaPrimitiveType!!
        owner.getDeclaredMethod(
            name,
            String::class.java,
            primitiveInt,
            primitiveInt,
            primitiveInt,
            primitiveBoolean,
            uniqueId,
            primitiveBoolean,
            primitiveBoolean,
        ).apply {
            require(returnType == Void.TYPE && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
            isAccessible = true
        }
    }
    private val legacyCancel: Method? = parsed.legacyCancel?.let { name ->
        requireNotNull(legacyImage).getDeclaredMethod(name).apply {
            require(returnType == Void.TYPE && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && !isBridge)
            isAccessible = true
        }
    }
    val legacyRefresh: Method? = legacyImage?.let { owner ->
        runCatching {
            owner.getMethod("refresh").takeIf {
                it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) && !Modifier.isAbstract(it.modifiers) && !it.isBridge
            }
        }.getOrNull()
    }
    private val legacySource = parsed.legacyType?.let {
        requireNotNull(legacyImage).getMethod("getImageUrl").apply {
            require(returnType == String::class.java && !Modifier.isStatic(modifiers))
        }
    }
    private val legacyType = parsed.legacyType?.let { name ->
        requireNotNull(legacyImage).getDeclaredField(name).apply {
            require(type == Int::class.javaPrimitiveType && !Modifier.isStatic(modifiers))
            isAccessible = true
        }
    }

    data class LegacyAvatar(val source: String, val resourceType: Int)

    fun legacyAvatar(view: ImageView): LegacyAvatar? {
        if (!isLegacyAvatar(view)) return null
        return legacyImage(view)
    }

    fun legacyImage(view: ImageView): LegacyAvatar? {
        if (legacyImage?.isInstance(view) != true) return null
        val type = legacyType ?: return null
        val source = legacySource?.invoke(view) as? String ?: return null
        return source.takeIf { it.isNotBlank() }?.let { LegacyAvatar(it, type.getInt(view)) }
    }

    fun isAvatar(view: ImageView): Boolean = head?.isInstance(view) == true

    fun isLegacyAvatar(view: ImageView): Boolean = legacyHead?.isInstance(view) == true

    fun accepts(view: ImageView): Boolean = image.isInstance(view)

    fun loadLocal(view: ImageView, uri: Uri) {
        setUri.invoke(view, uri, null)
    }

    fun clear(view: ImageView) { controller.invoke(view, null) }

    fun cancelLegacyLoad(view: ImageView) {
        val method = legacyCancel ?: return
        if (legacyImage?.isInstance(view) == true) {
            runCatching { method.invoke(view) }
        }
    }

    private data class Descriptor(
        val display: String,
        val modernAvatar: Boolean,
        val legacyLoad: String?,
        val legacyCancel: String?,
        val legacyType: String?,
    )

    internal companion object {
        private const val IMAGE = "com.baidu.tbadk.widget.image.TbImage"
        private const val MODERN_HEAD = "com.baidu.tbadk.widget.image.impl.HeadTbImage"
        private const val LEGACY_IMAGE = "com.baidu.tbadk.widget.TbImageView"
        private const val LEGACY_HEAD = "com.baidu.tbadk.core.view.HeadImageView"
        private const val UNIQUE_ID = "com.baidu.adp.BdUniqueId"
        private const val RESOURCE_LOADER = "com.baidu.adp.lib.resourceLoader.BdResourceLoader"
        private const val RESOURCE_CALLBACK = "com.baidu.adp.lib.resourceLoader.BdResourceCallback"
        private const val SET_URI = "setImageURI"
        private const val URI = "android.net.Uri"

        private fun parseDescriptor(raw: String): Descriptor {
            val trimmed = raw.trim()
            val json = JSONObject(trimmed)
            val display = json.getString("display")
            val legacyLoad = json.optString("legacyLoad").takeIf { it.isNotEmpty() }
            val legacyCancel = json.optString("legacyCancel").takeIf { it.isNotEmpty() }
            return Descriptor(display, json.getBoolean("modernAvatar"), legacyLoad, legacyCancel,
                json.optString("legacyType").takeIf { it.isNotEmpty() })
        }

        fun scan(cl: ClassLoader, logger: ScanLogger?): String? = ScanDexQueries.query("NativeOfflineTrial.ImageAccess", logger) { bridge ->
            val methods = bridge.getClassData(IMAGE)?.methods ?: return@query null
            val setUri = methods.singleOrNull { it.methodName == SET_URI && it.paramTypeNames == listOf(URI, "java.lang.Object") &&
                it.returnTypeName == "void" && !Modifier.isStatic(it.modifiers) } ?: return@query null
            val loadUri = setUri.invokes.filter {
                it.returnTypeName == "void" && it.paramTypeNames == listOf(URI) && !Modifier.isStatic(it.modifiers)
            }.distinctBy { it.descriptor }.singleOrNull() ?: return@query null
            val methodsWithStringSource = methods.filter { method ->
                method.returnTypeName == "void" && method.paramTypeNames == listOf("java.lang.String") &&
                    !Modifier.isStatic(method.modifiers) && method.invokes.any { it.descriptor == loadUri.descriptor }
            }
            val target = uniqueSemanticCandidate("NativeOfflineTrial.ImageAccess", methodsWithStringSource, logger) ?: return@query null
            fun hasSubtype(subtype: String, base: String): Boolean =
                generateSequence(bridge.getClassData(subtype)) { it.superClass }.drop(1).any { it.name == base }
            val legacyMethods = if (hasSubtype(LEGACY_HEAD, LEGACY_IMAGE)) bridge.getClassData(LEGACY_IMAGE)?.methods.orEmpty()
                else emptyList()
            val legacyLoadParams = listOf(
                "java.lang.String",
                "int",
                "int",
                "int",
                "boolean",
                UNIQUE_ID,
                "boolean",
                "boolean",
            )
            val legacyLoad = if (legacyMethods.isEmpty()) null else uniqueSemanticCandidate(
                "NativeOfflineTrial.ImageAccess.LegacyLoad",
                legacyMethods.filter { method ->
                    method.returnTypeName == "void" &&
                        method.paramTypeNames == legacyLoadParams &&
                        !Modifier.isStatic(method.modifiers) &&
                        method.invokes.any {
                            it.declaredClassName == RESOURCE_LOADER && it.methodName == "loadResourceHighPriority"
                        }
                },
                logger,
            )
            val legacyCancel = legacyLoad?.let { load ->
                val cancelParams = listOf("java.lang.String", "int", RESOURCE_CALLBACK)
                uniqueSemanticCandidate(
                    "NativeOfflineTrial.ImageAccess.LegacyCancel",
                    load.invokes.filter { method ->
                        method.declaredClassName == LEGACY_IMAGE && method.returnTypeName == "void" &&
                            method.paramTypeNames.isEmpty() && !Modifier.isStatic(method.modifiers) &&
                            method.invokes.any {
                                it.declaredClassName == RESOURCE_LOADER && it.methodName == "cancelLoad" &&
                                    it.returnTypeName == "void" && it.paramTypeNames == cancelParams &&
                                    !Modifier.isStatic(it.modifiers)
                            }
                    }.distinctBy { it.descriptor },
                    logger,
                )
            }
            val json = JSONObject().put("display", target.methodName).put("modernAvatar", hasSubtype(MODERN_HEAD, IMAGE))
            if (legacyLoad != null) {
                json.put("legacyLoad", legacyLoad.methodName)
                if (legacyCancel != null) {
                    json.put("legacyCancel", legacyCancel.methodName)
                    val type = uniqueSemanticCandidate("NativeOfflineTrial.ImageAccess.LegacyType",
                        legacyCancel.instanceFields(LEGACY_IMAGE, "int", FieldUsingType.Read), logger)
                    if (type != null) json.put("legacyType", type.fieldName)
                }
            }
            json.toString().also { NativeOfflineTrialImageAccess(cl, it) }
        }
    }

}
