package com.forbidad4tieba.hook.symbol.model

import android.os.Bundle
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method

data class SettingsMenuSymbols(
    val initMethod: Method,
    val containerField: Field,
)

data class FreeCopyPopupSymbols(
    val menuClass: Class<*>,
    val contentViewMethod: Method,
    val textField: Field,
)

data class FreeCopyNativeSymbols(
    val postDataClass: Class<*>,
    val copyMethod: Method,
    val postParseMethod: Method?,
    val subPostParseMethod: Method?,
    val postTitleField: Field?,
    val postFloorField: Field?,
    val subPostTitleField: Field?,
    val subPostFloorField: Field?,
    val postFloorMethod: Method?,
    val richTextViewClass: Class<*>?,
    val longPressMethods: List<Method>,
    val titleBindMethods: List<Method>,
    val titleContainerField: Field?,
    val titleTextField: Field?,
    val titlePostDataMethod: Method?,
    val webViewBindMethod: Method?,
    val webViewGetterMethod: Method?,
    val innerWebViewGetterMethod: Method?,
    val webViewPageDataGetterMethod: Method?,
    val webViewFirstFloorPostGetterMethod: Method?,
    val clipboardWriteMethods: List<Method>,
)

data class PlainUrlClickableSpanSymbols(
    val spanClass: Class<*>,
    val onClickMethods: List<Method>,
    val typeField: Field,
    val urlField: Field,
    val textField: Field,
)

data class PlainUrlMessageDispatchSymbols(
    val messageManagerClass: Class<*>,
    val dispatchMethod: Method,
    val responsedMessageClass: Class<*>,
    val getCmdMethod: Method,
    val customResponsedMessageClass: Class<*>,
    val getDataMethod: Method,
    val applicationClass: Class<*>,
    val getInstMethod: Method,
    val dataSymbols: PlainUrlMessageDataSymbols,
)

data class PlainUrlMessageDataSymbols(
    val dataClass: Class<*>,
    val typeField: Field,
    val urlField: Field,
    val textField: Field,
)

data class PlainUrlBrowserHelperSymbols(
    val browserHelperClass: Class<*>,
    val startWebActivityMethods: List<Method>,
)

data class PrivateReadReceiptSymbols(
    val modelClass: Class<*>,
    val modelReadDispatchMethod: Method,
    val processAckMethod: Method,
    val responseErrorMethod: Method,
    val messageManagerGetInstanceMethod: Method,
    val messageManagerGetSocketClientMethod: Method,
    val messageManagerSendMethod: Method,
    val socketDuplicateCheckMethod: Method,
    val requestConstructor: Constructor<*>,
    val requestMessageClass: Class<*>,
    val requestMsgIdField: Field,
    val requestToUidField: Field,
    val modelDataField: Field,
    val pageDataChatListMethod: Method,
    val chatMessageMsgIdMethod: Method,
    val chatMessageUserIdMethod: Method,
    val currentAccountMethod: Method,
)

data class MountCardLinkLayoutSymbols(
    val layoutClass: Class<*>,
    val onClickMethod: Method,
    val dataField: Field,
    val getUrlMethod: Method,
)

data class ShareTrackingParamCleanerSymbols(
    val buildUrlMethod: Method,
)

data class ImageViewerNativeShareSymbols(
    val customMessageClass: Class<*>,
    val shareDialogConfigClass: Class<*>,
    val sendMessageMethod: Method,
    val customMessageGetDataMethod: Method,
    val isImageViewerDialogField: Field,
    val shareItemField: Field,
    val addOutsideTextViewMethod: Method,
    val getRequestDataMethod: Method,
    val setRequestDataMethod: Method,
    val getContextMethod: Method,
    val shareItemTitleField: Field?,
    val shareItemContentField: Field?,
    val shareItemLinkUrlField: Field?,
    val shareItemImageUriField: Field?,
    val shareItemImageUrlField: Field?,
    val shareItemLocalFileField: Field?,
    val itemNameByResMethod: Method,
    val itemNameByTextMethod: Method,
    val fileProviderGetUriMethod: Method,
    val shareIconResId: Int,
    val shareDialogConfigImageUrlDataField: Field? = null,
    val imageUrlDataOriginalUrlField: Field? = null,
    val imageUrlDataImageUrlField: Field? = null,
    val tbMd5Method: Method? = null,
    val storageFileGetInstanceMethod: Method? = null,
    val storageFileGetDirectoryNameMethod: Method? = null,
)

data class EnterForumWebSymbols(
    val sourceGetUrlMethod: Method?,
    val webLoadMethod: Method,
    val webViewField: Field,
    val setForceCommonMethod: Method,
)

