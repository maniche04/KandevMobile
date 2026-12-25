package ca.mslab.forge.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ThreadCodeTest {
    @Test fun longFencesKeepTheSurroundingAnswerAndCompleteSource() {
        val code = "~~~kotlin\n1\n2\n3\n4\n5\n6\n~~~"
        val answer = "Before\n$code\nAfter"
        assertEquals(listOf(MarkdownBlock.Prose("Before"), MarkdownBlock.Code(code, 6, "kotlin"),
            MarkdownBlock.Prose("After")), markdownBlocks(answer, foldCode = true))
        assertEquals(listOf(MarkdownBlock.Prose(answer)), markdownBlocks(answer))
    }

    @Test fun streamingAndSingleLongLinesFoldButShortSnippetsStayInline() {
        val stream = "~~~\n" + "x".repeat(500)
        assertEquals(MarkdownBlock.Code(stream, 1, ""), markdownBlocks(stream, foldCode = true).single())
        val short = "~~~\nexample\n~~~"
        assertEquals(MarkdownBlock.Prose(short), markdownBlocks(short, foldCode = true).single())
    }

    @Test fun shorterFenceInsideAnExampleDoesNotExposeItsTableAsProse() {
        val code = "~~~~\n~~~\n|a|b|\n|---|---|\n|1|2|\n~~~\nend\n~~~~"
        assertEquals(MarkdownBlock.Code(code, 6, ""), markdownBlocks(code, foldCode = true).single())
    }
}
