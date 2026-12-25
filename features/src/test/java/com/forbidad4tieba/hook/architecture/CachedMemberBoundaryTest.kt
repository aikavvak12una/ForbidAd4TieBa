package com.forbidad4tieba.hook.architecture

import com.forbidad4tieba.hook.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Test

class CachedMemberBoundaryTest {
    @Test fun featuresDoNotRedefineTheHostCachedMethodFormat() {
        val declarations = Regex("\\b(?:class|fun)\\s+(?:CachedMethodSpec|parseCachedMethodSpec|findMethodByCachedSpec|resolveMethodByCachedSpec)\\b")
        val violations = ProductionSources.features.filterValues { declarations.containsMatchIn(it) }
            .keys.map { it.name }
        assertEquals("Cached method formats belong to host/RestoredMembers", emptyList<String>(), violations)
    }
}