data class ForumNativeTopShiftSymbols(
    val initScrollMethod: Method,
    val smoothInitGetterMethod: Method,
    val setupMethod: Method,
    val maxScrollGetterMethod: Method,
)

data class HomeTopBarRightSlotSymbols(
    val slotClass: Class<*>,
    val stateMethods: List<Method>,
    val searchIconViewMethod: Method,
    val gameIconViewMethod: Method,
    val topBarTipMethod: Method,
    val redDotViewMethod: Method,
)

data class HomeSearchBoxSymbols(
    val ownerInitMethod: Method,
    val ownerGetterMethod: Method,
)

data class SearchBoxTextAdSymbols(
    val setHintMethod: Method,
    val ownerInitMethod: Method,
    val ownerGetterMethod: Method,
)

data class AutoRefreshSymbols(
    val flow: HomeRefreshFlowSymbols,
    val cacheRestoreMethod: Method,
)

data class AutoLoadMoreSymbols(
    val ubsMethod: Method?,
    val configMethod: Method?,
)

data class HomeTabResolvedSymbols(
    val hostClass: Class<*>,
    val rebuildMethod: Method,
    val listField: Field,
    val parseMethod: Method?,
    val item: HomeTabItemTargets,
)

data class HomeTabItemTargets(
    val type: Class<*>,
    val constructor: Constructor<*>?,
    val typeField: Field,
    val codeField: Field,
    val nameField: Field,
    val urlField: Field,
    val mainSetter: Method?,
    val mainIntField: Field?,
    val mainBooleanField: Field?,
)

data class PbFallingAdSymbols(
    val targetClass: Class<*>,
    val initMethod: Method?,
    val showMethod: Method?,
    val clearMethod: Method?,
)

data class PbEarlyAdBlockMethodSymbols(
    val method: Method,
    val returnsSparseArray: Boolean,
)

data class PbEarlyAdBlockSymbols(
    val targetClass: Class<*>,
    val methods: List<PbEarlyAdBlockMethodSymbols>,
)

data class PbFirstFloorRecommendInsertSymbols(
    val method: Method,
)

data class PbAdRequestFieldPatchSymbols(
    val field: Field,
    val value: Any?,
)

data class PbAdRequestBlockSymbols(
    val pbPageEncodeMethod: Method?,
    val pbPageFieldPatches: List<PbAdRequestFieldPatchSymbols>,
    val pageBrowserAddAdMethod: Method?,
    val commonAdBidTargetClass: Class<*>?,
    val commonAdBidStartMethods: List<Method>,
    val commonAdBidNotifyMethod: Method?,
    val pageBrowserAdBidTargetClass: Class<*>?,
    val pageBrowserAdBidRequestDataMethod: Method?,
)

data class PostAdDataFilterSymbols(
    val setDataMethods: List<Method>,
    val itemClass: Class<*>,
    val getTypeMethod: Method,
    val blockedTypes: Set<Any>,
    val blockedItemClasses: Array<Class<*>>,
)

data class CustomPostCardFilterSymbols(
    val dataListField: Field,
    val templateKeyMethod: Method,
    val templatePayloadMethod: Method,
    val headParamsField: Field?,
    val recommendNestedDataMethod: Method?,
    val recommendNestedDataListField: Field?,
    val schemaGetter: Method? = null,
)

data class ForumTabBundleSymbols(
    val listenerField: Field,
    val holderClass: Class<*>,
    val bundleField: Field,
) {
    fun readTabId(adapter: Any): Int? {
        val listener = runCatching { listenerField.get(adapter) }.getOrNull() ?: return null
        if (!holderClass.isInstance(listener)) return null
        val bundle = runCatching { bundleField.get(listener) as? Bundle }.getOrNull() ?: return null
        val tabId = runCatching { bundle.getInt(KEY_FORUM_TAB_ID, MISSING_TAB_ID) }.getOrNull() ?: return null
        return tabId.takeIf { it != MISSING_TAB_ID }
    }

    private companion object {
        const val KEY_FORUM_TAB_ID = "forum_tab_id"
        const val MISSING_TAB_ID = Int.MIN_VALUE
    }
}

data class FeedAdSymbols(
    val setListMethod: Method,
    val loadMoreMethod: Method?,
    val templateKeyMethod: Method,
    val customPostFilter: CustomPostCardFilterSymbols?,
    val customPostAdapterClass: Class<*>?,
    val customPostForumAdapterClass: Class<*>?,
    val forumTabIdReader: ((Any) -> Int?)? = null,
)

