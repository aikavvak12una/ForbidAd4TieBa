package com.forbidad4tieba.hook.symbol.scan

import android.view.GestureDetector
import android.view.MotionEvent
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.model.DexPbDoubleClickMethodMatch
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.ArrayDeque

/** DexKit-only semantic discovery for every PB double-click like entry point. */
internal object PbDoubleClickLikeDexScanner {
    private const val TAG = "PbDisableDoubleClickLikeHook"
    private const val PB_DOUBLE_CLICK_TRACE = "double_click"
    private const val MAX_LEGACY_DOUBLE_CLICK_CALLER_DEPTH = 8

    private val pageBrowserOwners = StableTiebaHookPoints.PB_PAGE_BROWSER_DOUBLE_CLICK_OWNERS

    fun scanNativeMethods(
        sourcePaths: List<String>,
        logger: ScanLogger?,
    ): List<DexPbDoubleClickMethodMatch> = withBridge(
        sourcePaths,
        logger,
        "NativeDex",
        emptyList(),
    ) { bridge ->
        findNativeCandidates(bridge, logger)
            .mapNotNull { method ->
                val createsAnimation = method.invokes.any { invoked ->
                    invoked.isConstructor &&
                        invoked.declaredClassName == StableTiebaHookPoints.PB_FIRST_FLOOR_DOUBLE_CLICK_ANIMATION_CLASS
                }
                if (!createsAnimation) return@mapNotNull null
                DexPbDoubleClickMethodMatch(
                    ownerClassName = method.declaredClassName,
                    methodName = method.methodName,
                )
            }
            .distinctBy { it.ownerClassName + "#" + it.methodName }
            .sortedWith(
                compareBy<DexPbDoubleClickMethodMatch> { it.ownerClassName }
                    .thenBy { it.methodName },
            )
    }

    fun scanLegacyMethods(
        sourcePaths: List<String>,
        logger: ScanLogger?,
    ): List<DexPbDoubleClickMethodMatch> = withBridge(
        sourcePaths,
        logger,
        "LegacyDex",
        emptyList(),
    ) { bridge ->
        val agreeSource = MethodMatcher.create()
            .declaredClass(StableTiebaHookPoints.AGREE_VIEW_CLASS)
            .name(StableTiebaHookPoints.METHOD_SET_AGREE_SOURCE)
            .returnType("void")
            .paramTypes("int")
        val agreeData = MethodMatcher.create()
            .declaredClass(StableTiebaHookPoints.AGREE_VIEW_CLASS)
            .name(StableTiebaHookPoints.METHOD_GET_DATA)
            .returnType(StableTiebaHookPoints.AGREE_DATA_CLASS)
            .paramTypes()

        val candidates = findLegacyCandidates(bridge, agreeSource, agreeData, logger)
        candidates.mapNotNull { method ->
            val invokes = method.invokes
            val hasAgreeAction = invokes.any { invoked ->
                invoked.declaredClassName == StableTiebaHookPoints.AGREE_VIEW_CLASS &&
                    invoked.returnTypeName == "void" &&
                    invoked.paramTypeNames.isEmpty()
            }
            val hasAgreeSource = invokes.any { invoked ->
                invoked.declaredClassName == StableTiebaHookPoints.AGREE_VIEW_CLASS &&
                    invoked.methodName == StableTiebaHookPoints.METHOD_SET_AGREE_SOURCE &&
                    invoked.paramTypeNames == listOf("int")
            }
            val hasAgreeData = invokes.any { invoked ->
                invoked.declaredClassName == StableTiebaHookPoints.AGREE_VIEW_CLASS &&
                    invoked.methodName == StableTiebaHookPoints.METHOD_GET_DATA &&
                    invoked.returnTypeName == StableTiebaHookPoints.AGREE_DATA_CLASS &&
                    invoked.paramTypeNames.isEmpty()
            }
            val hasViewTag = invokes.any { invoked ->
                invoked.declaredClassName == "android.view.View" && invoked.methodName == "getTag"
            }
            if (!hasAgreeAction || !hasAgreeSource || !hasAgreeData || !hasViewTag) {
                return@mapNotNull null
            }
            if (!isCalledFromDoubleTap(bridge, method, logger)) {
                return@mapNotNull null
            }
            DexPbDoubleClickMethodMatch(
                ownerClassName = method.declaredClassName,
                methodName = method.methodName,
            )
        }
            .distinctBy { it.ownerClassName + "#" + it.methodName }
            .sortedWith(
                compareBy<DexPbDoubleClickMethodMatch> { it.ownerClassName }
                    .thenBy { it.methodName },
            )
    }

