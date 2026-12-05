package com.forbidad4tieba.hook.symbol.model

import java.lang.reflect.Field
import java.lang.reflect.Modifier

internal data class NativeOfflineTrialAuthor(val id: Long, val fields: List<String?>,
    val details: NativeOfflineTrialAuthorDetails = NativeOfflineTrialAuthorDetails())

internal class NativeOfflineTrialUser(loader: ClassLoader) {
    private val proto = NativeOfflineProto("tbclient.User", loader)
    val type: Class<*> get() = proto.type
    private val userId = proto.field("id", java.lang.Long::class.java)
    private val display = DISPLAY_FIELDS.map { (name, _) -> proto.field(name, String::class.java) }
    private val primaryRichMarker = runCatching { proto.field(PRIMARY_RICH_MARKER_FIELD) }.getOrNull()
    private val secondaryRichMarkers = SECONDARY_RICH_MARKER_FIELDS.mapNotNull { name ->
        runCatching { proto.field(name) }.getOrNull()
    }
    private val carryOverFields = CARRY_OVER_FIELDS.mapNotNull { name ->
        runCatching { proto.field(name) }.getOrNull()
    }
    private val location = optionalField("ip_address", String::class.java)
    private val forumLevel = optionalField("level_id", Integer::class.java)
    private val forumLevelName = optionalField("level_name", String::class.java)
    private val staff = optionalField("is_bawu", Integer::class.java)
    private val staffRole = optionalField("bawu_type", String::class.java)
    private val staffGrade = carryOverFields.firstOrNull { it.type.name == "tbclient.BazhuSign" }
    private val staffDescription = stableStringField(staffGrade?.type, "desc")
    private val icons = optionalField("show_icon_list", List::class.java)
    private val iconType = runCatching { Class.forName("tbclient.UserAttrIcon", false, loader) }.getOrNull()
    private val badgeType = stableStringField(iconType, "type")
    private val badgeSubType = stableStringField(iconType, "sub_type")
    private val badgeDescription = stableStringField(iconType, "comment")
    private val badgeLabel = stableStringField(iconType, "text")

    fun id(value: Any?): Long? = value?.takeIf(type::isInstance)?.let { userId.get(it) as? Long }?.takeIf { it > 0 }

    fun build(author: NativeOfflineTrialAuthor): Any {
        val values = display.zip(author.fields).toMap<NativeOfflineProtoField, Any?>() + (userId to author.id)
        return proto.build(values)
    }

    fun merge(current: Any?, candidate: Any): Any {
        val identity = id(candidate) ?: return current ?: candidate
        if (current == null || id(current) == null) return candidate
        if (id(current) != identity) return current
        val currentTier = richnessTier(current)
        val candidateTier = richnessTier(candidate)
        val (base, donor) = when {
            candidateTier > currentTier -> candidate to current
            candidateTier < currentTier -> current to candidate
            candidateTier > 0 -> candidate to current
            else -> current to candidate
        }
        val missing = LinkedHashMap<NativeOfflineProtoField, Any?>()
        display.forEach { field ->
            val donorValue = (field.get(donor) as? String)?.takeIf(String::isNotBlank) ?: return@forEach
            if ((field.get(base) as? String)?.isNotBlank() != true) {
                missing[field] = donorValue
            }
        }
        carryOverFields.forEach { field ->
            val donorValue = donorValueOf(field, donor) ?: return@forEach
            if (!isPopulated(field, base)) {
                missing[field] = donorValue
            }
        }
        return if (missing.isEmpty()) base else proto.copy(base, missing)
    }

    fun portraits(user: Any): List<String> = display.drop(2).mapNotNull { field ->
        (field.get(user) as? String)?.takeIf(String::isNotBlank)
    }

