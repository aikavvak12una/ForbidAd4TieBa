package com.forbidad4tieba.hook.symbol.scan

import android.content.Context
import android.os.Bundle
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.model.ForumTabBundleSymbols
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Modifier

/**
 * Resolves the FrsTemplateAdapter -> listener -> Fragment arguments Bundle field chain
 * so forum custom post filtering only runs on regular hot/latest tabs.
 */
internal object ForumTabBundleSymbolScanner {
    private const val TAG = "CustomPostCardBlockHook.ForumTabScope"
    private const val BUNDLE_TYPE = "android.os.Bundle"
    private const val VIEW_TYPE = "android.view.View"
    private const val LAYOUT_INFLATER_TYPE = "android.view.LayoutInflater"
    private const val VIEW_GROUP_TYPE = "android.view.ViewGroup"

    fun scan(context: Context, cl: ClassLoader, logger: ScanLogger?): String? =
        scanSubStep(TAG, logger, null) {
            val paths = listOfNotNull(context.applicationInfo?.sourceDir) +
                context.applicationInfo?.splitSourceDirs.orEmpty()
            val spec = HookSymbolScanSession.withDexKitBridge(paths, logger) {
                scan(it.bridge, logger)
            } ?: return@scanSubStep null
            check(restore(cl, spec) != null) { "forum tab bundle chain failed reflection validation" }
            spec
        }

    internal fun scan(bridge: DexKitBridge, logger: ScanLogger?): String? {
        val fragment = bridge.getClassData(StableTiebaHookPoints.FORUM_FEED_FRAGMENT_CLASS) ?: return null
        val templateAdapter = bridge.getClassData(StableTiebaHookPoints.TEMPLATE_ADAPTER_CLASS) ?: return null
        val onCreateView = selectUniqueScanCandidate(
            "$TAG.OnCreateView",
            fragment.methods.filter {
                !Modifier.isStatic(it.modifiers) &&
                    it.methodName == "onCreateView" &&
                    it.returnTypeName == VIEW_TYPE &&
                    it.paramTypeNames == listOf(LAYOUT_INFLATER_TYPE, VIEW_GROUP_TYPE, BUNDLE_TYPE)
            }.distinctBy { it.descriptor },
            logger,
        ) { it.descriptor } ?: return null

        val invokes = onCreateView.invokes.toList()
        val createsForumAdapter = invokes.any {
            it.isConstructor && it.declaredClassName == StableTiebaHookPoints.FORUM_TEMPLATE_ADAPTER_CLASS
        }
        if (!createsForumAdapter) return null

        val adapterOwners = setOf(
            StableTiebaHookPoints.TEMPLATE_ADAPTER_CLASS,
            StableTiebaHookPoints.FEED_TEMPLATE_ADAPTER_CLASS,
            StableTiebaHookPoints.FORUM_TEMPLATE_ADAPTER_CLASS,
        )
        val templateInstanceFields = templateAdapter.fields.filter { !Modifier.isStatic(it.modifiers) }
        val templateSetters = templateAdapter.methods.filter {
            !Modifier.isStatic(it.modifiers) && it.returnTypeName == "void" && it.paramCount == 1
        }

        val candidates = invokes.asSequence()
            .filter { it.isConstructor && it.paramTypeNames == listOf(BUNDLE_TYPE) }
            .map { it.declaredClassName }
            .distinct()
            .flatMap { holderName ->
                val holder = bridge.getClassData(holderName) ?: return@flatMap emptySequence()
                val bundleField = holder.fields
                    .filter { !Modifier.isStatic(it.modifiers) && it.typeName == BUNDLE_TYPE }
                    .singleOrNull()
                    ?: return@flatMap emptySequence()
                val holderInterfaces = holder.interfaces.map { it.name }.toSet()
                if (holderInterfaces.isEmpty()) return@flatMap emptySequence()

                invokes.asSequence()
                    .filter { call ->
                        !call.isConstructor &&
                            call.declaredClassName in adapterOwners &&
                            call.returnTypeName == "void" &&
                            call.paramCount == 1 &&
                            call.paramTypeNames[0] in holderInterfaces
                    }
                    .mapNotNull { call ->
                        val ifaceName = call.paramTypeNames[0]
                        val adapterField = templateInstanceFields
                            .filter { it.typeName == ifaceName }
                            .singleOrNull()
                            ?: return@mapNotNull null
                        val setterImpl = templateSetters.singleOrNull {
                            it.methodName == call.methodName && it.paramTypeNames == call.paramTypeNames
                        } ?: return@mapNotNull null
                        val writesField = setterImpl.usingFields.any { use ->
                            use.usingType.isWrite() &&
                                use.field.declaredClassName == StableTiebaHookPoints.TEMPLATE_ADAPTER_CLASS &&
                                use.field.name == adapterField.name
                        }
                        if (!writesField) return@mapNotNull null
                        "${adapterField.name}|$holderName|${bundleField.name}"
                    }
            }
            .distinct()
            .toList()

        return selectUniqueScanCandidate("$TAG.Chain", candidates, logger) { it }
    }

    fun restore(cl: ClassLoader, spec: String?): ForumTabBundleSymbols? {
        if (spec.isNullOrBlank()) return null
        val templateAdapterClass = ScanReflection.safeFindClass(StableTiebaHookPoints.TEMPLATE_ADAPTER_CLASS, cl)
            ?: return null
        return restore(templateAdapterClass, cl, spec)
    }

    internal fun restore(templateAdapterClass: Class<*>, cl: ClassLoader, spec: String?): ForumTabBundleSymbols? {
        if (spec.isNullOrBlank()) return null
        return scanSubStep("$TAG.Restore", null, null) {
            val parts = spec.split('|')
            if (parts.size != 3 || parts.any { it.isBlank() }) return@scanSubStep null
            val (listenerFieldName, holderClassName, bundleFieldName) = parts
            val listenerField = templateAdapterClass.declaredFields.singleOrNull {
                !Modifier.isStatic(it.modifiers) &&
                    it.name == listenerFieldName &&
                    it.type.isInterface
            } ?: return@scanSubStep null
            if (templateAdapterClass.declaredFields.count {
                    !Modifier.isStatic(it.modifiers) && it.type == listenerField.type
                } != 1
            ) {
                return@scanSubStep null
            }
            val holderClass = ScanReflection.safeFindClass(holderClassName, cl) ?: return@scanSubStep null
            if (!listenerField.type.isAssignableFrom(holderClass)) return@scanSubStep null
            val bundleField = holderClass.declaredFields.singleOrNull {
                !Modifier.isStatic(it.modifiers) &&
                    it.name == bundleFieldName &&
                    it.type == Bundle::class.java
            } ?: return@scanSubStep null
            if (holderClass.declaredFields.count {
                    !Modifier.isStatic(it.modifiers) && it.type == Bundle::class.java
                } != 1
            ) {
                return@scanSubStep null
            }
            listenerField.isAccessible = true
            bundleField.isAccessible = true
            ForumTabBundleSymbols(
                listenerField = listenerField,
                holderClass = holderClass,
                bundleField = bundleField,
            )
        }
    }

    fun isCacheValid(cl: ClassLoader, spec: String?): Boolean =
        spec == null || restore(cl, spec) != null
}
