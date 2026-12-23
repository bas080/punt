package com.bas080.notificationreminders.utils

object TagHighlighter {

    private val NOTIFY_REGEX = Regex("(?i)#notify\\b")

    fun notifyRanges(text: String): List<IntRange> {
        return NOTIFY_REGEX.findAll(text).map { match ->
            val start = match.range.first
            var end = match.range.last + 1
            while (end > start && text[end - 1].isWhitespace()) {
                end--
            }
            start until end
        }.toList()
    }
}
