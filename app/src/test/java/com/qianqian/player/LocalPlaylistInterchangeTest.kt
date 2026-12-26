package com.qianqian.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uPlaylistCodecTest {
    @Test fun parsesExtendedEntriesAndWindowsPaths() {
        val parsed = M3uPlaylistCodec.parse("\uFEFF#EXTM3U\r\n#EXTINF:215,Artist - Song\r\nD:\\Music\\album.flac\r\n#EXTINF:-1,Unknown\r\ncontent://media/external/audio/7\r\n")
        assertEquals(2, parsed.entries.size)
        assertEquals("Artist - Song", parsed.entries[0].title)
        assertEquals(215L, parsed.entries[0].durationSeconds)
        assertEquals("D:\\Music\\album.flac", parsed.entries[0].path)
        assertEquals(-1L, parsed.entries[1].durationSeconds)
    }

    @Test fun encodeAndParseRoundTrip() {
        val original = listOf(M3uEntry("/storage/emulated/0/Music/a.mp3", "Artist - A", 188, 12000L, 180000L, "A", "Artist", "Album"), M3uEntry("/storage/emulated/0/Music/b.flac", "B", -1))
        val restored = M3uPlaylistCodec.parse(M3uPlaylistCodec.encode(original))
        assertEquals(original, restored.entries)
    }

    @Test fun matchesRelativeAndWindowsPathsWithoutGuessingAmbiguousNames() {
        val catalog = listOf(
            "/storage/emulated/0/Music/Artist/Album/song.mp3" to "track-a",
            "/storage/emulated/0/Other/song.mp3" to "track-b"
        )
        assertEquals("track-a", M3uTrackMatcher.match("Artist\\Album\\song.mp3", catalog))
        assertEquals("track-a", M3uTrackMatcher.match("D:\\Music\\Artist\\Album\\song.mp3", catalog))
        assertEquals(null, M3uTrackMatcher.match("song.mp3", catalog))
        assertEquals("track-a", M3uTrackMatcher.match("content://media/audio/1", catalog, mapOf("content://media/audio/1" to "track-a")))
    }

    @Test fun rejectsEmptyOrCommentOnlyFiles() {
        assertTrue(runCatching { M3uPlaylistCodec.parse("#EXTM3U\n#PLAYLIST:Empty") }.isFailure)
        assertTrue(runCatching { M3uPlaylistCodec.encode(emptyList()) }.isFailure)
    }
}