data class ForumPageAdBlockSymbols(
    val responseParserMethod: Method?,
    val responseAdFields: List<Field>,
    val bottomDataMapperMethod: Method?,
    val bottomDataSetterMethods: List<Method>,
    val bottomGameBarMapperMethod: Method?,
    val rainMapperMethod: Method?,
    val businessPromotShowMethod: Method?,
    val gameFloatingBarShowMethod: Method?,
    val gameFloatingBarField: Field?,
    val businessPromotJumpMethod: Method?,
    val smallAppIsAiAppMethod: Method? = null,
    val smallAppHasGuideMethod: Method? = null,
    val smallAppGuideCategoryField: Field? = null,
    val smallAppCardDispatchMethods: List<Method> = emptyList(),
)

data class ReplyVisibilityProbeSymbols(
    val replyDecodeMethod: Method,
    val replyResultJsonField: Field,
    val addPostRequestClass: Class<*>,
    val addPostRequestDataField: Field,
    val getOriginalMessageMethod: Method,
    val messageGetExtraMethod: Method,
    val messageGetTagMethod: Method,
    val messageSetTagMethod: Method,
    val httpMessageConstructor: Constructor<*>,
    val httpMessageAddParamMethod: Method,
    val httpMessageAddHeaderMethod: Method,
    val messageManagerGetInstanceMethod: Method,
    val messageManagerFindTaskMethod: Method,
    val messageManagerRegisterTaskMethod: Method,
    val messageManagerSendMethod: Method,
    val tbHttpMessageTaskConstructor: Constructor<*>,
    val httpMessageTaskSetResponsedClassMethod: Method,
    val tbHttpMessageTaskSetIsNeedTbsMethod: Method,
    val bdUniqueIdGenMethod: Method,
    val tbadkCoreApplicationGetInstMethod: Method,
    val tbadkCoreApplicationGetZidMethod: Method,
    val tbConfigServerAddressField: Field,
    val tbConfigPbFloorAgreeUrlField: Field,
    val cmdPbFloorAgreeField: Field,
    val agreeResponseClass: Class<*>,
    val agreeDecodeLogicMethod: Method,
)

data class ConstantReturnMethodSymbols(
    val method: Method,
    val value: Any,
)

data class StrategyAdSymbols(
    val constantReturnMethods: List<ConstantReturnMethodSymbols>,
    val zgaMethods: List<Method>,
)

data class HomeBottomEasterEggAdSymbols(
    val parserMethod: Method,
)

data class PbGestureScaleSymbols(
    val dispatchMethod: Method,
)

data class PbDoubleClickLikeSymbols(
    val nativeDoubleClickMethods: List<Method>,
    val legacyCommentDoubleClickMethods: List<Method>,
    val pageBrowserDoubleClickMethods: List<Method>,
    val pageBrowserImageDoubleClickMethods: List<Method> = emptyList(),
    val webPageFinishedMethod: Method?,
    val webListenerBinding: PbWebListenerBinding? = null,
)

data class PbWebListenerBinding(
    val listenerClass: Class<*>,
    val setListener: Method,
    val getInnerWebView: Method,
)

data class PbBottomEnterBarStableSymbols(
    val bottomEnterBarViewClass: Class<*>?,
    val bottomEnterBarRefreshMethods: List<Method>,
    val enterFrsAnimationTipViewClass: Class<*>?,
)

data class PbBottomEnterBarHotTopicGuideSymbols(
    val guideClass: Class<*>,
    val totalViewMethod: Method,
    val refreshMethods: List<Method>,
)

data class PbCommentAutoLoadSymbols(
    val configMethod: Method,
    val batch: PbCommentBatchSymbols?,
)

data class PbLikeAutoReplySymbols(
    val agreeViewClass: Class<*>,
    val inputContainerClass: Class<*>,
    val agreeClickMethod: Method,
    val getDataMethod: Method,
    val hasAgreeField: Field,
    val agreeTypeField: Field,
    val isInThreadField: Field,
    val getInputViewMethod: Method,
    val getSendViewMethod: Method,
    val flow: PbAutoReplyFlowTargets,
)

data class GlobalDirectProfileSymbols(
    val clickableHeaderSetDataMethod: Method,
    val clickableHeaderGetUserIdMethod: Method,
    val personInfoConfigClass: Class<*>,
    val personInfoGetContextMethod: Method,
    val personInfoGetIntentMethod: Method,
    val businessCardWebConfigClass: Class<*>?,
    val applicationGetInstMethod: Method,
    val navigation: TiebaProfileNavigation,
    val urlManagerDealOneLinkMethods: List<Method>,
)
data class MsgTabDefaultNotifySymbols(
    val locateToTabMethod: Method,
)

