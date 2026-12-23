package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.model.SearchHit.Group
import uk.co.gitwork.foundry.core.model.SearchResults

/** Search reads the web's results and drops what the app doesn't show. */
class SearchTests {
    private val results = read<SearchResults>(
        """
        {"query":"booking","hits":[
          {"id":"t1","group":"Tasks","title":"Booking email","hint":"Northwind · Doing","href":"/app/portal/northwind/tasks?task=t1"},
          {"id":"c1","group":"Care","title":"Booking failed","hint":"Northwind","href":"/app/care?c=1"},
          {"id":"x1","group":"Invoices","title":"A new kind","hint":"","href":"/x"},
          {"id":"r1","group":"Requests","title":"Booking change","hint":"Northwind","href":"/app/portal/northwind/wiki#intake"}
        ],"failed":["Meetings","Somewhere"]}
        """,
    )

    @Test fun `an unknown group is skipped, not a failure, and Care is hidden`() {
        assertEquals(listOf("t1", "c1", "r1"), results.hits.map { it.id })
        assertTrue(results.visible(Group.CARE).isEmpty())
        assertEquals(listOf("t1"), results.visible(Group.TASKS).map { it.id })
        assertEquals(listOf(Group.MEETINGS), results.failed)
        assertEquals(SearchResults(), read<SearchResults>("""{"query":null,"hits":null}"""))
    }

    @Test fun `a hit knows its client and task from its link`() {
        assertEquals("northwind", results.hits[0].clientSlug)
        assertEquals("t1", results.hits[0].taskId)
        assertEquals("northwind", results.hits[2].clientSlug)
        assertNull(results.hits[2].taskId)
    }

    @Test fun `queries follow the web's rules`() {
        assertNull(SearchResults.normalise(" a "))
        assertEquals("booking email", SearchResults.normalise("  booking   email "))
        assertEquals(80, SearchResults.normalise("x".repeat(100))?.length)
    }
}
