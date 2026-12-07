package com.forbidad4tieba.hook.symbol.model

import com.forbidad4tieba.hook.symbol.contract.*

import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class HookSymbolsJsonTest {
@Test
    fun jsonRoundTripPreservesResourceHookPointAndScanMetaFields() {
        val symbols = buildHookSymbols {
            this[AutoRefreshContract.autoRefreshFlow] = "lifecycle-flow"
            this[FeedContract.feedCardBindMethod] = "com.tieba.FeedCard#bind"
            this[InputMemeBarContract.inputMemeBarControllerClass] = "com.tieba.SpriteMemePanController"
            this[InputMemeBarContract.inputMemeBarEnableMethod] = "enabled"
            this[ImageSharingContract.imageViewerShareIconResId] = 12345
            this[HomeAnchorsContract.homePersonalizeAnchorClasses] = listOf("host.FirstAnchor", "host.SecondAnchor")
            scanSupportState = ScanSupportState.SUPPORTED
            scanErrors = listOf("sample scan error")
        }

        val parsed = HookSymbols.fromJson(symbols.toJson())

        assertNotNull(parsed)
        requireNotNull(parsed)
        assertEquals("lifecycle-flow", parsed[AutoRefreshContract.autoRefreshFlow])
        assertEquals("com.tieba.FeedCard#bind", parsed[FeedContract.feedCardBindMethod])
        assertEquals("com.tieba.SpriteMemePanController", parsed[InputMemeBarContract.inputMemeBarControllerClass])
        assertEquals("enabled", parsed[InputMemeBarContract.inputMemeBarEnableMethod])
        assertEquals(12345, parsed[ImageSharingContract.imageViewerShareIconResId])
        assertEquals(listOf("host.FirstAnchor", "host.SecondAnchor"), parsed[HomeAnchorsContract.homePersonalizeAnchorClasses])
        assertEquals(ScanSupportState.SUPPORTED, parsed.scanSupportState)
        assertEquals(listOf("sample scan error"), parsed.scanErrors)
        assertFalse(symbols.toJson().contains("\"featureStatusMap\""))
    }

    @Test
    fun sparseJsonOmitsNullFieldsAndRoundTripsSubset() {
        val symbols = buildHookSymbols {
            this[FeedContract.feedCardBindMethod] = "com.tieba.FeedCard#bind"
            this[ImageSharingContract.imageViewerShareIconResId] = 77
        }
        val json = JSONObject(symbols.toJson())
        assertTrue(json.has(FeedContract.feedCardBindMethod.cacheKey))
        assertTrue(json.has(ImageSharingContract.imageViewerShareIconResId.cacheKey))
        assertFalse(json.has(SettingsContract.settingsClass.cacheKey))
        assertTrue(json.length() < 12)
        assertEquals(symbols, HookSymbols.fromJson(symbols.toJson()))
    }

    @Test
    fun everyBuilderFieldSurvivesJsonRoundTrip() {
        val builder = HookSymbolsBuilder()
        val fields = SymbolContracts.all.flatMap { contract ->
            contract.javaClass.declaredMethods.filter { it.parameterCount == 0 }.flatMap { getter ->
                val returnType = getter.genericReturnType as? ParameterizedType ?: return@flatMap emptyList()
                val fieldType = when {
                    getter.returnType == SymbolField::class.java -> returnType
                    Map::class.java.isAssignableFrom(getter.returnType) ->
                        (returnType.actualTypeArguments[1] as? ParameterizedType)
                            ?.takeIf { it.rawType == SymbolField::class.java }
                    else -> null
                } ?: return@flatMap emptyList()
                val valueType = fieldType.actualTypeArguments.single()
                val result = getter.invoke(contract)
                val declaredFields = if (result is Map<*, *>) result.values else listOf(result)
                declaredFields.map { field ->
                    require(field is SymbolField<*>) { "Invalid symbol field getter: ${getter.name}" }
                    field to valueType
                }
            }
        }
        fields.forEachIndexed { index, (declaredField, valueType) ->
            @Suppress("UNCHECKED_CAST")
            val field = declaredField as SymbolField<Any?>
            val rawType = (if (valueType is ParameterizedType) valueType.rawType else valueType) as Class<*>
            builder[field] = sampleValue(rawType, field.cacheKey, index)
        }

        val expected = builder.build()
        val actual = HookSymbols.fromJson(expected.toJson())

        assertTrue(fields.size > 300)
        assertEquals(SymbolContracts.all.sumOf { it.fields.size }, fields.size)
        assertNotNull(actual)
        assertEquals(expected, actual)
    }

    private fun sampleValue(
        type: Class<*>,
        fieldName: String,
        index: Int,
    ): Any {
        return when (type) {
            VideoDisableCache::class.java -> VideoDisableCache(VideoDisableTarget.entries.associate {
                it.name to VideoDisableFamily(listOf(it.className), listOf("${it.className}#${it.methodName}"))
            })
            PbAutoReplyFlowSymbols::class.java -> PbAutoReplyFlowSymbols(
                sendMethodSpec = "host.Editor#submit",
                writeModelField = "writeModel",
                writeDataField = "request",
                uploadMethod = "upload",
                callbackMethodSpec = "host.Callback#callback",
                transientMethod = "showNewPost",
                transientParamsClass = "host.TransientPostParams",
            )
            DefaultPopupSymbols::class.java -> DefaultPopupSymbols(
                firstLikeResponseClass = "host.LikeResponse",
                firstLikeToastMethod = "parseToast",
                notificationGuideClass = "host.PushGuide",
                notificationGuideMethod = "tryShow",
            )
            String::class.java -> "value_$fieldName"
            Int::class.javaPrimitiveType, Int::class.javaObjectType -> 10_000 + index
            Long::class.javaPrimitiveType, Long::class.javaObjectType -> 100_000L + index
            List::class.java -> listOf("${fieldName}_first", "${fieldName}_second")
            else -> error("Unsupported HookSymbolsBuilder field: $fieldName ($type)")
        }
    }
}
