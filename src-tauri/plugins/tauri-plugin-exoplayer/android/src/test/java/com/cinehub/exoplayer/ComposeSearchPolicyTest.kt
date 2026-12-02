package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComposeSearchPolicyTest {
    @Test
    fun trimsAndPreservesSearchText() {
        assertEquals("Duna parte dois", ComposeSearchPolicy.normalizeQuery("  Duna parte dois  "))
    }

    @Test
    fun rejectsNullAndBlankQueries() {
        assertNull(ComposeSearchPolicy.normalizeQuery(null))
        assertNull(ComposeSearchPolicy.normalizeQuery(""))
        assertNull(ComposeSearchPolicy.normalizeQuery("   "))
    }

    @Test
    fun limitsSearchQueryToTwoHundredCharacters() {
        assertEquals(
            ComposeSearchPolicy.MAX_QUERY_CHARS,
            ComposeSearchPolicy.normalizeQuery("x".repeat(250))?.length
        )
    }

    @Test
    fun exposesBoundedResultCount() {
        assertEquals(216, ComposeSearchPolicy.MAX_RESULTS)
    }
}
