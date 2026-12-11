package com.forbidad4tieba.hook.config

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.forbidad4tieba.hook.contracts.Diagnostics
import com.forbidad4tieba.hook.contracts.ModuleDataPaths
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.ui.UiText
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

internal data class CapturedFailure(
    val source: String,
    val owner: String,
    val prefKey: String?,
    val message: String,
) {
    fun dedupKey(): String = "$source|$owner|${prefKey.orEmpty()}|$message"

    fun toJson(): JSONObject = JSONObject().apply {
        put("source", source)
        put("owner", owner)
        if (!prefKey.isNullOrBlank()) put("prefKey", prefKey)
        put("message", message)
    }

    companion object {
        fun fromJson(obj: JSONObject): CapturedFailure? {
            val source = obj.optString("source").takeIf { it.isNotBlank() } ?: return null
            val owner = obj.optString("owner").takeIf { it.isNotBlank() } ?: return null
            val message = obj.optString("message").takeIf { it.isNotBlank() } ?: return null
            val prefKey = obj.optString("prefKey").takeIf { it.isNotBlank() }
            return CapturedFailure(source, owner, prefKey, message)
        }
    }
}

/**
 * Persists scan-time and runtime feature failures until explicitly cleared before the next scan.
 * Never mutates user-saved preference values.
 */
internal object FeatureFailureStore {
    private const val PREF_UNAVAILABLE_KEYS = "unavailable_keys"
    private const val PREF_FAILURES_JSON = "failures_json"
    private const val MAX_FAILURE_RECORDS = 120
    private const val MAX_MESSAGE_LENGTH = 400

    private val unavailableKeys = ConcurrentHashMap.newKeySet<String>()
    private val toastedKeys = ConcurrentHashMap.newKeySet<String>()
    private val lock = Any()
    private val failures = LinkedHashMap<String, CapturedFailure>()

    @Volatile private var appContext: Context? = null
    @Volatile private var initialized = false

