package com.qianqian.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CueSheetParserTest {
    @Test fun parsesAlbumAndMultipleTracksWithExactCdFrames() {
        val cue = """
            REM GENRE Rock
            TITLE "Album Title"
            PERFORMER "Album Artist"
            FILE "disc.flac" WAVE
              TRACK 01 AUDIO
                TITLE "First Song"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "Second Song"
                PERFORMER "Guest Artist"
                INDEX 00 03:14:20
                INDEX 01 03:16:00
              TRACK 03 AUDIO
                TITLE "Third Song"
                INDEX 01 07:02:37
        """.trimIndent()
        val result = CueSheetParser.parse(cue)
        assertEquals("Album Title", result.title)
        assertEquals("Album Artist", result.performer)
        val tracks = result.files.single().tracks
        assertEquals(3, tracks.size)
        assertEquals("Second Song", tracks[1].title)
        assertEquals("Guest Artist", tracks[1].performer)
        assertEquals(14570L, tracks[1].indexes[0])
        assertEquals(14700L, tracks[1].indexes[1])
        assertEquals(196000L, tracks[1].startMs)
    }

    @Test fun supportsMultipleAudioFilesAndPregap() {
        val result = CueSheetParser.parse("""
            FILE "one.flac" WAVE
            TRACK 01 AUDIO
            TITLE "One"
            INDEX 01 00:00:00
            PREGAP 00:02:00
            FILE "two.flac" WAVE
            TRACK 02 AUDIO
            TITLE "Two"
            INDEX 01 00:00:15
        """.trimIndent())
        assertEquals(2, result.files.size)
        assertEquals(2000L, result.files[0].tracks.single().pregapMs)
        assertEquals(200L, result.files[1].tracks.single().startMs)
    }

    @Test fun rejectsInvalidTimestampsAndMissingIndex() {
        val badTime = runCatching {
            CueSheetParser.parse("""FILE "disc.flac" WAVE
                TRACK 01 AUDIO
                INDEX 01 00:61:00""".trimIndent())
        }.exceptionOrNull()
        assertTrue(badTime is IllegalArgumentException)
        val missing = runCatching {
            CueSheetParser.parse("""FILE "disc.flac" WAVE
                TRACK 01 AUDIO
                TITLE "No index"""".trimIndent())
        }.exceptionOrNull()
        assertTrue(missing is IllegalArgumentException)
    }

    @Test fun usesIndexZeroWhenIndexOneIsAbsent() {
        val track = CueSheetParser.parse("""
            FILE "disc.flac" WAVE
            TRACK 01 AUDIO
            INDEX 00 00:00:00
        """.trimIndent()).files.single().tracks.single()
        assertEquals(0L, track.startMs)
        assertNull(track.indexes[1])
    }
}


class CueClipRangeTest {
    @org.junit.Test fun calculatesTrackBoundariesWithinEachSourceFile() {
        val sheet = CueSheetParser.parse("""
            FILE "disc.flac" WAVE
            TRACK 01 AUDIO
            TITLE "First"
            INDEX 01 00:00:00
            TRACK 02 AUDIO
            TITLE "Second"
            INDEX 01 03:14:20
            TRACK 03 AUDIO
            TITLE "Third"
            INDEX 01 05:00:00
        """.trimIndent())
        val ranges = sheet.files.single().clipRanges()
        org.junit.Assert.assertEquals(CueClipRange(0L, 194266L), ranges[0].second)
        org.junit.Assert.assertEquals(CueClipRange(194266L, 300000L), ranges[1].second)
        org.junit.Assert.assertEquals(CueClipRange(300000L, null), ranges[2].second)
    }

    @org.junit.Test fun doesNotJoinBoundariesAcrossSeparateFiles() {
        val sheet = CueSheetParser.parse("""
            FILE "one.flac" WAVE
            TRACK 01 AUDIO
            INDEX 01 00:00:00
            FILE "two.flac" WAVE
            TRACK 02 AUDIO
            INDEX 01 00:00:15
        """.trimIndent())
        org.junit.Assert.assertEquals(CueClipRange(0L, null), sheet.files[0].clipRanges().single().second)
        org.junit.Assert.assertEquals(CueClipRange(200L, null), sheet.files[1].clipRanges().single().second)
    }
}
