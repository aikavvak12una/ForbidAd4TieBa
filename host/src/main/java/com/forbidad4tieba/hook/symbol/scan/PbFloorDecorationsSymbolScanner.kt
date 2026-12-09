package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal data class PbFloorDecorationsScanResult(
    val pendantDispatch: String? = null,
    val pendantDynamic: String? = null,
    val pendantStatic: String? = null,
    val pendantLayer: String? = null,
    val liveRingLottie: String? = null,
    val customHeadInit: String? = null,
    val themeBubbleV2: String? = null,
    val commentFloorBubble: String? = null,
    val threadSkin: String? = null,
)

internal object PbFloorDecorationsSymbolScanner {
    private val PENDANT_DISPATCH_STRINGS = listOf("photoView", "pendantView", "author")
    private const val METHOD_GET_PENDANT_DATA = "getPendantData"
    private const val METHOD_GET_BUBBLE_V2 = "getBubbleV2"
    private const val BUBBLE_GRADIENT_ORIENTATION = "TL_BR"
    private const val GLIDE_CLASS = "com.bumptech.glide.Glide"

    fun scan(cl: ClassLoader, logger: ScanLogger?): PbFloorDecorationsScanResult {
        val dispatchOwners = ScanDexQueries.classesUsingStrings(logger, "photoView", "pendantView", "author")
        val dispatchMethods = dispatchOwners.flatMap { ScanDexQueries.methods(it, logger) }
        val pendantDispatch = uniqueSemanticCandidate(
            "PbFloorDecorations.PendantDispatch",
            dispatchMethods.filter { candidate ->
                isPendantDispatchShape(candidate.modifiers, candidate.returnTypeName, candidate.paramTypeNames) &&
                    candidate.usingStrings.containsAll(PENDANT_DISPATCH_STRINGS) &&
                    (
                        candidate.calls(StableTiebaHookPoints.DATA_META_DATA_CLASS, METHOD_GET_PENDANT_DATA) ||
                            candidate.calls(StableTiebaHookPoints.CORE_META_DATA_CLASS, METHOD_GET_PENDANT_DATA)
                        )
            },
            logger,
        )?.toValidatedDescriptor(cl) { m ->
            isPendantDispatchShape(m.modifiers, m.returnType.name, m.parameterTypes.map { it.name })
        }

        val headPendantMethods = ScanDexQueries.methods(StableTiebaHookPoints.HEAD_PENDANT_VIEW_CLASS, logger)
        val pendantDynamic = uniqueSemanticCandidate(
            "PbFloorDecorations.PendantDynamic",
            headPendantMethods.filter { candidate ->
                isInstanceVoidSingleParamShape(
                    candidate.modifiers,
                    candidate.returnTypeName,
                    candidate.paramTypeNames,
                    "java.lang.String",
                ) &&
                    candidate.invokes.any { it.methodName == "newDraweeControllerBuilder" } &&
                    candidate.invokes.any { it.methodName == "setAutoPlayAnimations" }
            },
            logger,
        )?.toValidatedDescriptor(cl) { m ->
            isInstanceVoidSingleParamShape(m.modifiers, m.returnType.name, m.parameterTypes.map { it.name }, "java.lang.String")
        }

        val pendantStatic = uniqueSemanticCandidate(
            "PbFloorDecorations.PendantStatic",
            headPendantMethods.filter { candidate ->
                isInstanceVoidSingleParamShape(
                    candidate.modifiers,
                    candidate.returnTypeName,
                    candidate.paramTypeNames,
                    "java.lang.String",
                ) && candidate.calls(GLIDE_CLASS, "with")
            },
            logger,
        )?.toValidatedDescriptor(cl) { m ->
            isInstanceVoidSingleParamShape(m.modifiers, m.returnType.name, m.parameterTypes.map { it.name }, "java.lang.String")
        }

        val pendantLayer = uniqueSemanticCandidate(
            "PbFloorDecorations.PendantLayer",
            headPendantMethods.filter { candidate ->
                isInstanceVoidSingleParamShape(
                    candidate.modifiers,
                    candidate.returnTypeName,
                    candidate.paramTypeNames,
                    "java.util.List",
                ) &&
                    candidate.invokes.any { it.methodName == "isEmpty" } &&
                    candidate.invokes.any { it.methodName == "setVisibility" }
            },
            logger,
        )?.toValidatedDescriptor(cl) { m ->
            isInstanceVoidSingleParamShape(m.modifiers, m.returnType.name, m.parameterTypes.map { it.name }, "java.util.List")
        }

        val userViewMethods = ScanDexQueries.methods(StableTiebaHookPoints.PB_COMMENT_FLOOR_USER_VIEW_CLASS, logger)
        val liveRingLottie = uniqueSemanticCandidate(
            "PbFloorDecorations.LiveRingLottie",
            userViewMethods.filter { candidate ->
                isInstanceVoidSingleParamShape(
                    candidate.modifiers,
                    candidate.returnTypeName,
                    candidate.paramTypeNames,
                    "boolean",
                ) &&
                    candidate.invokes.any { it.methodName == "playAnimation" } &&
                    candidate.invokes.any { it.methodName == "cancelAnimation" } &&
                    candidate.invokes.any { it.methodName == "setRepeatCount" }
            },
            logger,
        )?.toValidatedDescriptor(cl) { m ->
            isInstanceVoidSingleParamShape(m.modifiers, m.returnType.name, m.parameterTypes.map { it.name }, "boolean")
        }

        val customHeadMethods = ScanDexQueries.methods(StableTiebaHookPoints.HEAD_CUSTOM_IMAGE_VIEW_CLASS, logger)
        val customHeadInit = uniqueSemanticCandidate(
            "PbFloorDecorations.CustomHeadInit",
            customHeadMethods.filter { candidate ->
                isInstanceVoidSingleParamShape(
                    candidate.modifiers,
                    candidate.returnTypeName,
                    candidate.paramTypeNames,
                    "android.content.Context",
                ) &&
                    candidate.invokes.any { it.methodName == "setLayerType" } &&
                    candidate.invokes.any { it.methodName == "setClipChildren" } &&
                    candidate.invokes.any { it.methodName == "setClipToPadding" }
            },
            logger,
        )?.toValidatedDescriptor(cl) { m ->
            isInstanceVoidSingleParamShape(
                m.modifiers,
                m.returnType.name,
                m.parameterTypes.map { it.name },
                "android.content.Context",
            )
        }

        val themeBubbleMethods = ScanDexQueries.methods(StableTiebaHookPoints.THEME_BUBBLE_DATA_CLASS, logger)
        val themeBubbleV2 = uniqueSemanticCandidate(
            "PbFloorDecorations.ThemeBubbleV2",
            themeBubbleMethods.filter { candidate ->
                candidate.methodName == METHOD_GET_BUBBLE_V2 &&
                    isThemeBubbleV2GetterShape(candidate.modifiers, candidate.returnTypeName, candidate.paramTypeNames)
            },
            logger,
        )?.toValidatedDescriptor(cl) { m ->
            m.name == METHOD_GET_BUBBLE_V2 &&
                isThemeBubbleV2GetterShape(m.modifiers, m.returnType.name, m.parameterTypes.map { it.name })
        }

        val contentViewMethods = ScanDexQueries.methods(StableTiebaHookPoints.PB_COMMENT_FLOOR_CONTENT_VIEW_CLASS, logger)
        val commentFloorBubble = uniqueSemanticCandidate(
            "PbFloorDecorations.CommentFloorBubble",
            contentViewMethods.filter { candidate ->
                isCommentFloorBubbleShape(candidate.modifiers, candidate.returnTypeName, candidate.paramTypeNames) &&
                    candidate.usingStrings.contains(BUBBLE_GRADIENT_ORIENTATION) &&
                    candidate.calls(StableTiebaHookPoints.THEME_BUBBLE_DATA_CLASS, METHOD_GET_BUBBLE_V2) &&
                    candidate.calls(GLIDE_CLASS, "with")
            },
            logger,
        )?.toValidatedDescriptor(cl) { m ->
            isCommentFloorBubbleShape(m.modifiers, m.returnType.name, m.parameterTypes.map { it.name })
        }

        val threadSkinMethods = ScanDexQueries.methods(StableTiebaHookPoints.PB_THREAD_SKIN_VIEW_CLASS, logger)
        val threadSkin = uniqueSemanticCandidate(
            "PbFloorDecorations.ThreadSkin",
            threadSkinMethods.filter { candidate ->
                candidate.methodName == StableTiebaHookPoints.METHOD_SET_DATA &&
                    isThreadSkinSetDataShape(candidate.modifiers, candidate.returnTypeName, candidate.paramTypeNames)
            },
            logger,
        )?.toValidatedDescriptor(cl) { m ->
            m.name == StableTiebaHookPoints.METHOD_SET_DATA &&
                isThreadSkinSetDataShape(m.modifiers, m.returnType.name, m.parameterTypes.map { it.name })
        }

        return PbFloorDecorationsScanResult(
            pendantDispatch = pendantDispatch,
            pendantDynamic = pendantDynamic,
            pendantStatic = pendantStatic,
            pendantLayer = pendantLayer,
            liveRingLottie = liveRingLottie,
            customHeadInit = customHeadInit,
            themeBubbleV2 = themeBubbleV2,
            commentFloorBubble = commentFloorBubble,
            threadSkin = threadSkin,
        )
    }