    fun scanPageBrowserMethods(
        sourcePaths: List<String>,
        logger: ScanLogger?,
    ): List<DexPbDoubleClickMethodMatch> = withBridge(
        sourcePaths,
        logger,
        "PageBrowserDex",
        emptyList(),
    ) { bridge ->
        val candidates = scanSubStep(
            "$TAG.PageBrowserDex.Query",
            logger,
            emptyList<MethodData>(),
        ) {
            bridge.findMethod(
                FindMethod.create()
                    .searchPackages(StableTiebaHookPoints.PB_COMMENT_FLOOR_VIEW_CLASS.substringBeforeLast('.'))
                    .matcher(
                        MethodMatcher.create()
                            .name("onDoubleTap")
                            .returnType("boolean")
                            .paramTypes(MotionEvent::class.java.name),
                    ),
            ).toList()
        }

        val matchesByOwner = candidates.mapNotNull { method ->
            if (
                method.methodName != "onDoubleTap" ||
                method.returnTypeName != "boolean" ||
                method.paramTypeNames != listOf(MotionEvent::class.java.name) ||
                Modifier.isStatic(method.modifiers)
            ) {
                return@mapNotNull null
            }
            val hostClass = bridge.getClassData(method.declaredClassName) ?: return@mapNotNull null
            if (hostClass.superClass?.name != GestureDetector.SimpleOnGestureListener::class.java.name) {
                return@mapNotNull null
            }
            val ownerName = pageBrowserOwners.singleOrNull { owner ->
                hostClass.fields.any { field ->
                    !Modifier.isStatic(field.modifiers) && field.typeName == owner
                } && method.invokes.any { invoke -> invoke.declaredClassName == owner }
            } ?: return@mapNotNull null
            ownerName to method
        }.groupBy({ it.first }, { it.second })

        pageBrowserOwners.mapNotNull { ownerName ->
            val method = uniqueSemanticCandidate(
                "$TAG.PageBrowserDex.$ownerName",
                matchesByOwner[ownerName].orEmpty().distinctBy { it.descriptor },
                logger,
            ) ?: return@mapNotNull null
            DexPbDoubleClickMethodMatch(
                ownerClassName = method.declaredClassName,
                methodName = method.methodName,
            )
        }
    }

    fun scanPageBrowserImageMethods(
        sourcePaths: List<String>,
        logger: ScanLogger?,
    ): List<DexPbDoubleClickMethodMatch> = withBridge(
        sourcePaths,
        logger,
        "PageBrowserImageDex",
        emptyList(),
    ) { bridge ->
        val ownerName = StableTiebaHookPoints.PB_COMMENT_FLOOR_CONTENT_VIEW_CLASS
        val candidates = scanSubStep(
            "$TAG.PageBrowserImageDex.Query",
            logger,
            emptyList<MethodData>(),
        ) {
            bridge.findMethod(
                FindMethod.create()
                    .searchPackages(ownerName.substringBeforeLast('.'))
                    .matcher(
                        MethodMatcher.create()
                            .returnType("boolean")
                            .paramTypes("android.view.View", MotionEvent::class.java.name),
                    ),
            ).toList()
        }

        val matches = candidates.filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                method.invokes.any { invoke -> invoke.declaredClassName == ownerName } &&
                bridge.getClassData(method.declaredClassName)?.fields?.any { field ->
                    !Modifier.isStatic(field.modifiers) && field.typeName == ownerName
                } == true &&
                callersIncludingOverriddenAncestors(bridge, method).any { caller ->
                    isDoubleTapCallback(bridge, caller)
                }
        }.distinctBy { it.descriptor }

