package com.forbidad4tieba.hook.symbol.model

import com.forbidad4tieba.hook.symbol.contract.SymbolContracts
import com.forbidad4tieba.hook.symbol.contract.SymbolField
import com.forbidad4tieba.hook.symbol.status.HookFeatureStatusDeriver
import org.json.JSONObject

/** Immutable values keyed by their owning contract, plus scan-wide metadata. */
@ConsistentCopyVisibility
data class HookSymbols internal constructor(
    private val values: Map<SymbolField<*>, Any?> = emptyMap(),
    val meta: ScanMeta = ScanMeta(),
) {
    // Only contract facts are shared. Each scan, cache decode or metadata copy owns its result.
    internal val featureStatuses: Map<String, HookFeatureStatus> by lazy {
        HookFeatureStatusDeriver.derive(this)
    }

    @Suppress("UNCHECKED_CAST")
    operator fun <T> get(field: SymbolField<T>): T =
        if (values.containsKey(field)) values[field] as T else field.default

    val scanSupportState: String
        get() = meta.availability.scanSupportState
    val scanTargetVersionCode: Long?
        get() = meta.availability.scanTargetVersionCode
    val scanTargetVersionName: String?
        get() = meta.availability.scanTargetVersionName
    val scanTargetVersionType: String?
        get() = meta.availability.scanTargetVersionType
    val scanErrors: List<String>
        get() = meta.scanErrors
    val source: String
        get() = meta.source
    val createdAt: Long
        get() = meta.createdAt
    val cacheSchemaVersion: Int
        get() = meta.cacheSchemaVersion
    val dexKitRuleVersion: Int
        get() = meta.dexKitRuleVersion

    fun withScanSupport(
        state: String,
        targetVersionCode: Long? = scanTargetVersionCode,
        targetVersionName: String? = scanTargetVersionName,
        targetVersionType: String? = scanTargetVersionType,
    ): HookSymbols = copy(
        meta = meta.copy(availability = ScanAvailabilityMeta(state, targetVersionCode, targetVersionName, targetVersionType)),
    )

    fun toJson(): String = JSONObject().apply {
        values.forEach { (field, value) -> field.writeValue(this, value) }
        put("scanSupportState", scanSupportState)
        put("scanTargetVersionCode", scanTargetVersionCode)
        put("scanTargetVersionName", scanTargetVersionName)
        put("scanTargetVersionType", scanTargetVersionType)
        if (scanErrors.isNotEmpty()) {
            val array = org.json.JSONArray()
            scanErrors.forEach { array.put(it) }
            put("scanErrors", array)
        }

        put("source", source)
        put("createdAt", createdAt)
        put("cacheSchemaVersion", cacheSchemaVersion)
        put("dexKitRuleVersion", dexKitRuleVersion)
    }.toString()

    companion object {
        const val CACHE_SCHEMA_VERSION = 72
        const val DEXKIT_RULE_VERSION = 176

        fun unsupported(scanErrors: List<String> = emptyList(), createdAt: Long = 0L): HookSymbols =
            buildHookSymbols {
                this.scanErrors = scanErrors
                this.createdAt = createdAt
            }

        fun fromJson(json: String?): HookSymbols? {
            if (json.isNullOrBlank()) return null
            return try {
                val obj = JSONObject(json)
                val fieldsByKey = SymbolContracts.fieldsByKey
                buildHookSymbols {
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        fieldsByKey[keys.next()]?.let { read(it, obj) }
                    }
                    scanSupportState = obj.optString("scanSupportState", ScanSupportState.UNKNOWN)
                    scanTargetVersionCode = obj.optLongOrNull("scanTargetVersionCode")
                    scanTargetVersionName = obj.optStringOrNull("scanTargetVersionName")
                    scanTargetVersionType = obj.optStringOrNull("scanTargetVersionType")
                    scanErrors = obj.optStringArray("scanErrors")

                    source = obj.optString("source", "unsupported")
                    createdAt = obj.optLong("createdAt", 0L)
                    cacheSchemaVersion = obj.optInt("cacheSchemaVersion", 0)
                    dexKitRuleVersion = obj.optInt("dexKitRuleVersion", 0)
                }
            } catch (_: Throwable) {
                null
            }
        }

        private fun JSONObject.optStringOrNull(name: String): String? {
            if (isNull(name)) return null
            val s = optString(name)
            return s.ifEmpty { null }
        }

        private fun JSONObject.optLongOrNull(name: String): Long? {
            if (!has(name) || isNull(name)) return null
            return try {
                getLong(name)
            } catch (_: Throwable) {
                null
            }
        }

        private fun JSONObject.optStringArray(name: String): List<String> {
            val array = optJSONArray(name) ?: return emptyList()
            val out = ArrayList<String>(array.length())
            for (i in 0 until array.length()) {
                val value = array.optString(i).trim()
                if (value.isNotEmpty()) out.add(value)
            }
            return out
        }
    }
}
