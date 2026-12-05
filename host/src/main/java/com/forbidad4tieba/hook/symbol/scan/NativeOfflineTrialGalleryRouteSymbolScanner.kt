package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialGalleryRoute
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData

internal object NativeOfflineTrialGalleryRouteSymbolScanner {
    private const val TAG = "NativeOfflineTrial.GalleryRoute"
    private const val INTENT = "android.content.Intent"
    private const val INTENT_CONFIG = "com.baidu.tbadk.core.frameworkData.IntentConfig"

    fun scan(loader: ClassLoader, logger: ScanLogger?): String? = ScanDexQueries.query(TAG, logger) { bridge ->
        val candidates = bridge.findMethod(
            FindMethod.create().searchPackages("com.baidu.tieba", "com.baidu.tbadk").matcher(
                MethodMatcher.create().paramTypes(NativeOfflineTrialGalleryRoute.MESSAGE)
                    .returnType(NativeOfflineTrialGalleryRoute.RESPONSE)
                    .usingStrings(listOf("is_data_valid", "data_valid"), StringMatchType.Equals),
            ),
        ).filter { candidate ->
            val calls = candidate.invokes
            calls.any { it.matches(NativeOfflineTrialGalleryRoute.MESSAGE, "getData", "java.lang.Object") } &&
                calls.any { it.matches(INTENT_CONFIG, "getIntent", INTENT) } &&
                calls.any { it.matches(INTENT, "getStringExtra", "java.lang.String", "java.lang.String") } &&
                calls.any { it.matches(INTENT_CONFIG, "startActivityForRemote", "void", "java.lang.Class") } &&
                calls.any { it.matches(INTENT_CONFIG, "startActivityForResultForRemote", "void", "int", "java.lang.Class") }
        }.distinctBy { it.descriptor }
        val candidate = uniqueSemanticCandidate(TAG, candidates, logger) ?: return@query null
        candidate.declaredClassName.takeIf { owner ->
            val restored = NativeOfflineTrialGalleryRoute(loader, owner).method
            restored == candidate.getMethodInstance(loader)
        }
    }

    private fun MethodData.matches(owner: String, name: String, result: String, vararg params: String): Boolean =
        declaredClassName == owner && methodName == name && returnTypeName == result && paramTypeNames == params.toList()
}
