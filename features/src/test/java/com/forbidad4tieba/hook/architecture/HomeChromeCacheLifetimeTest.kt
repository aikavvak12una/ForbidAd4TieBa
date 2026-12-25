package com.forbidad4tieba.hook.architecture

import android.app.Activity
import android.view.View
import android.view.Window
import com.forbidad4tieba.hook.feature.ui.HomeBottomTabAutoHideHook
import com.forbidad4tieba.hook.feature.ui.HomeTopTabAutoHideHook
import com.forbidad4tieba.hook.feature.ui.SystemBarCompatHook
import com.forbidad4tieba.hook.ui.UiStyle
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.util.WeakHashMap
import android.view.View as Target

/** A weak key is ineffective when its cached value points back into the same view tree. */
class HomeChromeCacheLifetimeTest {
    @Test fun settingsTouchDelegatesDoNotKeepDialogTreesInGlobalCaches() {
        assertEquals(emptySet<String>(), strongBackReferences(UiStyle::class.java))
    }

    @Test fun homeChromeCachesDoNotOwnActivityViewOrBehaviorInstances() {
        for (owner in listOf(HomeTopTabAutoHideHook::class, HomeBottomTabAutoHideHook::class, SystemBarCompatHook::class)) {
            assertEquals(owner.simpleName, emptySet<String>(), strongBackReferences(owner.java))
        }
    }

    @Test fun directAndAliasedStrongBackReferencesAreRejected() {
        assertEquals(setOf("activities", "views", "behaviors"), strongBackReferences(Examples::class.java))
    }

    private class Examples {
        val activities = WeakHashMap<Window, Activity>()
        val views = WeakHashMap<View, Entry>()
        val behaviors = WeakHashMap<View, Any>()
        val weak = WeakHashMap<View, WeakReference<View>>()
        class Entry(val root: Target)
    }

    private fun strongBackReferences(owner: Class<*>): Set<String> {
        fun isUiType(type: Type) = type is Class<*> && (type == Any::class.java ||
            View::class.java.isAssignableFrom(type) || Window::class.java.isAssignableFrom(type) ||
            Activity::class.java.isAssignableFrom(type))

        // Follow the actual value types, including collections of nested state records.
        fun retainsUi(type: Type, seen: MutableSet<Type>): Boolean {
            if (!seen.add(type)) return false
            if (type is ParameterizedType) {
                return type.rawType != WeakReference::class.java && type.actualTypeArguments.any { retainsUi(it, seen) }
            }
            if (isUiType(type)) return true
            if (type !is Class<*> || type.enclosingClass != owner) return false
            return type.declaredFields.any { !Modifier.isStatic(it.modifiers) && retainsUi(it.genericType, seen) }
        }

        val violations = mutableSetOf<String>()
        for (field in owner.declaredFields) {
            if (!Map::class.java.isAssignableFrom(field.type)) continue
            val map = field.genericType as? ParameterizedType ?: continue
            val (key, value) = map.actualTypeArguments
            if (isUiType(key) && retainsUi(value, mutableSetOf())) violations += field.name
        }
        return violations
    }
}
