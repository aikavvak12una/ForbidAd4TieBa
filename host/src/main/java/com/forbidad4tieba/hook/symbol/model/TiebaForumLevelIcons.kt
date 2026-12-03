package com.forbidad4tieba.hook.symbol.model

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.Drawable

object TiebaForumLevelIcons {
    internal const val PREFIX = "icon_forum_level_"
    internal val levels = 1..18

    @SuppressLint("DiscouragedApi") // Tieba owns the resource table and its IDs.
    fun resolve(context: Context, level: Int): Drawable? {
        if (level !in levels) return null
        val name = PREFIX + level
        val resources = context.resources
        val id = resources.getIdentifier(name, "drawable", context.packageName)
        if (id == 0) return null
        return try {
            if (resources.getResourceEntryName(id) == name) context.getDrawable(id) else null
        } catch (_: Resources.NotFoundException) {
            null
        }
    }
}