    fun init(context: Context) {
        val app = context.applicationContext ?: context
        appContext = app
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            runCatching {
                loadFromPrefsLocked(prefs(app))
            }.onFailure { failure ->
                Diagnostics.logW("[FeatureFailureStore] init load failed: ${failure.message}")
            }
            initialized = true
        }
    }

    fun isUnavailable(key: String): Boolean = unavailableKeys.contains(key)

    fun unavailableKeySnapshot(): Set<String> = unavailableKeys.toSet()

    fun snapshot(): List<CapturedFailure> = synchronized(lock) { failures.values.toList() }

    fun toJsonArray(): JSONArray = JSONArray().apply {
        snapshot().forEach { put(it.toJson()) }
    }

    fun clear(context: Context? = null) {
        val ctx = (context?.applicationContext ?: context) ?: appContext
        synchronized(lock) {
            unavailableKeys.clear()
            failures.clear()
            toastedKeys.clear()
            if (ctx != null) {
                appContext = ctx
                runCatching {
                    prefs(ctx).edit().clear().commit()
                }.onFailure { failure ->
                    Diagnostics.logW("[FeatureFailureStore] clear failed: ${failure.message}")
                }
            }
            initialized = true
        }
    }

    fun recordScanFailures(
        context: Context?,
        symbols: HookSymbols,
        featureStatusMap: Map<String, HookFeatureStatus>,
    ) {
        val ctx = (context?.applicationContext ?: context) ?: appContext
        synchronized(lock) {
            if (ctx != null && !initialized) {
                appContext = ctx
                loadFromPrefsLocked(prefs(ctx))
                initialized = true
            }
            var changed = false
            for (error in symbols.scanErrors) {
                val trimmed = boundMessage(error)
                if (trimmed.isNotBlank()) {
                    changed = addFailureLocked(
                        CapturedFailure(
                            source = "scan",
                            owner = "SymbolScan",
                            prefKey = null,
                            message = trimmed,
                        ),
                    ) || changed
                }
            }
            for ((featureKey, status) in featureStatusMap) {
                val missing = (status.missingCritical + status.missingOptional).joinToString(", ").ifBlank { "-" }
                when (status.state) {
                    HookFeatureState.DISABLED -> {
                        if (unavailableKeys.add(featureKey)) changed = true
                        changed = addFailureLocked(
                            CapturedFailure(
                                source = "scan",
                                owner = featureKey,
                                prefKey = featureKey,
                                message = "missing: $missing",
                            ),
                        ) || changed
                    }
                    HookFeatureState.PARTIAL -> {
                        changed = addFailureLocked(
                            CapturedFailure(
                                source = "scan",
                                owner = featureKey,
                                prefKey = featureKey,
                                message = "partial missing: $missing",
                            ),
                        ) || changed
                    }
                }
            }
            if (changed && ctx != null) {
                persistLocked(prefs(ctx))
            }
        }
    }

    fun recordRuntimeFailure(
        source: String,
        owner: String,
        prefKeys: Collection<String>,
        message: String,
        showToast: Boolean = true,
    ) {
        val cleanMessage = boundMessage(message).ifBlank { "unknown failure" }
        val normalizedKeys = prefKeys.filter { it.isNotBlank() }.distinct()
        var isNewFailure = false
        synchronized(lock) {
            val ctx = appContext
            if (ctx != null && !initialized) {
                loadFromPrefsLocked(prefs(ctx))
                initialized = true
            }
            var changed = false
            for (key in normalizedKeys) {
                if (unavailableKeys.add(key)) changed = true
            }
            if (normalizedKeys.isEmpty()) {
                val added = addFailureLocked(
                    CapturedFailure(
                        source = source,
                        owner = owner,
                        prefKey = null,
                        message = cleanMessage,
                    ),
                )
                if (added) {
                    changed = true
                    isNewFailure = true
                }
            } else {
                for (key in normalizedKeys) {
                    val added = addFailureLocked(
                        CapturedFailure(
                            source = source,
                            owner = owner,
                            prefKey = key,
                            message = cleanMessage,
                        ),
                    )
                    if (added) {
                        changed = true
                        isNewFailure = true
                    }
                }
            }
            if (changed && ctx != null) {
                persistLocked(prefs(ctx))
            }
        }
        if (isNewFailure) {
            ConfigManager.refreshAvailabilityFromFailures()
        }
        if (showToast) {
            maybeShowToast(owner, cleanMessage)
        }
    }

    internal fun resetForTest() {
        synchronized(lock) {
            unavailableKeys.clear()
            failures.clear()
            toastedKeys.clear()
            appContext = null
            initialized = false
        }
    }

    private fun maybeShowToast(owner: String, message: String) {
        val ctx = appContext ?: return
        val toastKey = "$owner|$message"
        if (!toastedKeys.add(toastKey)) return
        val text = UiText.Settings.runtimeFailureToast(owner, message)
        runCatching {
            val mainLooper = Looper.getMainLooper() ?: return
            Handler(mainLooper).post {
                runCatching {
                    Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun addFailureLocked(record: CapturedFailure): Boolean {
        val key = record.dedupKey()
        if (failures.containsKey(key)) return false
        while (failures.size >= MAX_FAILURE_RECORDS) {
            val oldest = failures.keys.firstOrNull() ?: break
            failures.remove(oldest)
        }
        failures[key] = record
        return true
    }

    private fun loadFromPrefsLocked(sp: SharedPreferences) {
        unavailableKeys.clear()
        failures.clear()
        val storedKeys = sp.getStringSet(PREF_UNAVAILABLE_KEYS, null).orEmpty()
        for (key in storedKeys) {
            if (key.isNotBlank()) unavailableKeys.add(key)
        }
        val raw = sp.getString(PREF_FAILURES_JSON, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    CapturedFailure.fromJson(item)?.let { addFailureLocked(it) }
                }
            }.onFailure { failure ->
                Diagnostics.logW("[FeatureFailureStore] load failed: ${failure.message}")
            }
        }
    }

    private fun persistLocked(sp: SharedPreferences) {
        runCatching {
            val arr = JSONArray()
            failures.values.forEach { arr.put(it.toJson()) }
            sp.edit()
                .putStringSet(PREF_UNAVAILABLE_KEYS, unavailableKeys.toSet())
                .putString(PREF_FAILURES_JSON, arr.toString())
                .apply()
        }.onFailure { failure ->
            Diagnostics.logW("[FeatureFailureStore] persist failed: ${failure.message}")
        }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(ModuleDataPaths.FEATURE_FAILURES, Context.MODE_PRIVATE)

    private fun boundMessage(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.length > MAX_MESSAGE_LENGTH) {
            trimmed.take(MAX_MESSAGE_LENGTH) + "..."
        } else {
            trimmed
        }
    }
}
