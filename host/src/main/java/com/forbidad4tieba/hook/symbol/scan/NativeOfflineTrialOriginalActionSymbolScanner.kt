package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialOriginalAction
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Modifier
import org.json.JSONObject

internal object NativeOfflineTrialOriginalActionSymbolScanner {
    fun scan(loader: ClassLoader, logger: ScanLogger?): String? =
        ScanDexQueries.query("NativeOfflineTrial.OriginalAction", logger) { bridge ->
            val album = NativeOfflineTrialOriginalAction.ALBUM
            val pager = NativeOfflineTrialOriginalAction.GALLERY_PAGER
            val photo = NativeOfflineTrialOriginalAction.PHOTO
            val indexedMethods = bridge.getClassData(album)?.methods.orEmpty().filter { method ->
                method.paramTypeNames == listOf("int") && !Modifier.isStatic(method.modifiers) &&
                    method.invokes.any { invoked ->
                        invoked.methodName == "findViewWithTag" && invoked.returnTypeName == "android.view.View" &&
                            invoked.declaredClassName in setOf("android.view.View", "android.view.ViewGroup") &&
                            invoked.paramTypeNames == listOf("java.lang.Object")
                    }
            }
            val dispatcher = uniqueSemanticCandidate(
                "NativeOfflineTrial.OriginalAction.Click",
                indexedMethods.filter { method ->
                    method.returnTypeName == "void" && method.invokes.any { invoked ->
                            invoked.declaredClassName == photo && invoked.returnTypeName == "void" &&
                                invoked.paramTypeNames.isEmpty() && "original_img_down_tip" in invoked.usingStrings
                        } && method.callers.distinctBy { it.descriptor }.singleOrNull()?.let { caller ->
                            caller.methodName == "onClick" && caller.returnTypeName == "void" &&
                                caller.paramTypeNames.isEmpty() && !Modifier.isStatic(caller.modifiers)
                        } == true
                },
                logger,
            ) ?: return@query null
            val pagerField = uniqueSemanticCandidate(
                "NativeOfflineTrial.OriginalAction.Pager",
                dispatcher.usingFields.map { it.field }.filter {
                    it.declaredClassName == album && it.typeName == pager && !Modifier.isStatic(it.modifiers)
                }.distinctBy { it.descriptor },
                logger,
            ) ?: return@query null
            val label = uniqueSemanticCandidate(
                "NativeOfflineTrial.OriginalAction.Label",
                indexedMethods.filter { method ->
                    method.returnTypeName == "java.lang.String" &&
                        method.usingFields.any { it.field.descriptor == pagerField.descriptor } &&
                        method.invokes.any { invoked ->
                            invoked.declaredClassName == photo && invoked.methodName == "getmCheckOriginPicText" &&
                                invoked.returnTypeName == "java.lang.String" && invoked.paramTypeNames.isEmpty()
                        }
                },
                logger,
            )
            JSONObject().put("click", dispatcher.methodName).put("pager", pagerField.fieldName)
                .apply { label?.let { put("label", it.methodName) } }.toString()
                .also { NativeOfflineTrialOriginalAction(loader, it) }
        }
}
