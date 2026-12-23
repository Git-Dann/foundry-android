package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.model.DispatchDraft
import uk.co.gitwork.foundry.core.model.DispatchDraftApi
import uk.co.gitwork.foundry.core.model.DispatchDraftField
import uk.co.gitwork.foundry.core.model.DispatchDraftRequest

class DispatchDraftTests {
    /** The server refuses both, neither, or an unknown key. */
    @Test fun `a saved task or one being written, never both`() {
        val saved = DispatchDraftApi.write(DispatchDraftRequest.saved(DispatchDraftField.DESCRIPTION, "t1", written = "  "))
        assertEquals(FoundryJson.parseToJsonElement("""{"field":"description","taskId":"t1"}"""), saved.sent)
        assertEquals(120L, saved.timeoutSeconds)

        val new = DispatchDraftApi.write(
            DispatchDraftRequest.new(DispatchDraftField.ACCEPTANCE_CRITERIA, "c1", " Fix the map ", written = "Works offline", other = "It goes grey"),
        )
        assertEquals(
            FoundryJson.parseToJsonElement(
                """{"field":"acceptanceCriteria","hint":"Works offline","draft":{"clientId":"c1","title":"Fix the map","otherField":"It goes grey"}}""",
            ),
            new.sent,
        )
    }

    @Test fun `what it wrote, or why not`() {
        val written = read<DispatchDraft>("""{"kind":"draft","text":"Do it","sources":[{"kind":"task","id":"1","label":"Map","href":"/x"}]}""")
        assertEquals("Do it", written.text)
        assertEquals("Map", written.sources?.first()?.label)
        val not = read<DispatchDraft>("""{"kind":"not_enough","reason":"Only a title."}""")
        assertNull(not.text)
        assertEquals("Only a title.", not.reason)
    }
}
