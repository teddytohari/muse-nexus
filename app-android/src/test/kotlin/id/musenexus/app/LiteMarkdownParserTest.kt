package id.musenexus.app

import id.musenexus.app.ui.components.LiteMarkdownParser
import id.musenexus.app.ui.components.MarkdownBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiteMarkdownParserTest {

    @Test
    fun parsesHeadingsBulletsParagraphsAndCodeBlocks() {
        val md = """
            # Judul Utama
            Paragraf pertama baris satu
            baris dua

            - item A
            * item B

            ```kotlin
            val x = 42
            ```
        """.trimIndent().replace("\n", "\r\n")

        val blocks = LiteMarkdownParser.parse(md)
        assertEquals(5, blocks.size)
        assertEquals(MarkdownBlock.Heading(1, "Judul Utama"), blocks[0])
        assertEquals(MarkdownBlock.Paragraph("Paragraf pertama baris satu\nbaris dua"), blocks[1])
        assertEquals(MarkdownBlock.BulletItem("item A"), blocks[2])
        assertEquals(MarkdownBlock.BulletItem("item B"), blocks[3])
        assertEquals(MarkdownBlock.CodeBlock("kotlin", "val x = 42"), blocks[4])
    }

    @Test
    fun handlesEmptyAndUnclosedCodeBlockSafely() {
        assertTrue(LiteMarkdownParser.parse("").isEmpty())
        val blocks = LiteMarkdownParser.parse("```text\nbelum ditutup")
        assertEquals(1, blocks.size)
        assertEquals(MarkdownBlock.CodeBlock("text", "belum ditutup"), blocks[0])
    }
}
