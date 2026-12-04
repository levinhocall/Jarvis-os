package com.jarvis.assistant.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMarkdownTest {
    @Test fun formatsHeadingsBulletsAndInlineCodeWithValidOffsets() {
        val result = ChatMarkdown.render("## Plan\n- Run `test()`\n  * Keep logs\nनमस्ते")
        assertEquals("Plan\n• Run test()\n  • Keep logs\nनमस्ते", result.text)
        assertEquals(listOf(ChatMarkdown.Kind.HEADING, ChatMarkdown.Kind.INLINE_CODE), result.spans.map { it.kind })
        assertEquals("Plan", result.text.substring(result.spans[0].start, result.spans[0].end))
        assertEquals(2, result.spans[0].level)
        assertEquals("test()", result.text.substring(result.spans[1].start, result.spans[1].end))
    }

    @Test fun rendersStreamingFencesAndDoesNotInterpretTheirContents() {
        val result = ChatMarkdown.render("Example:\n```kotlin\n# not a heading\n- not a bullet")
        assertEquals("Example:\n# not a heading\n- not a bullet", result.text)
        val tag = result.spans.single()
        assertEquals(ChatMarkdown.Kind.FENCED_CODE, tag.kind)
        assertEquals("# not a heading\n- not a bullet", result.text.substring(tag.start, tag.end))
    }

    @Test fun recognizesMatchingFenceAndLeavesLiteralHtmlAndLinksUntouched() {
        val result = ChatMarkdown.render("~~~text\n<iframe>\n~~~\n[Link](https://example.com) and \\`${'$'}x")
        assertEquals("<iframe>\n[Link](https://example.com) and `${'$'}x", result.text)
        assertEquals(ChatMarkdown.Kind.FENCED_CODE, result.spans.single().kind)
    }

    @Test fun longResponsesAndUnmatchedDelimitersRemainReadable() {
        val long = "# Ignored\n" + "a".repeat(70_000)
        assertEquals(ChatMarkdown.Rendered(long), ChatMarkdown.render(long))
        val unmatched = ChatMarkdown.render("An unmatched `token")
        assertEquals("An unmatched `token", unmatched.text)
        assertTrue(unmatched.spans.isEmpty())
    }
}