data class MainTabBottomSymbols(
    val dataClass: Class<*>,
    val addMethod: Method,
    val getListMethod: Method,
    val structureMethod: Method,
    val structureTypeField: Field,
    val structureDynamicIconField: Field?,
    val structureFragmentField: Field?,
)

data class HistorySearchSymbols(
    val activityClass: Class<*>,
    val onCreateMethod: Method?,
    val onResumeMethod: Method?,
    val onDestroyMethod: Method?,
    val activityListUpdateMethod: Method?,
    val adapterField: Field,
    val adapterSetListMethod: Method,
    val listField: Field,
    val activityNavBarField: Field,
    val threadNameMethod: Method,
    val forumNameMethod: Method,
    val userNameMethod: Method,
    val descriptionMethod: Method,
    val threadIdMethod: Method,
    val postIdMethod: Method,
    val liveIdMethod: Method,
)


data class DefaultOriginalImageSymbols(
    val pagerAdapterClass: Class<*>?,
    val urlDragImageViewClass: Class<*>,
    val dataClass: Class<*>,
    val setPrimaryItemMethod: Method?,
    val setAssistUrlMethod: Method?,
    val assistDataMethod: Method,
    val originTextMethod: Method?,
    val showButtonField: Field,
    val blockedField: Field,
    val originalProcessField: Field,
    val originalUrlField: Field,
    val sharedPrefGetInstanceMethod: Method?,
    val sharedPrefPutBooleanMethod: Method?,
    val md5Method: Method?,
    val triggerMethod: Method,
    val directStartMethod: Method?,
)

data class InputMemeBarSymbols(
    val enableMethod: Method,
)

data class AutoSignInNetworkSymbols(
    val netCtor: Constructor<*>,
    val addPostDataMethod: Method,
    val postNetDataMethod: Method,
    val setNeedTbsMethod: Method,
    val setNeedSigMethod: Method,
    val serverAddressField: Field,
    val getCurrentAccountMethod: Method,
    val hybridNativeProxy: AutoSignInHybridNativeProxySymbols?,
)

data class AutoSignInHybridNativeProxySymbols(
    val jsBridgeClass: Class<*>,
    val nativeNetworkProxyMethod: Method,
    val taskConstructor: Constructor<*>,
    val doInBackgroundMethod: Method,
)

data class HighQualityImageSymbols(
    val urlDragDirectStartMethod: Method?,
    val urlDragAssistDataMethod: Method?,
    val urlDragDownloadFailedMethod: Method? = null,
    val urlDragDownloadSucceedMethod: Method? = null,
    val urlDragDownloadOuterField: Field? = null,
    val downloadDataGetPathMethod: Method? = null,
    val imageUrlDataOriginalUrlField: Field?,
    val imageUrlDataImageUrlField: Field?,
    val saveTaskDoInBackgroundMethod: Method?,
    val saveTaskUrlField: Field?,
    val saveTaskHostField: Field?,
    val saveControllerActivityField: Field?,
    val saveControllerMultiImageViewField: Field? = null,
    val multiImageViewCurrentUrlDragMethod: Method? = null,
    val activityUrlMapMethod: Method?,
    val coreAppGetInstMethod: Method?,
    val tbMd5Method: Method?,
    val storageFileGetInstanceMethod: Method?,
    val storageFileGetDirectoryNameMethod: Method?,
)

data class ImageUploadSymbols(
    val uploaderUploadInBackgroundMethod: Method?,
    val uploaderUploadFileOrByteMethod: Method?,
    val imageFileInfoGetFilePathMethod: Method?,
    val imageFileInfoGetImageTypeMethod: Method?,
    val imageFileInfoIsGifMethod: Method?,
    val fileHelperGetCacheDirMethod: Method?,
    val coreAppGetInstMethod: Method? = null,
    val bitmapHelperReadPictureDegreeMethod: Method?,
    val processorProcessMethod: Method?,
    val processorMaxOriginSizeMethod: Method?,
    val parallelWorkerUploadMethod: Method?,
    val uploaderUploadMustAllSuccMethod: Method? = null,
    val uploaderUploadInBackground3Method: Method? = null,
    val writeImagesInfoIsOriginalField: Field? = null,
    val writeImagesInfoGetImagesMethod: Method? = null,
    val uploadResultErrorCodeField: Field? = null,
    val uploadResultPicInfoField: Field? = null,
    val interErrorFileErrorCode: Int = -1,
)