    fun exportAuthor(value: Any?, fallbackId: Long? = null): NativeOfflineTrialExportAuthor? {
        if (value != null && !type.isInstance(value)) return null
        val decodedId = id(value)
        if (decodedId != null && fallbackId != null && decodedId != fallbackId) return null
        val identity = decodedId ?: fallbackId ?: return null
        val candidate = value ?: return NativeOfflineTrialExportAuthor(identity, "", emptyList())
        val nickname = (display[1].get(candidate) as? String)?.takeIf(String::isNotBlank)
            ?: (display[0].get(candidate) as? String)?.takeIf(String::isNotBlank)
            ?: ""
        val role = (staffRole?.get(candidate) as? String)?.takeIf(String::isNotBlank)
        val badges = (icons?.get(candidate) as? List<*>).orEmpty().mapNotNull { item ->
            if (iconType?.isInstance(item) != true) return@mapNotNull null
            val type = badgeType.text(item) ?: badgeSubType.text(item) ?: return@mapNotNull null
            if (type == "name_show") return@mapNotNull null
            val label = badgeLabel.text(item)
            val description = badgeDescription.text(item) ?: label ?: return@mapNotNull null
            NativeOfflineTrialAuthorBadge(type, description, label)
        }
        val details = NativeOfflineTrialAuthorDetails(
            location = (location?.get(candidate) as? String)?.takeIf(String::isNotBlank),
            forumLevel = (forumLevel?.get(candidate) as? Int)?.takeIf { it > 0 },
            forumLevelName = (forumLevelName?.get(candidate) as? String)?.takeIf(String::isNotBlank),
            staffRole = if ((staff?.get(candidate) as? Int ?: 0) > 0) role ?: "bawu" else null,
            staffDescription = staffDescription.text(staffGrade?.get(candidate)),
            badges = badges,
        )
        return NativeOfflineTrialExportAuthor(identity, nickname, portraits(candidate), details)
    }

    private fun optionalField(name: String, type: Class<*>) = runCatching { proto.field(name, type) }.getOrNull()

    private fun stableStringField(owner: Class<*>?, name: String): Field? = runCatching {
        owner?.getDeclaredField(name)?.takeIf { it.type == String::class.java && !Modifier.isStatic(it.modifiers) }
            ?.apply { isAccessible = true }
    }.getOrNull()

    private fun Field?.text(owner: Any?): String? = owner?.let { (this?.get(it) as? String)?.takeIf(String::isNotBlank) }

    private fun richnessTier(value: Any): Int = when {
        primaryRichMarker != null && isPopulated(primaryRichMarker, value) -> 2
        secondaryRichMarkers.any { isPopulated(it, value) } -> 1
        else -> 0
    }

    private fun isPopulated(field: NativeOfflineProtoField, owner: Any): Boolean = donorValueOf(field, owner) != null

    private fun donorValueOf(field: NativeOfflineProtoField, owner: Any): Any? {
        val raw = field.get(owner) ?: return null
        return when (raw) {
            is String -> raw.takeIf(String::isNotBlank)
            is Collection<*> -> raw.takeIf { it.isNotEmpty() }
            is Number -> raw.takeIf { it.toLong() != 0L }
            else -> raw
        }
    }

    companion object {
        val DISPLAY_FIELDS = listOf("name" to "getUserName", "name_show" to "getName_show", "portrait" to "getPortrait",
            "portraith" to "getPortraitH", "avatar_url" to "getAvatarUrl")
        private const val PRIMARY_RICH_MARKER_FIELD = "user_show_info"
        private val SECONDARY_RICH_MARKER_FIELDS = listOf(
            "show_icon_list",
            "level_id",
            "ip_address",
            "new_user_info",
            "vip_show_info",
            "new_tshow_icon",
        )
        private val CARRY_OVER_FIELDS = listOf(
            "user_show_info",
            "show_icon_list",
            "level_id",
            "level_name",
            "ip_address",
            "is_bawu",
            "bawu_type",
            "bazhu_grade",
            "tb_age",
            "sex",
            "gender",
            "new_user_info",
            "vip_show_info",
            "new_tshow_icon",
            "iconinfo",
        )
    }
}
