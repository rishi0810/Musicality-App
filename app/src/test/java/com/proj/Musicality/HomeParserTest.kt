package com.proj.Musicality

import com.proj.Musicality.data.parser.HomeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HomeParserTest {

    @Test
    fun `continuation answered with a first page is reported as rejected`() {
        val firstPage = """
            {"responseContext":{},"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[]}}}
        """.trimIndent()

        assertNull(HomeParser.extractContinuation(firstPage))
    }

    @Test
    fun `last continuation page is accepted without a further token`() {
        val lastPage = """
            {"continuationContents":{"sectionListContinuation":{"contents":[]}}}
        """.trimIndent()

        val feed = HomeParser.extractContinuation(lastPage)

        assertNotNull(feed)
        assertEquals(0, feed!!.sections.size)
        assertNull(feed.continuation)
    }
}