    internal fun isPendantDispatchShape(modifiers: Int, returnType: String, params: List<String>): Boolean =
        Modifier.isStatic(modifiers) &&
            !Modifier.isAbstract(modifiers) &&
            returnType == "void" &&
            params.size >= 3 &&
            params[0] == StableTiebaHookPoints.HEAD_IMAGE_VIEW_CLASS &&
            params[1] == StableTiebaHookPoints.HEAD_PENDANT_VIEW_CLASS &&
            params[2] == StableTiebaHookPoints.CORE_META_DATA_CLASS

    internal fun isInstanceVoidSingleParamShape(
        modifiers: Int,
        returnType: String,
        params: List<String>,
        expectedParam: String,
    ): Boolean = !Modifier.isStatic(modifiers) &&
        !Modifier.isAbstract(modifiers) &&
        returnType == "void" &&
        params.size == 1 &&
        params[0] == expectedParam

    internal fun isThemeBubbleV2GetterShape(modifiers: Int, returnType: String, params: List<String>): Boolean =
        !Modifier.isStatic(modifiers) &&
            !Modifier.isAbstract(modifiers) &&
            returnType != "void" &&
            params.isEmpty()

    internal fun isCommentFloorBubbleShape(modifiers: Int, returnType: String, params: List<String>): Boolean =
        !Modifier.isStatic(modifiers) &&
            !Modifier.isAbstract(modifiers) &&
            returnType == "void" &&
            params.size == 3 &&
            params[1] == "android.view.View" &&
            params[2] == "boolean"

