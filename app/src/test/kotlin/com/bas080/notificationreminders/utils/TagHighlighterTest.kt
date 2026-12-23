package com.bas080.notificationreminders.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TagHighlighterTest {

    private fun highlightedText(text: String, range: IntRange): String =
        text.substring(range.first, range.last + 1)

    @Test
    fun testNotifyTagDoesNotHighlightTrailingWords() {
        val text = "Highlight of #notify highlights more words after #punt"
        val ranges = TagHighlighter.notifyRanges(text)

        assertEquals(1, ranges.size)
        assertEquals("#notify", highlightedText(text, ranges[0]))
    }

    @Test
    fun testNotifyTagAtEndOfText() {
        val text = "Mistral vibe #notify"
        val ranges = TagHighlighter.notifyRanges(text)

        assertEquals(1, ranges.size)
        assertEquals("#notify", highlightedText(text, ranges[0]))
    }

    @Test
    fun testNotifyTagAlone() {
        val ranges = TagHighlighter.notifyRanges("#notify")

        assertEquals(1, ranges.size)
        assertEquals("#notify", highlightedText("#notify", ranges[0]))
    }

    @Test
    fun testNoNotifyTagReturnsEmpty() {
        assertTrue(TagHighlighter.notifyRanges("Buy milk").isEmpty())
    }

    @Test
    fun testNotifyTagCaseInsensitive() {
        val text = "Call #NOTIFY mom"
        val ranges = TagHighlighter.notifyRanges(text)

        assertEquals(1, ranges.size)
        assertEquals("#NOTIFY", highlightedText(text, ranges[0]))
    }

    @Test
    fun testMultipleNotifyTags() {
        val text = "#notify one #notify two"
        val ranges = TagHighlighter.notifyRanges(text)

        assertEquals(2, ranges.size)
        assertEquals("#notify", highlightedText(text, ranges[0]))
        assertEquals("#notify", highlightedText(text, ranges[1]))
    }

    @Test
    fun testNotifyTagFollowedByPunctuation() {
        val text = "Reminder #notify, important"
        val ranges = TagHighlighter.notifyRanges(text)

        assertEquals(1, ranges.size)
        assertEquals("#notify", highlightedText(text, ranges[0]))
    }

    @Test
    fun testNotifyTagWithAttachedDurationDoesNotMatch() {
        assertTrue(TagHighlighter.notifyRanges("Meeting #notify1d").isEmpty())
    }
}