        val matched = uniqueSemanticCandidate(
            "$TAG.PageBrowserImageDex.$ownerName",
            matches,
            logger,
        ) ?: return@withBridge emptyList()
        listOf(
            DexPbDoubleClickMethodMatch(
                ownerClassName = matched.declaredClassName,
                methodName = matched.methodName,
            ),
        )
    }

    fun webPageFinishedListenerClasses(
        sourcePaths: List<String>,
        method: Method,
        logger: ScanLogger?,
    ): List<String> = withBridge(
        sourcePaths,
        logger,
        "PageFinishedCallbackDex",
        emptyList(),
    ) { bridge ->
        val target = bridge.getMethodData(method) ?: return@withBridge emptyList()
        target.callers.filter { caller ->
            caller.methodName == "onPageFinished" &&
                caller.returnTypeName == "void" &&
                caller.paramTypeNames == listOf(
                    android.webkit.WebView::class.java.name,
                    String::class.java.name,
                ) &&
                caller.invokes.any { invoke -> invoke.descriptor == target.descriptor } &&
                caller.usingFields.any { usage ->
                    val field = usage.field
                    field.declaredClassName == caller.declaredClassName &&
                        field.typeName == method.declaringClass.name &&
                        !Modifier.isStatic(field.modifiers)
                }
        }.map { it.declaredClassName }.distinct()
    }

    private fun findLegacyCandidates(
        bridge: DexKitBridge,
        agreeSource: MethodMatcher,
        agreeData: MethodMatcher,
        logger: ScanLogger?,
    ): List<MethodData> = scanSubStep(
        "$TAG.LegacyDex.Query",
        logger,
        emptyList<MethodData>(),
    ) {
        bridge.findMethod(
            FindMethod.create()
                .searchPackages("com.baidu.tieba")
                .matcher(
                    MethodMatcher.create()
                        .returnType("void")
                        .paramTypes("android.view.View")
                        .addInvoke(agreeSource)
                        .addInvoke(agreeData),
                ),
        ).toList()
    }

    private fun isCalledFromDoubleTap(
        bridge: DexKitBridge,
        method: MethodData,
        logger: ScanLogger?,
    ): Boolean = scanSubStep(
        "$TAG.LegacyDex.DoubleTapCallers.${method.descriptor}",
        logger,
        false,
    ) {
        val pending = ArrayDeque<Pair<MethodData, Int>>()
        val shortestDepth = HashMap<String, Int>()
        pending.addLast(method to 0)
        var foundDoubleTapCallback = false
        var foundUnresolvedCaller = false

        while (pending.isNotEmpty()) {
            val (current, depth) = pending.removeFirst()
            val previousDepth = shortestDepth[current.descriptor]
            if (previousDepth != null && previousDepth <= depth) continue
            shortestDepth[current.descriptor] = depth
            if (depth >= MAX_LEGACY_DOUBLE_CLICK_CALLER_DEPTH) {
                foundUnresolvedCaller = true
                continue
            }

            val callers = callersIncludingOverriddenAncestors(bridge, current)
            if (callers.isEmpty()) {
                foundUnresolvedCaller = true
                continue
            }
            for (caller in callers) {
                if (isDoubleTapCallback(bridge, caller)) {
                    foundDoubleTapCallback = true
                } else {
                    pending.addLast(caller to depth + 1)
                }
            }
        }
        foundDoubleTapCallback && !foundUnresolvedCaller
    }

    /** DexKit's direct caller graph stops at virtual methods declared by a base class or interface. */
    private fun callersIncludingOverriddenAncestors(
        bridge: DexKitBridge,
        method: MethodData,
    ): List<MethodData> {
        val callers = ArrayList(method.callers)
        if (Modifier.isStatic(method.modifiers) || Modifier.isPrivate(method.modifiers)) return callers

        val pendingOwners = ArrayDeque<String>()
        val visitedOwners = HashSet<String>()
        val owner = bridge.getClassData(method.declaredClassName) ?: return callers
        owner.superClass?.name?.let(pendingOwners::addLast)
        owner.interfaces.forEach { parent -> pendingOwners.addLast(parent.name) }

        while (pendingOwners.isNotEmpty()) {
            val ownerName = pendingOwners.removeFirst()
            if (
                (!ownerName.startsWith("com.baidu.tieba.") && !ownerName.startsWith("com.baidu.tbadk.")) ||
                !visitedOwners.add(ownerName)
            ) {
                continue
            }
            val parent = bridge.getClassData(ownerName) ?: continue
            parent.methods.forEach { declaration ->
                if (
                    declaration.methodName == method.methodName &&
                    declaration.returnTypeName == method.returnTypeName &&
                    declaration.paramTypeNames == method.paramTypeNames &&
                    isOverriddenDeclaration(declaration, method.declaredClassName)
                ) {
                    callers.addAll(declaration.callers)
                }
            }
            parent.superClass?.name?.let(pendingOwners::addLast)
            parent.interfaces.forEach { ancestor -> pendingOwners.addLast(ancestor.name) }
        }
        return callers.distinctBy { it.descriptor }
    }

    private fun isOverriddenDeclaration(declaration: MethodData, implementationClassName: String): Boolean {
        if (
            Modifier.isStatic(declaration.modifiers) ||
            Modifier.isPrivate(declaration.modifiers) ||
            Modifier.isFinal(declaration.modifiers)
        ) {
            return false
        }
        if (Modifier.isPublic(declaration.modifiers) || Modifier.isProtected(declaration.modifiers)) {
            return true
        }
        return declaration.declaredClassName.substringBeforeLast('.') ==
            implementationClassName.substringBeforeLast('.')
    }

    private fun isDoubleTapCallback(bridge: DexKitBridge, method: MethodData): Boolean {
        if (
            method.methodName != "onDoubleTap" ||
            method.returnTypeName != "boolean" ||
            method.paramTypeNames != listOf(MotionEvent::class.java.name) ||
            Modifier.isStatic(method.modifiers) ||
            Modifier.isAbstract(method.modifiers)
        ) {
            return false
        }
        val owner = bridge.getClassData(method.declaredClassName) ?: return false
        return owner.interfaces.any { it.name == GestureDetector.OnDoubleTapListener::class.java.name } ||
            owner.superClass?.name == GestureDetector.SimpleOnGestureListener::class.java.name
    }

    private fun findNativeCandidates(
        bridge: DexKitBridge,
        logger: ScanLogger?,
    ): List<MethodData> = scanSubStep(
        "$TAG.NativeDoubleClick.Query",
        logger,
        emptyList<MethodData>(),
    ) {
        bridge.findMethod(
            FindMethod.create()
                .searchPackages("com.baidu.tieba")
                .matcher(
                    MethodMatcher.create()
                        .returnType("void")
                        .paramTypes("int", "int", "boolean")
                        .addEqString(PB_DOUBLE_CLICK_TRACE),
                ),
        ).toList()
    }

    private fun <T> withBridge(
        sourcePaths: List<String>,
        logger: ScanLogger?,
        tag: String,
        fallback: T,
        block: (DexKitBridge) -> T,
    ): T = scanSubStep("$TAG.$tag", logger, fallback) {
        HookSymbolScanSession.withDexKitBridge(sourcePaths, logger) { block(it.bridge) } ?: fallback
    }
}
