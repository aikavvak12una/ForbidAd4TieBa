package com.forbidad4tieba.hook.symbol.model

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.graphics.drawable.VectorDrawable

/** Resolve only when the local reader is created; resource numbers belong to the current host. */
object TiebaReaderIcons {
    @SuppressLint("DiscouragedApi")
    fun more(context: Context): Drawable? {
        val name = "icon_pure_topbar_more44_svg"
        val resources = context.resources
        val id = resources.getIdentifier(name, "drawable", context.packageName)
        if (id == 0) return null
        return try {
            if (resources.getResourceEntryName(id) != name || resources.getResourceTypeName(id) != "drawable") null
            else (context.getDrawable(id) as? VectorDrawable)?.mutate()
        } catch (_: Resources.NotFoundException) {
            null
        }
    }
}
