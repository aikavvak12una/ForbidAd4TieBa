package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.symbol.model.*
import com.forbidad4tieba.hook.symbol.status.HookPointState
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SymbolContractCompletenessTest {
    @Test fun everyDeclaredContractIsRegisteredOnce() {
        val source = File(System.getProperty("project.root"), "host/src/main/java")
        val declaration = Regex("(?:object|class) (\\w+)\\s*:\\s*SymbolContract\\(")
        val declared = source.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .map { it.readText() }.filter { "SymbolContract" in it }
            .flatMap { declaration.findAll(it) }.map { it.groupValues[1] }.toSet()
        val registered = SymbolContracts.all.map { it.javaClass.simpleName }
        assertEquals(declared, registered.toSet())
        assertEquals(registered.size, registered.distinct().size)
        assertEquals(SymbolContracts.all.size, SymbolContracts.all.map { it.id }.distinct().size)
    }

    @Test fun allCapabilitiesHaveExactlyOneOwnerIncludingAggregates() {
        val empty = buildHookSymbols { }
        val keys = SymbolContracts.all.flatMap { it.capabilities(empty).keys + it.aggregates.keys }
        assertEquals(HookFeatureKey.orderedKeys.toSet(), keys.toSet())
        assertEquals("A capability cannot be defined by two contracts", keys.size, keys.distinct().size)
        val fields = SymbolContracts.all.flatMap { it.fields }
        assertEquals(fields.size, fields.map { it.cacheKey }.distinct().size)
    }

    @Test fun absentValuesAndEmptyCollectionsHaveStableRoundTripSemantics() {
        val empty = buildHookSymbols { }
        assertEquals(empty, HookSymbols.fromJson(empty.toJson()))
        val lists = buildHookSymbols {
            this[HomeTabsContract.homeTabClass] = null
            this[HomeAnchorsContract.homePersonalizeAnchorClasses] = emptyList()
        }
        assertEquals(lists, HookSymbols.fromJson(lists.toJson()))
    }

    @Test fun navigationPointFailuresKeepTheirSpecificFeatureOwners() {
        val navigation = listOf(HookFeatureKey.OPEN_WEB_LINK_IN_SYSTEM_BROWSER,
            HookFeatureKey.ENABLE_COMMENT_AVATAR_DIRECT_PROFILE)
        assertEquals(navigation, SymbolContracts.featuresForPoint("PlainUrlDirectBrowserHook.Direct"))
        assertEquals(navigation, SymbolContracts.featuresForPoint("PlainUrlDirectBrowserHook.Message"))
        assertEquals(listOf(HookFeatureKey.OPEN_WEB_LINK_IN_SYSTEM_BROWSER),
            SymbolContracts.featuresForPoint("PlainUrlDirectBrowserHook.BrowserHelper"))
        assertTrue(SymbolContracts.featuresForPoint("PlainUrlDirectBrowserHookish").isEmpty())
    }

@Test fun failedRestorationDoesNotEscapeTheOwningContract() {
        val symbols = buildHookSymbols {
            this[InputMemeBarContract.inputMemeBarControllerClass] = "fixture.BrokenController"
            this[InputMemeBarContract.inputMemeBarEnableMethod] = "enabled"
        }
        val loader = object : ClassLoader(javaClass.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                if (name == "fixture.BrokenController") throw LinkageError("fixture linkage failure")
                return super.loadClass(name, resolve)
            }
        }
        assertNull(InputMemeBarContract.resolveInputMemeBarSymbols(loader, symbols))
        assertFalse(InputMemeBarContract.isCacheValid(symbols, loader))
        assertTrue(InputMemeBarContract.isCacheValid(buildHookSymbols {}, loader))
        assertEquals(listOf(HookFeatureKey.ENABLE_COMMENT_AVATAR_DIRECT_PROFILE),
            SymbolContracts.featuresForPoint("CommentAvatarDirectProfileHook"))
    }
}
