package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.model.Note
import uk.co.gitwork.foundry.core.model.NoteFilter
import uk.co.gitwork.foundry.core.model.NoteList
import uk.co.gitwork.foundry.core.model.NoteStatus
import uk.co.gitwork.foundry.core.model.Notes
import uk.co.gitwork.foundry.core.model.NotesApi
import uk.co.gitwork.foundry.core.model.state
import java.time.ZoneOffset

class RecordingsTests {
    private fun body(endpoint: uk.co.gitwork.foundry.core.api.Endpoint<*>) = endpoint.body!!.decodeToString()

    private val full = """{"recording":{"id":"n1","title":"Kick-off","startedAt":"2026-12-22T10:00:00.000Z","durationMs":754000,"status":"SUMMARISED","summary":"We agreed the scope.",
        "client":{"id":"c1","name":"Northwind","slug":"northwind"},"summaryError":null,"decisions":["Ship in March"],
        "analysis":{"people":[{"name":"Sam","role":null}],"dates":[{"date":"2027-03-02","text":"2 March","what":"launch"},{"text":"","date":"2027-01-05","what":""}],"followUps":[{"text":"Send the deck"}],"somethingNew":1},
        "transcriptData":[{"speaker":"Speaker 1","voice":"SPEAKER_00","text":"Hello.","startTime":0,"endTime":2.5},{"speaker":"Sam","voice":"SPEAKER_01","text":"Hi.","startTime":3.2}],
        "osUpload":{"id":"u1","audioDeleteAfter":"2027-01-21T10:00:00.000Z","audioDeletedAt":null},
        "actionItems":[{"id":"a1","title":"Write it up","text":"Sam to write the kick-off up by Friday","owner":"Sam","dueDate":null,"done":true},{"id":"a2","title":"","text":"Book the room","owner":null,"dueDate":null,"done":false}]}}"""

    private fun note(json: String): Note = FoundryJson.decodeFromString(NotesApi.note("n1").serializer, json)

    @Test fun `a note reads as the server sends it`() {
        val n = note(full)
        assertEquals("Northwind", n.client?.name)
        assertTrue(n.hasAudio)
        assertEquals(3_200L, n.transcriptData[1].startMs)
        assertEquals(listOf("SPEAKER_00" to "Speaker 1", "SPEAKER_01" to "Sam"), n.speakers.map { it.voice to it.name })
        assertEquals("Write it up", n.actionItems[0].name)
        assertEquals("Sam to write the kick-off up by Friday", n.actionItems[0].detail)
        assertEquals("Book the room", n.actionItems[1].name); assertNull(n.actionItems[1].detail)
        assertEquals(
            "Kick-off\nNorthwind, 22 Dec at 10:00\n\nWe agreed the scope.\n\nDecisions\n- Ship in March\n\nAction items\n- Write it up (Sam), done\n- Book the room\n\nDates\n- 2 March: launch\n- 2027-01-05\n\nFollow-ups\n- Send the deck",
            n.shareText(ZoneOffset.UTC).replace(Regex("22 Dec[^\n]*10:00"), "22 Dec at 10:00"),
        )
    }

    @Test fun `one still waiting has nulls where the lists go, and a new state doesn't break it`() {
        val n = note("""{"recording":{"id":"n2","title":"Voice note","startedAt":null,"durationMs":null,"status":"AWAITING_TRANSCRIPT","summary":null,"client":null,"summaryError":null,"decisions":null,"analysis":null,"transcriptData":null,"osUpload":null,"actionItems":[]}}""")
        assertEquals(0, n.transcriptData.size + n.decisions.size + n.speakers.size)
        assertFalse(n.hasAudio)
        assertEquals("No transcript yet", n.status.state?.label)
        val list = FoundryJson.decodeFromString<NoteList>("""{"recordings":[{"id":"a","title":"A","status":"DREAMING","osUpload":{"id":"x"}}],"clients":[]}""")
        assertEquals(NoteStatus.UNKNOWN, list.recordings[0].status)
        assertNull(list.recordings[0].status.state)
    }

    @Test fun `search looks for every word in the title, the summary and the client`() {
        val rows = FoundryJson.decodeFromString<NoteList>("""{"recordings":[{"id":"a","title":"Kick-off","summary":"Scope agreed","client":{"id":"c","name":"Northwind","slug":"n"}},{"id":"b","title":"Idea","summary":null}]}""").recordings
        fun ids(query: String, filter: NoteFilter = NoteFilter.ALL) = Notes.find(rows, query, filter).map { it.id }
        assertEquals(listOf("a", "b"), ids(" "))
        assertEquals(listOf("a"), ids("north SCOPE"))
        assertEquals(emptyList<String>(), ids("scope idea"))
        assertEquals(listOf("a"), ids("", NoteFilter.FILED)); assertEquals(listOf("b"), ids("", NoteFilter.NOT_FILED))
    }

    @Test fun `times read as people say them`() {
        assertEquals(listOf("0:42", "12:05", "1:03:20"), listOf(42_000L, 725_000L, 3_800_000L).map(Notes::clock))
        assertEquals(listOf("42 sec", "1 min", "12 min", "1 hr", "1 hr 3 min"), listOf(42_000L, 61_000L, 725_000L, 3_600_000L, 3_800_000L).map(Notes::length))
        val lines = note(full).transcriptData
        assertEquals(listOf(0, 0, 1, 1), listOf(0L, 3_000L, 3_200L, 90_000L).map { Notes.lineAt(lines, it) })
        assertEquals(-1, Notes.lineAt(emptyList(), 5))
    }

    @Test fun `changes send only what changed, and taking a note out of its client says so`() {
        assertEquals("""{"title":"New name"}""", body(NotesApi.change("n1", title = " New name ")))
        assertEquals("""{"clientId":null}""", body(NotesApi.change("n1", client = FieldChange.clear)))
        assertEquals("""{"clientId":"c1"}""", body(NotesApi.change("n1", client = FieldChange("c1"))))
        assertEquals("""{"speakers":{"SPEAKER_00":"Sam Lead"}}""", body(NotesApi.change("n1", names = mapOf("SPEAKER_00" to "Sam:\nLead "))))
        assertEquals("api/recordings/uploads/a%2Fb/segments/3", NotesApi.putPart("a/b", 3, ByteArray(1), "x").path)
    }
}
