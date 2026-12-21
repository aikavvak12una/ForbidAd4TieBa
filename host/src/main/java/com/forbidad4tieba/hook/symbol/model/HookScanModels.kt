package com.forbidad4tieba.hook.symbol.model

internal data class PbFirstFloorRecommendInsertScanSymbols(
    val className: String? = null,
    val methodName: String? = null,
)

internal data class TypeAdapterDataFilterScanSymbols(
    val typeAdapterSetDataMethod: String? = null,
    val recyclerViewTypeAdapterSetDataMethod: String? = null,
    val dataItemClass: String? = null,
    val dataGetTypeMethod: String? = null,
)

internal data class HomeBottomEasterEggAdScanSymbols(
    val parserClass: String? = null,
    val parserMethod: String? = null,
)

internal data class HomeHeaderScanSymbols(
    val searchBoxViewClass: String? = null,
    val searchBoxSetHintMethod: String? = null,
    val homeSearchBoxOwnerClass: String? = null,
    val homeSearchBoxInitMethod: String? = null,
    val homeSearchBoxGetterMethod: String? = null,
    val homeRightSlotClass: String? = null,
    val homeRightSlotStateMethods: List<String>? = null,
)

internal data class HomeTabScanSymbols(
    val tabClass: String? = null,
    val rebuildMethod: String? = null,
    val listField: String? = null,
    val parseMethod: String? = null,
)

internal data class RecommendCardNestedDataCandidate(
    val bindMethodName: String,
    val stateClassName: String,
    val nestedDataMethodName: String,
    val nestedDataClassName: String,
    val listFieldName: String,
)

internal data class DexFreeCopyMethodMatch(
    val ownerClassName: String,
    val methodName: String,
    val returnTypeName: String,
    val parameterTypeNames: List<String>,
    val postDataIntNoArgMethodSpecs: List<String> = emptyList(),
)

internal data class DexFreeCopyTitleMatch(
    val ownerClassName: String,
    val bindMethodSpecs: List<String>,
    val textFieldName: String,
    val pageDataClassName: String,
    val postDataMethodSpec: String,
    val postDataIntNoArgMethodSpecs: List<String>,
    val evidence: String,
)

internal data class InputMemeBarScanSymbols(
    val controllerClass: String? = null,
    val enableMethod: String? = null,
)

internal data class DexHomeCacheRestoreMatch(
    val ownerMethodName: String,
    val evidence: String,
)

internal data class DexOriginalImageMethodsMatch(
    val primaryReadyMethod: String?,
    val triggerMethod: String,
    val directStartMethod: String?,
    val evidence: String,
)

internal data class DexPbLikeAgreeClickMatch(
    val ownerMethodName: String,
    val score: Int,
    val evidence: String,
)

internal data class DexPbDoubleClickMethodMatch(
    val ownerClassName: String,
    val methodName: String,
)

internal data class DexGameFloatingBarMatch(
    val controllerClassName: String,
    val showMethodName: String,
    val floatingBarFieldName: String?,
    val score: Int,
    val evidence: String,
)

internal data class TargetAppVersionInfo(
    val versionCode: Long,
    val versionName: String?,
)
