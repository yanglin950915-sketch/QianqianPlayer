package com.qianqian.player

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsParserTest {
    @Test fun parsesMultipleLrcTimestamps() {
        val parsed = LrcParser.parse("[00:01.20][00:02.30]Hello")
        assertEquals(2, parsed.size)
        assertEquals(1200L, parsed[0].timeMs)
        assertEquals(2300L, parsed[1].timeMs)
        assertEquals("Hello", parsed[0].text)
    }

    @Test fun appliesLrcOffset() {
        val parsed = LrcParser.parse("[offset:500]\n[00:01.00]Hello")
        assertEquals(1500L, parsed.single().timeMs)
    }

    @Test fun parsesEnhancedWordTimestamps() {
        val parsed = EnhancedLrcParser.parse("[00:01.00]<00:01.00>Hello <00:01.50>world")
        assertEquals(1, parsed.size)
        assertEquals(listOf("Hello", "world"), parsed.single().words.map { it.text })
        assertEquals(1500L, parsed.single().words[1].startMs)
    }

    @Test fun shiftsLyricLinesWithoutNegativeTimes() {
        val shifted = LyricsTiming.shift(listOf(LrcLine(200L, "a")), -500L)
        assertEquals(0L, shifted.single().timeMs)
    }
}
