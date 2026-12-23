package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.co.gitwork.foundry.core.text.Markdown
import uk.co.gitwork.foundry.core.text.Markdown.Block
import uk.co.gitwork.foundry.core.text.Markdown.Item
import uk.co.gitwork.foundry.core.text.Markdown.Part
import uk.co.gitwork.foundry.core.text.Span
import uk.co.gitwork.foundry.core.text.inline
import uk.co.gitwork.foundry.core.text.plain

class MarkdownTests {
    @Test fun blocks() {
        val text = "# Title #\nOne\ntwo\n\n- a\n  carries on\n  - b\n1. c\n- [x] done\n\n> said\n> so\n---\n```\nx  y\n```\n| A | B |\n|---|:-:|\n| 1 |\nend"
        assertEquals(
            listOf(
                Block.Heading(1, "Title"),
                Block.Paragraph("One\ntwo"),
                Block.Items(listOf(Item(0, null, null, "a carries on"), Item(1, null, null, "b"), Item(0, 1, null, "c"), Item(0, null, true, "done"))),
                Block.Quote("said\nso"),
                Block.Rule,
                Block.Code("x  y"),
                Block.Table(listOf("A", "B"), listOf(listOf("1", ""))),
                Block.Paragraph("end"),
            ),
            Markdown.parse(text),
        )
    }

    @Test fun halfAnAnswerStillReads() {
        assertEquals(listOf(Block.Paragraph("Here:"), Block.Code("let a")), Markdown.parse("Here:\n```\nlet a"))
        assertEquals(listOf(Span("a **bol")), Markdown.inline("a **bol"))
    }

    @Test fun questionsFoldOpen() {
        val parts = Markdown.fold(Markdown.parse("Intro\n## Why?\nBecause.\n### Detail\nMore.\n## Next\nEnd"))
        assertEquals(4, parts.size)
        assertEquals(Part.Question("Why?", listOf(Block.Paragraph("Because."), Block.Heading(3, "Detail"), Block.Paragraph("More."))), parts[1])
    }

    @Test fun inlineMarks() {
        assertEquals(
            listOf(Span("a "), Span("b ", bold = true), Span("c", bold = true, italic = true), Span(" "), Span("d_e", code = true), Span(" "), Span("site", link = "https://x.test/a_b"), Span(" snake_case_name 2 * 3 * 4")),
            Markdown.inline("a **b _c_** `d_e` [site](https://x.test/a_b) snake_case_name 2 * 3 * 4"),
        )
        assertEquals(listOf(Span("see "), Span("https://x.test/a", link = "https://x.test/a"), Span(".")), Markdown.inline("see https://x.test/a."))
        assertEquals("Title\nBold and link", Markdown.plain("## Title\n**Bold** and [link](https://x.test)"))
    }
}
