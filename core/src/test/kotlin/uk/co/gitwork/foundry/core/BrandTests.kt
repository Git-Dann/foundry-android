package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uk.co.gitwork.foundry.core.model.Brand

class BrandTests {
    @Test fun `an address finds its brand`() {
        assertEquals(Brand.FIGMA, Brand.of("https://www.figma.com/design/abc"))
        assertEquals(Brand.MIRO, Brand.of("miro.com/app/board/x"))
        assertEquals(Brand.SLACK, Brand.of("https://acme.slack.com/archives/C1"))
        assertEquals(Brand.GOOGLE_DOCS, Brand.of("https://docs.google.com/document/d/1"))
        assertEquals(Brand.GOOGLE_SHEETS, Brand.of("https://docs.google.com/spreadsheets/d/1"))
        assertEquals(Brand.FIREBASE, Brand.of("https://console.firebase.google.com/project/x"))
    }

    @Test fun `a lookalike does not`() =
        listOf("https://figma.com.example.test/x", "https://notgithub.com/x", "https://example.com/?next=slack.com", " ", "https://a b", null).forEach { assertNull(it, Brand.of(it)) }

    @Test fun `a platform's name will do`() {
        assertEquals(Brand.APP_STORE, Brand.ofPlatform("iOS"))
        assertEquals(Brand.GOOGLE_PLAY, Brand.ofPlatform("GOOGLE_PLAY"))
        assertNull(Brand.ofPlatform("API"))
    }
}