    internal fun isThreadSkinSetDataShape(modifiers: Int, returnType: String, params: List<String>): Boolean =
        !Modifier.isStatic(modifiers) &&
            !Modifier.isAbstract(modifiers) &&
            returnType == "void" &&
            params.size == 3 &&
            params[0] == StableTiebaHookPoints.TB_PAGE_CONTEXT_CLASS &&
            params[1] == StableTiebaHookPoints.TBCLIENT_SKIN_INFO_CLASS

    fun restorePendantDispatch(cl: ClassLoader, descriptor: String): Method =
        restoreDescriptor(cl, descriptor) { method ->
            isPendantDispatchShape(method.modifiers, method.returnType.name, method.parameterTypes.map { it.name })
        }

    fun restoreInstanceSingleParam(cl: ClassLoader, descriptor: String, expectedParam: String): Method =
        restoreDescriptor(cl, descriptor) { method ->
            isInstanceVoidSingleParamShape(
                method.modifiers,
                method.returnType.name,
                method.parameterTypes.map { it.name },
                expectedParam,
            )
        }

    fun restoreThemeBubbleV2(cl: ClassLoader, descriptor: String): Method =
        restoreDescriptor(cl, descriptor) { method ->
            method.name == METHOD_GET_BUBBLE_V2 &&
                isThemeBubbleV2GetterShape(method.modifiers, method.returnType.name, method.parameterTypes.map { it.name })
        }

    fun restoreCommentFloorBubble(cl: ClassLoader, descriptor: String): Method =
        restoreDescriptor(cl, descriptor) { method ->
            isCommentFloorBubbleShape(method.modifiers, method.returnType.name, method.parameterTypes.map { it.name })
        }

    fun restoreThreadSkin(cl: ClassLoader, descriptor: String): Method =
        restoreDescriptor(cl, descriptor) { method ->
            method.name == StableTiebaHookPoints.METHOD_SET_DATA &&
                isThreadSkinSetDataShape(method.modifiers, method.returnType.name, method.parameterTypes.map { it.name })
        }

    fun restoreMetaDataPendantGetter(
        cl: ClassLoader,
        className: String = StableTiebaHookPoints.CORE_META_DATA_CLASS,
    ): Method {
        val metaDataClass = Class.forName(className, false, cl)
        val getter = metaDataClass.getMethod(METHOD_GET_PENDANT_DATA)
        check(
            !Modifier.isStatic(getter.modifiers) &&
                !Modifier.isAbstract(getter.modifiers) &&
                getter.returnType != Void.TYPE,
        ) { "Invalid MetaData pendant getter: ${metaDataClass.name}#${getter.name}" }
        getter.isAccessible = true
        return getter
    }

    private fun org.luckypray.dexkit.result.MethodData.toValidatedDescriptor(
        cl: ClassLoader,
        validator: (Method) -> Boolean,
    ): String {
        val member = getMethodInstance(cl)
        check(validator(member)) { "Resolved method failed shape validation: ${member.declaringClass.name}#${member.name}" }
        return "${member.declaringClass.name}#${member.name}"
    }

    private fun restoreDescriptor(
        cl: ClassLoader,
        descriptor: String,
        validator: (Method) -> Boolean,
    ): Method {
        val parts = descriptor.split('#')
        require(parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank())
        return Class.forName(parts[0], false, cl).declaredMethods.singleOrNull { method ->
            method.name == parts[1] && validator(method)
        }?.apply { isAccessible = true } ?: error("Invalid PB floor decoration target: $descriptor")
    }
}
