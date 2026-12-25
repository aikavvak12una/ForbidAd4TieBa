package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.feature.ad.CustomPostCardBlockHook
import com.forbidad4tieba.hook.feature.ad.FeedAdHook
import com.forbidad4tieba.hook.feature.signin.AutoSignInNetwork
import com.forbidad4tieba.hook.testing.forEachCall
import com.forbidad4tieba.hook.testing.forEachCompiledClass
import com.forbidad4tieba.hook.ui.SettingsMenuHook
import org.junit.Assert.assertEquals
import org.junit.Test
import org.objectweb.asm.Type
import java.io.File

class RuntimeHotPathTest {
    @Test fun restoredFeatureConsumersDoNotRediscoverHostMembers() {
        val consumers = listOf(
            FeedAdHook::class, CustomPostCardBlockHook::class, HomeTabHook::class, HistorySearchHook::class,
            CollectionSearchHook::class, DefaultOriginalImageHook::class, HighQualityImageHook::class,
            ImageUploadHook::class, AutoSignInNetwork::class, SettingsMenuHook::class,
        )
        val names = consumers.mapTo(mutableSetOf()) { Type.getInternalName(it.java) }
        val classpath = consumers.map { type ->
            File(checkNotNull(type.java.protectionDomain?.codeSource?.location).toURI())
        }.distinct()
        val reflection = setOf("getDeclaredMethod", "getDeclaredField", "getDeclaredMethods", "getDeclaredFields", "forName")
        val helpers = setOf("resolveMethodByCachedSpec", "findMethodInHierarchy")
        val violations = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        forEachCompiledClass(classpath, { it.substringBefore('$') in names }) { reader ->
            seen += reader.className
            reader.forEachCall { caller, owner, name, _ ->
                if ((owner == "java/lang/Class" && name in reflection) || name.substringBefore('$') in helpers) {
                    violations += "${reader.className}#$caller calls $owner.$name"
                }
            }
        }
        assertEquals("Missing compiled consumers", emptySet<String>(), names - seen)
        assertEquals("Runtime target discovery", emptyList<String>(), violations)
    }
}
