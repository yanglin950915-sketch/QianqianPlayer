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

    @Test fun serializesEditableLrcWithCentisecondTimestamps() {
        val raw = LrcEditor.serialize(listOf(LrcLine(1234L, "第一句"), LrcLine(61_005L, "第二句")))
        assertEquals("[00:01.23]第一句\\n[01:01.00]第二句", raw)
        assertEquals(2, LrcParser.parse(raw).size)
        assertEquals(true, LrcEditor.validate("无时间戳歌词也允许保存"))
    }
}


class UnifiedPlaybackQueueTest {
    private fun item(provider: String, id: String) = UnifiedQueueEntry(
        providerId = provider, trackId = id, title = "Track $id", artist = "Artist"
    )

    @Test fun keepsProviderIdentityForSameTrackId() {
        val queue = UnifiedPlaybackQueue()
        queue.add(item("netease", "100"))
        queue.add(item("bilibili", "100"))
        assertEquals(2, queue.items.size)
        assertEquals("netease", queue.items[0].providerId)
        assertEquals("bilibili", queue.items[1].providerId)
    }

    @Test fun advancesAndRepeatsAcrossMixedSources() {
        val queue = UnifiedPlaybackQueue(listOf(item("local", "1"), item("netease", "2")))
        assertEquals("local", queue.current?.providerId)
        assertEquals("netease", queue.next()?.providerId)
        assertEquals(null, queue.next())
        assertEquals("local", queue.next(repeatAll = true)?.providerId)
    }

    @Test fun movingItemsKeepsCurrentTrackSelected() {
        val queue = UnifiedPlaybackQueue(listOf(item("local", "1"), item("netease", "2"), item("bilibili", "3")))
        queue.select(1)
        queue.move(1, 2)
        assertEquals("2", queue.current?.trackId)
        assertEquals("bilibili", queue.items[1].providerId)
    }

    @Test fun removingCurrentItemSelectsNextValidItem() {
        val queue = UnifiedPlaybackQueue(listOf(item("local", "1"), item("netease", "2"), item("bilibili", "3")))
        queue.select(1)
        queue.removeAt(1)
        assertEquals("3", queue.current?.trackId)
        queue.removeAt(0)
        assertEquals(0, queue.currentIndex)
    }
}
