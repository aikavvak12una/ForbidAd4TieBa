package com.forbidad4tieba.hook.symbol.scan

import android.content.Context
import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.contract.ForumPageAdContract
import com.forbidad4tieba.hook.symbol.dexkit.DexKitSemanticScanner
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import org.luckypray.dexkit.query.FindField
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.FieldMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object ForumPageAdSymbolScanner {
    private const val DIALOG_CONTROLLER_CLASS = "com.baidu.tieba.forum.controller.ForumDialogController"
    private const val BUSINESS_PROMOT_BIZ_CLASS = "com.baidu.tieba.forum.hybrid.biz.BusinessPromotBiz"

    private const val I_RESPONSE_DATA_CLASS = "com.baidu.tbadk.mvc.data.IResponseData"
    private const val TB_FLOATING_BAR_CLASS = "com.baidu.tieba.feed.component.view.TbFloatingBar"
    private const val MIN_RESPONSE_AD_FIELD_COUNT = 4
    private const val MIN_BOTTOM_AD_SETTER_COUNT = 3
    private const val MIN_DATA_RES_FIELD_SCORE = 6
    private const val MIN_PARSER_METHOD_SCORE_GAP = 3
    private const val MIN_RESPONSE_PATH_SCORE_GAP = 4
    private const val MIN_BOTTOM_SETTER_COUNT_GAP = 1
    private const val RESPONSE_AD_FIELD_WEIGHT = 100

    private const val DATA_RES_BUSINESS_PROMOT_FIELD = "business_promot"
    private const val DATA_RES_PRIVATE_POP_FIELD = "bawutask_pop"
    private const val DATA_RES_SPRITE_BUBBLE_FIELD = "sprite_bubble_guide"
    private const val DATA_RES_MASK_POP_FIELD = "frsmask_pop_info"
    private const val DATA_RES_ENTER_POP_FIELD = "enter_pop_info"
    private const val DATA_RES_RAIN_FIELD = "frs_rain_info"

    private val responseFieldSpecs = listOf(
        FieldSpec("adMixFloor") { isListType(it.type) },
        FieldSpec("adShowSelect") { isIntType(it.type) },
        FieldSpec("adSampleMapKey") { it.type == String::class.java },
        FieldSpec("businessPromot") { !it.type.isPrimitive },
        FieldSpec("enterFrsDialogInfo") { !it.type.isPrimitive },
        FieldSpec("agreeBanner") { !it.type.isPrimitive },
        FieldSpec("mWindowToast") { isListType(it.type) },
        FieldSpec("showAdsense") { isIntType(it.type) },
        FieldSpec("frsMaskPopInfo") { !it.type.isPrimitive },
    )

    fun scan(
        context: Context,
        cl: ClassLoader,
        logger: ScanLogger?,
        output: HookSymbolsBuilder,
    ) {
        val response = step("responseData", logger, null as ResponsePath?) {
            resolveResponsePath(context, cl, logger)
        }
        val dataResClass = response?.dataResClass
        if (dataResClass == null) {
            log(logger, "forumPageAd: DataRes class not inferred from response parser")
        }
        val protoTypes = resolveProtoFieldTypes(dataResClass, logger)
        val bottom = step("bottomData", logger, null as BottomPath?) {
            dataResClass?.let { resolveBottomPath(context, cl, it, protoTypes, logger) }
        }
        val rain = step("rain", logger, null as ForumRainSymbolScanner.ScanPath?) {
            ForumRainSymbolScanner.scan(cl, logger)
        }
        val gameBar = step("bottomGameBar", logger, null as Method?) {
            val mapperClass = bottom?.mapperClass ?: rain?.headerMapperClass
            if (mapperClass != null && dataResClass != null) {
                resolveBottomGameBarMapper(context, mapperClass, dataResClass, cl, logger)
            } else null
        }
        val dialog = step("dialogController", logger, null as DialogPath?) {
            resolveDialogPath(cl, protoTypes.businessPromotClass, logger)
        }
        val floating = step("gameFloatingBar", logger, null as FloatingBarPath?) {
            resolveGameFloatingBarPathFromDex(context, cl, logger)
        }
        val businessBiz = step("businessPromotBiz", logger, null as BusinessPromotBizPath?) {
            resolveBusinessPromotBizPath(context, protoTypes.businessPromotClass, cl, logger)
        }
        val smallApp = step("smallApp", logger, null as ForumSmallAppSymbolScanner.ScanPath?) {
            ForumSmallAppSymbolScanner.scan(cl, logger)
        }

        output[ForumPageAdContract.forumResponseDataClass] = response?.dataClass?.name
        output[ForumPageAdContract.forumResponseParserMethod] = response?.parserMethod?.name
        output[ForumPageAdContract.forumResponseAdFields] = response?.adFields?.map { it.name }?.takeIf { it.isNotEmpty() }
        output[ForumPageAdContract.forumPageMapperClass] = bottom?.mapperClass?.name ?: rain?.headerMapperClass?.name
        output[ForumPageAdContract.forumBottomDataMapperMethod] = bottom?.mapperMethod?.name
        output[ForumPageAdContract.forumBottomDataClass] = bottom?.dataClass?.name
        output[ForumPageAdContract.forumBusinessPromotSetterMethod] = bottom?.businessPromotSetter?.name
        output[ForumPageAdContract.forumPrivatePopSetterMethod] = bottom?.privatePopSetter?.name
        output[ForumPageAdContract.forumSpriteBubbleSetterMethod] = bottom?.spriteBubbleSetter?.name
        output[ForumPageAdContract.forumMaskPopSetterMethod] = bottom?.maskPopSetter?.name
        output[ForumPageAdContract.forumBottomGameBarMapperMethod] = gameBar?.name
        output[ForumPageAdContract.forumRainMapperClass] = rain?.converter?.declaringClass?.name
        output[ForumPageAdContract.forumRainMapperMethod] = rain?.converter?.name
        output[ForumPageAdContract.forumRainDataClass] = rain?.converter?.returnType?.name
        output[ForumPageAdContract.forumDialogControllerClass] = dialog?.controllerClass?.name
        output[ForumPageAdContract.forumBusinessPromotShowMethod] = dialog?.businessPromotShowMethod?.name
        output[ForumPageAdContract.forumGameFloatingBarControllerClass] = floating?.controllerClass?.name
        output[ForumPageAdContract.forumGameFloatingBarShowMethod] = floating?.showMethod?.name
        output[ForumPageAdContract.forumGameFloatingBarField] = floating?.floatingBarField?.name
        output[ForumPageAdContract.forumBusinessPromotBizClass] = businessBiz?.bizClass?.name
        output[ForumPageAdContract.forumBusinessPromotJumpMethod] = businessBiz?.jumpMethod?.name
        output[ForumPageAdContract.forumSmallAppGuideClass] = smallApp?.nav?.guideClass?.name
        output[ForumPageAdContract.forumSmallAppIsAiAppMethod] = smallApp?.nav?.isAiAppMethod?.name
        output[ForumPageAdContract.forumSmallAppHasGuideMethod] = smallApp?.nav?.hasGuideMethod?.name
        output[ForumPageAdContract.forumSmallAppGuideCategoryField] = smallApp?.nav?.guideCategoryField?.name
        output[ForumPageAdContract.forumSmallAppCardFastMethod] =
            smallApp?.card?.fastDispatchMethod?.let(ForumSmallAppSymbolScanner::descriptorOf)
        output[ForumPageAdContract.forumSmallAppCardSlowMethod] =
            smallApp?.card?.slowDispatchMethod?.let(ForumSmallAppSymbolScanner::descriptorOf)
    }

    private fun resolveResponsePath(
        context: Context,
        cl: ClassLoader,
        logger: ScanLogger?,
    ): ResponsePath? {
        val iResponseDataClass = safeFindClass(I_RESPONSE_DATA_CLASS, cl) ?: run {
            log(logger, "forumPageAd.response: IResponseData class not found: $I_RESPONSE_DATA_CLASS")
            return null
        }
        // Any class carrying >= MIN_RESPONSE_AD_FIELD_COUNT of the 9 specs must carry at least one of the first 6.
        val anchorCount = responseFieldSpecs.size - MIN_RESPONSE_AD_FIELD_COUNT + 1
        val candidateNames = HookSymbolScanSession.withDexKitBridge(ScanDexQueries.sourcePaths(context), logger) { scan ->
            val found = LinkedHashSet<String>()
            for (spec in responseFieldSpecs.take(anchorCount)) {
                val fields = step("responseField.${spec.name}", logger, emptyList()) {
                    scan.bridge.findField(
                        FindField.create()
                            .searchPackages(*ScanCandidateCollector.searchPackages)
                            .matcher(FieldMatcher.create().name(spec.name)),
                    )
                }
                for (field in fields) {
                    val owner = field.declaredClassName
                    if (ScanCandidateCollector.isCandidateClassName(owner)) found.add(owner)
                }
            }
            found.toList()
        }.orEmpty()

        val matches = ArrayList<ResponsePath>()
        var skippedByReflection = 0
        var firstReflectionError: String? = null
        for (className in candidateNames) {
            try {
                val clazz = safeFindClass(className, cl) ?: continue
                if (!iResponseDataClass.isAssignableFrom(clazz)) continue
                val adFields = resolveResponseAdFields(clazz, logger) ?: continue
                if (adFields.size < MIN_RESPONSE_AD_FIELD_COUNT) continue
                val parserMethod = resolveResponseParserMethod(clazz, logger) ?: continue
                val dataResClass = parserMethod.parameterTypes[0]
                matches += ResponsePath(
                    dataClass = clazz,
                    parserMethod = parserMethod,
                    dataResClass = dataResClass,
                    adFields = adFields,
                    dataResScore = scoreDataResClass(dataResClass, logger),
                )
            } catch (t: Throwable) {
                skippedByReflection++
                if (firstReflectionError == null) {
                    firstReflectionError = describeThrowable(t)
                }
            }
        }
        logReflectionSkips(logger, "forumPageAd.response", skippedByReflection, firstReflectionError)
        return bestResponsePath(matches, logger)
    }

    private fun resolveResponseParserMethod(
        clazz: Class<*>,
        logger: ScanLogger?,
    ): Method? {
        val candidates = declaredMethods("response.${clazz.name}", clazz, logger)?.filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.size == 1 &&
                !method.parameterTypes[0].isPrimitive &&
                !method.parameterTypes[0].isArray
        } ?: return null
        if (candidates.isEmpty()) return null
        val ranked = candidates.mapNotNull { method ->
            val fieldScore = scoreDataResClass(method.parameterTypes[0], logger)
            if (fieldScore < MIN_DATA_RES_FIELD_SCORE) return@mapNotNull null
            ParserCandidate(
                method = method,
                score = fieldScore + if (method.name == "parserProtobuf") 3 else 0,
            )
        }
        if (ranked.isEmpty()) return null
        return selectUniqueScoredCandidate(
            tag = "forumPageAd.response.parser.${clazz.name}",
            candidates = ranked,
            minimumScore = MIN_DATA_RES_FIELD_SCORE,
            minimumGap = MIN_PARSER_METHOD_SCORE_GAP,
            logger = logger,
            score = { it.score },
            describe = { "${it.method.name}(${it.method.parameterTypes[0].simpleName})" },
        )?.method
    }

    private fun bestResponsePath(matches: List<ResponsePath>, logger: ScanLogger?): ResponsePath? {
        if (matches.isEmpty()) {
            log(logger, "forumPageAd.response: no validated response parser found")
            return null
        }
        val best = selectUniqueScoredCandidate(
            tag = "forumPageAd.response",
            candidates = matches,
            minimumScore = MIN_RESPONSE_AD_FIELD_COUNT * RESPONSE_AD_FIELD_WEIGHT + MIN_DATA_RES_FIELD_SCORE,
            minimumGap = MIN_RESPONSE_PATH_SCORE_GAP,
            logger = logger,
            score = { it.adFields.size * RESPONSE_AD_FIELD_WEIGHT + it.dataResScore },
            describe = { "${it.dataClass.name}:${it.adFields.size}/${it.dataResScore}" },
        ) ?: return null
        log(
            logger,
            "forumPageAd.response: ${best.dataClass.name}.${best.parserMethod.name} " +
                "dataRes=${best.dataResClass.name} " +
                "fields=${best.adFields.joinToString(",") { it.name }}",
        )
        return best
    }

    private fun resolveBottomPath(
        context: Context,
        cl: ClassLoader,
        dataResClass: Class<*>,
        protoTypes: ProtoFieldTypes,
        logger: ScanLogger?,
    ): BottomPath? {
        val availableTypeCount = listOf(
            protoTypes.businessPromotClass,
            protoTypes.privatePopClass,
            protoTypes.spriteBubbleClass,
            protoTypes.popInfoClass,
        ).count { it != null }
        if (availableTypeCount < MIN_BOTTOM_AD_SETTER_COUNT) {
            log(logger, "forumPageAd.bottom: insufficient DataRes ad field types, count=$availableTypeCount")
            return null
        }

        val candidateNames = HookSymbolScanSession.withDexKitBridge(ScanDexQueries.sourcePaths(context), logger) { scan ->
            step("bottomMapperDex", logger, emptyList()) {
                scan.bridge.findMethod(
                    FindMethod.create()
                        .searchPackages(*ScanCandidateCollector.searchPackages)
                        .matcher(MethodMatcher.create().paramTypes(dataResClass.name)),
                ).filter { method ->
                    Modifier.isStatic(method.modifiers) &&
                        method.returnTypeName != "void" &&
                        ScanCandidateCollector.isCandidateClassName(method.declaredClassName)
                }.map { it.declaredClassName }.distinct()
            }
        }.orEmpty()

        val matches = ArrayList<BottomPath>()
        var skippedByReflection = 0
        var firstReflectionError: String? = null
        for (className in candidateNames) {
            try {
                val mapperClass = safeFindClass(className, cl) ?: continue
                val mapperMethods = declaredMethods("bottom.mapper.${mapperClass.name}", mapperClass, logger)
                    ?.filter { method ->
                        Modifier.isStatic(method.modifiers) &&
                            method.parameterTypes.size == 1 &&
                            method.parameterTypes[0] == dataResClass &&
                            method.returnType != Void.TYPE
                    } ?: continue
                for (method in mapperMethods) {
                    val dataClass = method.returnType
                    val dataMethods = declaredMethods("setter.${dataClass.name}", dataClass, logger) ?: continue
                    val businessPromotSetter = resolveSetter(dataMethods, protoTypes.businessPromotClass)
                    val privatePopSetter = resolveSetter(dataMethods, protoTypes.privatePopClass)
                    val spriteBubbleSetter = resolveSetter(dataMethods, protoTypes.spriteBubbleClass)
                    val maskPopSetter = resolveSetter(dataMethods, protoTypes.popInfoClass)
                    val setterCount = listOf(
                        businessPromotSetter,
                        privatePopSetter,
                        spriteBubbleSetter,
                        maskPopSetter,
                    ).count { it != null }
                    if (setterCount < MIN_BOTTOM_AD_SETTER_COUNT) continue
                    matches += BottomPath(
                        mapperClass = mapperClass,
                        mapperMethod = method,
                        dataClass = dataClass,
                        businessPromotSetter = businessPromotSetter,
                        privatePopSetter = privatePopSetter,
                        spriteBubbleSetter = spriteBubbleSetter,
                        maskPopSetter = maskPopSetter,
                        setterCount = setterCount,
                    )
                }
            } catch (t: Throwable) {
                skippedByReflection++
                if (firstReflectionError == null) {
                    firstReflectionError = describeThrowable(t)
                }
            }
        }
        logReflectionSkips(logger, "forumPageAd.bottom", skippedByReflection, firstReflectionError)

        if (matches.isEmpty()) {
            log(logger, "forumPageAd.bottom: no validated bottom mapper found")
            return null
        }
        val best = selectUniqueScoredCandidate(
            tag = "forumPageAd.bottom",
            candidates = matches,
            minimumScore = MIN_BOTTOM_AD_SETTER_COUNT,
            minimumGap = MIN_BOTTOM_SETTER_COUNT_GAP,
            logger = logger,
            score = { it.setterCount },
            describe = { "${it.mapperClass.name}.${it.mapperMethod.name}" },
        ) ?: return null
        log(
            logger,
            "forumPageAd.bottom: ${best.mapperClass.name}.${best.mapperMethod.name} -> ${best.dataClass.name} " +
                "setters=${best.setterCount}",
        )
        return best
    }

    private fun resolveBottomGameBarMapper(
        context: Context,
        mapperClass: Class<*>,
        dataResClass: Class<*>,
        cl: ClassLoader,
        logger: ScanLogger?,
    ): Method? {
        // This method is cached by name under the bottom/header mapper owner.
        return HookSymbolScanSession.withDexKitBridge(ScanDexQueries.sourcePaths(context), logger) {
            ForumPageAdSemanticScanner.bottomGameBar(it.bridge, mapperClass.name, dataResClass.name, logger)
                ?.getMethodInstance(cl)?.also { method ->
                    check(method.declaringClass == mapperClass && Modifier.isStatic(method.modifiers) &&
                        method.parameterTypes.contentEquals(arrayOf(dataResClass)))
                    log(logger, "forumPageAd.gameBar: ${mapperClass.name}.${method.name} -> ${method.returnType.name}")
                }
        }
    }

    private fun resolveDialogPath(cl: ClassLoader, businessPromotClass: Class<*>?, logger: ScanLogger?): DialogPath? {
        val controllerClass = safeFindClass(DIALOG_CONTROLLER_CLASS, cl) ?: run {
            log(logger, "forumPageAd.dialog: class not found: $DIALOG_CONTROLLER_CLASS")
            return null
        }
        val businessPromotShow = if (businessPromotClass == null) {
            log(logger, "forumPageAd.dialog: BusinessPromot type not inferred")
            null
        } else {
            declaredMethods("dialog.${controllerClass.name}", controllerClass, logger)?.singleOrNull { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterTypes.size == 2 &&
                    method.parameterTypes[0] == String::class.java &&
                    method.parameterTypes[1] == businessPromotClass
            }
        }
        if (businessPromotShow == null) {
            log(logger, "forumPageAd.dialog: no validated display fallback methods found")
            return null
        }
        log(
            logger,
            "forumPageAd.dialog: ${controllerClass.name} business=${businessPromotShow.name}",
        )
        return DialogPath(controllerClass, businessPromotShow)
    }

    private fun resolveGameFloatingBarPathFromDex(
        context: Context,
        cl: ClassLoader,
        logger: ScanLogger?,
    ): FloatingBarPath? {
        val sourcePaths = ScanDexQueries.sourcePaths(context)
        if (sourcePaths.isEmpty()) {
            log(logger, "forumPageAd.floatingBarDex: no app source paths")
            return null
        }
        val match = DexKitSemanticScanner.scanGameFloatingBar(sourcePaths, logger) ?: return null
        val controllerClass = safeFindClass(match.controllerClassName, cl) ?: run {
            log(logger, "forumPageAd.floatingBarDex: class not loadable: ${match.controllerClassName}")
            return null
        }
        val showMethod = declaredMethods("floatingBarDex.${controllerClass.name}", controllerClass, logger)
            ?.singleOrNull { method ->
                method.name == match.showMethodName &&
                    !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Void.TYPE &&
                    method.parameterTypes.isEmpty()
            } ?: run {
            log(
                logger,
                "forumPageAd.floatingBarDex: show method reflection mismatch: " +
                    "${match.controllerClassName}.${match.showMethodName}",
            )
            return null
        }
        val field = match.floatingBarFieldName?.let { fieldName ->
            declaredFields("floatingBarDex.${controllerClass.name}", controllerClass, logger)
                ?.singleOrNull { field ->
                    field.name == fieldName && !Modifier.isStatic(field.modifiers) &&
                        safeFindClass(TB_FLOATING_BAR_CLASS, cl)?.isAssignableFrom(field.type) == true
                }
        }
        log(
            logger,
            "forumPageAd.floatingBarDex verified: ${controllerClass.name}.${showMethod.name} " +
                "field=${field?.name ?: "-"}",
        )
        return FloatingBarPath(controllerClass, showMethod, field)
    }

    private fun resolveBusinessPromotBizPath(
        context: Context,
        businessPromotClass: Class<*>?,
        cl: ClassLoader,
        logger: ScanLogger?,
    ): BusinessPromotBizPath? {
        val bizClass = safeFindClass(BUSINESS_PROMOT_BIZ_CLASS, cl) ?: run {
            log(logger, "forumPageAd.biz: class not found: $BUSINESS_PROMOT_BIZ_CLASS")
            return null
        }
        if (businessPromotClass == null) {
            log(logger, "forumPageAd.biz: BusinessPromot type not inferred")
            return null
        }
        val resolved = HookSymbolScanSession.withDexKitBridge(ScanDexQueries.sourcePaths(context), logger) {
            ForumPageAdSemanticScanner.businessPromotJump(it.bridge, bizClass.name, businessPromotClass.name, logger)
                ?.getMethodInstance(cl)
        } ?: return null
        check(resolved.declaringClass == bizClass && !Modifier.isStatic(resolved.modifiers) &&
            resolved.returnType == Void.TYPE && resolved.parameterTypes.contentEquals(arrayOf(String::class.java)))
        log(logger, "forumPageAd.biz: ${bizClass.name}.${resolved.name}(String)")
        return BusinessPromotBizPath(bizClass, resolved)
    }

    private fun resolveProtoFieldTypes(
        dataResClass: Class<*>?,
        logger: ScanLogger?,
    ): ProtoFieldTypes {
        val fields = dataResClass?.let { declaredFields("proto.${it.name}", it, logger) }
        fun fieldType(fieldName: String): Class<*>? = fields?.firstOrNull { it.name == fieldName }?.type
        val businessPromotClass = fieldType(DATA_RES_BUSINESS_PROMOT_FIELD)
        val privatePopClass = fieldType(DATA_RES_PRIVATE_POP_FIELD)
        val spriteBubbleClass = fieldType(DATA_RES_SPRITE_BUBBLE_FIELD)
        val popInfoClass = fieldType(DATA_RES_MASK_POP_FIELD) ?: fieldType(DATA_RES_ENTER_POP_FIELD)
        if (dataResClass != null) {
            log(
                logger,
                "forumPageAd.proto: dataRes=${dataResClass.name} " +
                    "business=${businessPromotClass?.name ?: "-"} " +
                    "privatePop=${privatePopClass?.name ?: "-"} " +
                    "sprite=${spriteBubbleClass?.name ?: "-"} " +
                    "pop=${popInfoClass?.name ?: "-"}",
            )
        }

        return ProtoFieldTypes(
            businessPromotClass = businessPromotClass,
            privatePopClass = privatePopClass,
            spriteBubbleClass = spriteBubbleClass,
            popInfoClass = popInfoClass,
        )
    }

    private fun resolveResponseAdFields(clazz: Class<*>, logger: ScanLogger?): List<Field>? {
        val fields = declaredFields("response.${clazz.name}", clazz, logger) ?: return null
        return responseFieldSpecs.mapNotNull { spec ->
            fields.firstOrNull { it.name == spec.name }?.takeIf(spec.matches)
        }
    }

    private fun scoreDataResClass(clazz: Class<*>, logger: ScanLogger?): Int {
        val names = declaredFields("dataRes.${clazz.name}", clazz, logger)
            ?.mapTo(HashSet()) { it.name }
            ?: return 0
        var score = 0
        fun add(name: String, weight: Int) {
            if (names.contains(name)) score += weight
        }
        add(DATA_RES_BUSINESS_PROMOT_FIELD, 3)
        add(DATA_RES_PRIVATE_POP_FIELD, 2)
        add(DATA_RES_SPRITE_BUBBLE_FIELD, 2)
        add(DATA_RES_MASK_POP_FIELD, 2)
        add(DATA_RES_RAIN_FIELD, 2)
        add("bottom_game_bar", 2)
        add("ad_mix_list", 1)
        add("ad_show_select", 1)
        add("ad_sample_map_key", 1)
        add(DATA_RES_ENTER_POP_FIELD, 1)
        add("agree_banner", 1)
        add("window_toast", 1)
        add("show_adsense", 1)
        add("forum", 1)
        add("user", 1)
        return score
    }

    private fun resolveSetter(methods: List<Method>, paramClass: Class<*>?): Method? {
        if (paramClass == null) return null
        return methods.singleOrNull { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0] == paramClass
        }
    }

    private inline fun <T> step(
        name: String,
        logger: ScanLogger?,
        fallback: T,
        block: () -> T,
    ): T {
        return scanSubStep("ForumPageAdBlockHook.$name", logger, fallback) {
            block()
        }
    }

    private fun declaredMethods(label: String, clazz: Class<*>, logger: ScanLogger?): List<Method>? =
        step("$label.methods", logger, null) {
            clazz.declaredMethods.toList()
        }

    private fun declaredFields(label: String, clazz: Class<*>, logger: ScanLogger?): List<Field>? =
        step("$label.fields", logger, null) {
            clazz.declaredFields.toList()
        }

    private fun safeFindClass(name: String, cl: ClassLoader): Class<*>? =
        ScanReflection.safeFindClass(name, cl)

    private fun isListType(type: Class<*>): Boolean =
        ScanReflection.isListType(type)

    private fun isIntType(type: Class<*>): Boolean =
        ScanReflection.isIntType(type)

    private fun log(logger: ScanLogger?, line: String) {
        HookSymbolScanDiagnostics.log(logger, line)
    }

    private fun logReflectionSkips(
        logger: ScanLogger?,
        label: String,
        skippedByReflection: Int,
        firstReflectionError: String?,
    ) {
        if (skippedByReflection <= 0) return
        log(
            logger,
            "$label: skipped classes by reflection=$skippedByReflection" +
                (firstReflectionError?.let { ", firstException=$it" } ?: ""),
        )
    }

    private fun describeThrowable(t: Throwable): String =
        HookSymbolScanDiagnostics.sanitizeScanStatusText(
            HookSymbolScanDiagnostics.formatScanException(t),
        )

    private data class FieldSpec(
        val name: String,
        val matches: (Field) -> Boolean,
    )

    private data class ParserCandidate(
        val method: Method,
        val score: Int,
    )

    private data class ResponsePath(
        val dataClass: Class<*>,
        val parserMethod: Method,
        val dataResClass: Class<*>,
        val adFields: List<Field>,
        val dataResScore: Int,
    )

    private data class ProtoFieldTypes(
        val businessPromotClass: Class<*>?,
        val privatePopClass: Class<*>?,
        val spriteBubbleClass: Class<*>?,
        val popInfoClass: Class<*>?,
    )

    private data class BottomPath(
        val mapperClass: Class<*>,
        val mapperMethod: Method,
        val dataClass: Class<*>,
        val businessPromotSetter: Method?,
        val privatePopSetter: Method?,
        val spriteBubbleSetter: Method?,
        val maskPopSetter: Method?,
        val setterCount: Int,
    )

    private data class DialogPath(
        val controllerClass: Class<*>,
        val businessPromotShowMethod: Method,
    )

    private data class FloatingBarPath(
        val controllerClass: Class<*>,
        val showMethod: Method?,
        val floatingBarField: Field?,
    )


    private data class BusinessPromotBizPath(
        val bizClass: Class<*>,
        val jumpMethod: Method,
    )
}
