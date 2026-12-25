package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.ProductionSources
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.testing.forEachCall
import com.forbidad4tieba.hook.testing.forEachCompiledClass
import com.forbidad4tieba.hook.ui.SettingsMenuGroupActions
import com.forbidad4tieba.hook.ui.SettingsMenuGroupBuilder
import com.forbidad4tieba.hook.ui.SwitchItem
import org.junit.Assert.*
import org.junit.Test
import org.objectweb.asm.ClassReader
import org.objectweb.asm.Type
import java.io.File
import java.lang.reflect.Modifier

/** Discover declarations independently of the catalog, so forgetting registration fails verify. */
class SettingsCompletenessTest {
    private val config = File(ProductionSources.root, "features/src/main/java/com/forbidad4tieba/hook/config")
    private val configFiles = ProductionSources.features.filterKeys { it.parentFile == config }
    private val snapshot = configFiles.getValue(File(config, "SettingsSnapshot.kt"))
    private val policy = configFiles.getValue(File(config, "EffectiveSettingsPolicy.kt"))

    // Inspect compiled owners independently of the catalog. A declaration and its registration
    // alone must not count as a consumer, even if another owner has a field with the same name.
    private object ConfigFields {
        val declarations = mutableMapOf<String, Preference<*>>()
        val keys = mutableSetOf<String>()
        val reads = mutableSetOf<String>()
        val policyReads = mutableSetOf<String>()

        init {
            val location = checkNotNull(SettingsCatalog::class.java.protectionDomain?.codeSource?.location)
            val configPackage = Type.getInternalName(SettingsCatalog::class.java).substringBeforeLast('/')
            forEachCompiledClass(listOf(File(location.toURI())), { it.startsWith("$configPackage/") }) { reader ->
                val owner = Class.forName(reader.className.replace('/', '.'), false, javaClass.classLoader)
                collectFields(owner, reader.className)
                if (owner != SettingsCatalog::class.java) collectReads(reader)
            }
        }

        private fun collectFields(owner: Class<*>, name: String) {
            for (field in owner.declaredFields.filter { Modifier.isStatic(it.modifiers) }) {
                if (Preference::class.java.isAssignableFrom(field.type)) {
                    field.isAccessible = true
                    declarations["$name.${field.name}"] = field.get(null) as Preference<*>
                } else if (field.name.startsWith("KEY_") && field.type == String::class.java) {
                    field.isAccessible = true
                    keys += field.get(null) as String
                }
            }
        }

        private fun collectReads(reader: ClassReader) {
            val owner = reader.className
            val policy = owner.substringBefore('$') == Type.getInternalName(EffectiveSettingsPolicy::class.java)
            val initialized = mutableSetOf<String>()
            reader.forEachCall(onStaticRead = { caller, target, name ->
                val key = "$target.$name"
                // Each registered field has one initializer read for its domain list. Further
                // reads can wire it into another consumer, e.g. KeywordRulePreferences.
                val registration = owner == target && caller == "<clinit>" && initialized.add(key)
                val getter = owner == target && caller.substringBefore('$') == "get$name"
                if (!getter && !registration) reads += key
            }) { _, target, method, _ ->
                val name = method.substringBefore('$')
                if (name.startsWith("get")) reads += "$target.${name.removePrefix("get")}"
                if (policy) policyReads += name
            }
        }
    }

    @Test fun everyDeclarationAndPersistedKeyIsRegisteredExactlyOnce() {
        val discovered = ConfigFields.declarations.values + SimpleToggle.entries.map { it.preference }
        val missing = discovered.toSet() - SettingsCatalog.preferences.toSet()
        assertTrue("Unregistered preferences: ${missing.map { it.key }}", missing.isEmpty())
        assertEquals(discovered.size, SettingsCatalog.preferences.size)
        val keys = discovered.map { it.key }.toSet()
        assertEquals(discovered.size, keys.size)
        // Legacy aliases share their original stored key and must resolve to the same declaration.
        val storedKeys = ConfigFields.keys - "user_settings_version_code" // storage schema
        assertEquals(emptySet<String>(), storedKeys - keys)
        discovered.forEach { setting ->
            setting.capabilityKey?.let { assertTrue("${setting.key}: $it", it in HookFeatureKey.orderedKeys) }
            assertEquals(setting.key, setting.key.trim())
        }
    }

    @Test fun everySwitchReachesItsMenuWithOnlyAdAndPerformanceChildrenPreselected() {
        val rows = allMenuRows(unlocked = true)
        val declared = SettingsCatalog.preferences.filter { it.use == PreferenceUse.SWITCH }
        val sharedDualMenuPreferences = setOf(
            AdPreferences.FILTER_PB_SIMILAR_RECOMMEND,
        )
        assertEquals(declared.toSet(), rows.map { it.preference }.toSet())
        val rowsByPreference = rows.groupBy { it.preference as Preference<*> }
        for (preference in declared) {
            val entries = rowsByPreference.getValue(preference)
            if (preference in sharedDualMenuPreferences) {
                assertEquals("Shared dual-menu switch must appear twice: ${preference.key}", 2, entries.size)
                assertEquals(
                    "Shared dual-menu switch must provide distinct menu descriptions: ${preference.key}",
                    2,
                    entries.map { it.description }.distinct().size,
                )
            } else {
                assertEquals("Duplicated menu ownership: ${preference.key}", 1, entries.size)
            }
        }
        rows.forEach { row ->
            assertTrue(row.label.isNotBlank())
            assertTrue(row.description.isNotBlank())
        }
        assertTrue(allMenuRows(unlocked = false).all { it.preference in declared })
    }

