package uk.co.gitwork.foundry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A person's own to-dos are theirs alone, and no AI ever reads them (playbook, section 0). This reads the
 * source, so a new file that reaches for them fails here before anyone has to notice.
 */
class PrivacyWallTests {
    private val main = File("src/main/kotlin/uk/co/gitwork/foundry")
    private val files = main.walkTopDown().filter { it.extension == "kt" }.toList()
    private fun path(file: File) = file.relativeTo(main).invariantSeparatorsPath

    /** Where to-dos may be read. The widgets are the only other place they belong. */
    private val allowed = listOf("work/todos/", "widgets/")

    @Test fun `only the to-do screens and the widgets read to-dos`() {
        val readers = files.filter { "uk.co.gitwork.foundry.mywork" in it.readText() }.map(::path)
        assertTrue("The test is looking in the wrong place", readers.isNotEmpty())
        assertEquals(emptyList<String>(), readers.filter { file -> allowed.none(file::startsWith) })
    }

    @Test fun `nothing that reads to-dos can ask Dispatch`() {
        val asks = Regex("""DispatchApi|DispatchDraft|DispatchStream|DispatchRoute|api/dispatch|foundry\.dispatch""")
        val both = files.filter { "uk.co.gitwork.foundry.mywork" in it.readText() && asks.containsMatchIn(it.readText()) }
        assertEquals(emptyList<String>(), both.map(::path))
    }

    @Test fun `nothing of Dispatch's reaches the to-do screens`() {
        val dispatch = files.filter { path(it).startsWith("dispatch/") || "DispatchDraft" in it.readText() }
        assertEquals(emptyList<String>(), dispatch.filter { "work.todos" in it.readText() }.map(::path))
    }

    @Test fun `the shared core knows nothing of to-dos`() {
        val core = File("../core/src/main").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(core.isNotEmpty())
        assertEquals(emptyList<String>(), core.filter { "foundry.mywork" in it.readText() }.map { it.name })
    }
}