    @Test fun declarationsAreConsumedOutsideTheirOwnDefinitionAndRegistration() {
        val missing = ConfigFields.declarations.keys - ConfigFields.reads
        assertEquals("Unconsumed settings", emptySet<String>(), missing)
    }

    @Test fun runtimeConstructionCannotSilentlyDefaultAnOmittedField() {
        assertFalse("Every runtime field must be explicitly derived", SettingsSnapshot::class.java.declaredConstructors.any {
            it.isSynthetic && it.parameterTypes.lastOrNull()?.name == "kotlin.jvm.internal.DefaultConstructorMarker"
        })
        val rawAccess = setOf("bootstrap", "getBoolean", "getInt", "getString")
        assertEquals("Policy must use typed preferences", emptySet<String>(), ConfigFields.policyReads.intersect(rawAccess))
        // Static installation precedes preference initialization. Allow whitespace and local renames.
        val staticPlan = Regex("""\bplan\s*\(\s*FeaturePhase\.STATIC\s*,\s*\w+\s*,\s*null\s*,\s*SettingsSnapshot\.bootstrap\s*\(\s*\)\s*,?\s*\)""")
        val bootstrap = Regex("""\bSettingsSnapshot\s*\.\s*bootstrap\s*\(""")
        val illegalBootstrap = ProductionSources.features.filter { (file, source) ->
            if (file.name in setOf("SettingsSnapshot.kt", "ConfigManager.kt")) return@filter false
            val code = if (file.name == "FeatureCatalog.kt") source.replace(staticPlan, "") else source
            bootstrap.containsMatchIn(code)
        }.keys.map { it.name }
        assertEquals(emptyList<String>(), illegalBootstrap)
    }

    @Test fun everySnapshotFieldHasAConsumerOrFeedsChildPolicy() {
        val fields = SettingsSnapshot::class.java.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }.map { it.name }
        val methods = snapshot.substringAfter("companion object").substringAfter("\n    }")
        val memberRead = Regex("""(?:[.]|::)(\w+)\b""")
        val consumers = ProductionSources.features.asSequence()
            .filter { it.key.name !in setOf("SettingsSnapshot.kt", "EffectiveSettingsPolicy.kt") }
            .flatMap { memberRead.findAll(it.value) }
            .map { it.groupValues[1] }.toSet()
        val missing = fields.filter { name ->
            val directRead = name in consumers
            val snapshotMethodRead = Regex("\\b${Regex.escape(name)}\\b").containsMatchIn(methods)
            // A master can feed child policy before construction instead of owning a standalone hook.
            val master = Regex("""\b$name\s*=\s*(\w+)\s*,""").find(policy)?.groupValues?.get(1)
            val feedsChildren = master != null && Regex("""\b$master\s*&&""").containsMatchIn(policy)
            !directRead && !snapshotMethodRead && !feedsChildren
        }.toList()
        assertEquals("Snapshot fields without consumers", emptyList<String>(), missing)
    }

    @Test fun publisherOwnsStorageAndPublicationWithoutFeatureRules() {
        val publisher = configFiles.getValue(File(config, "ConfigManager.kt"))
        val forbidden = Regex("(?:fun (?:parse|serialize|normalize|format|homeTopTab)|const val KEY_(?!USER_SETTINGS_VERSION_CODE)|HookFeatureKey\\.|ModelScoreThreshold)")
        assertFalse("Domain rules must stay with their owners", forbidden.containsMatchIn(publisher))
        val hooks = File(ProductionSources.root, "features/src/main/java/com/forbidad4tieba/hook/feature")
        val violations = ProductionSources.features.filter { (file, source) ->
            file.startsWith(hooks) && "SettingsCatalog" in source
        }.keys.map { it.name }
        assertEquals(emptyList<String>(), violations)
    }

    private fun allMenuRows(unlocked: Boolean): List<SwitchItem> {
        val rows = mutableListOf<SwitchItem>()
        fun collect(items: List<SwitchItem>, preselected: Boolean = false) {
            rows += items
            items.forEach {
                assertEquals("Menu default for ${it.prefKey}", preselected, it.defaultValue)
                it.onActionClick?.invoke()
            }
        }
        val actions = SettingsMenuGroupActions(
            onAdBlock = { collect(it, preselected = true) }, onCustomPostFilter = ::collect,
            onCommentLevelFilter = ::collect,
            onCustomPostModelScore = {}, onCustomPostFilterKeyword = {}, onCustomPostFilterContentKeyword = {},
            onPbLikeAutoReply = {}, onCustomPostFilterUserId = ::collect, onCommentFilterKeyword = {},
            onFreeCopy = ::collect, onPerformanceOptimization = { groups ->
                groups.forEach { group ->
                    val (defaultOff, defaultOn) = group.items.partition {
                        it.prefKey == PerformancePreferences.KEY_BLOCK_CLOUD_HOT_UPDATE
                    }
                    collect(defaultOn, preselected = true)
                    collect(defaultOff, preselected = false)
                }
            },
            onImageMedia = ::collect,
            onAutoSignIn = {}, onReplyVisibilityProbe = {},
            onTabCustomization = ::collect, onHomeTopTab = {}, onBottomTab = {},
            onBottomTabLiquidGlass = {},
            onNativeOfflineTrial = {},
            onLzlStyle = ::collect,
        )
        SettingsMenuGroupBuilder.build(unlocked, actions).forEach { collect(it.items) }
        return rows
    }
}
