package com.qianqian.player

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkinPackageReaderTest {
    private fun skinFile(xml: String, extraEntries: Map<String, String> = emptyMap()): File {
        val file = File.createTempFile("qianqian-skin-", ".skn")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("Skin.xml"))
            zip.write(xml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("player.bmp"))
            zip.write(byteArrayOf(0x42, 0x4d))
            zip.closeEntry()
            extraEntries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        file.deleteOnExit()
        return file
    }

    @Test fun readsV7RootMetadataAndWindowNames() {
        val file = skinFile(
            """<?xml version="1.0" encoding="UTF-8"?>
                <skin version="2" name="Classic V7" author="TTPlayer" transparent_color="#ff00ff">
                    <player_window image="player.bmp">
                        <play position="10,20,40,50" image="play.bmp"/>
                    </player_window>
                    <mini_window image="mini.bmp"/>
                </skin>""".trimIndent()
        )
        val info = SkinPackageReader.inspect(file)
        assertEquals("Classic V7", info.name)
        assertEquals("TTPlayer", info.author)
        assertEquals(0xffff00ff.toInt(), info.transparentColor)
        assertTrue(info.windowNames.contains("player_window"))
        assertTrue(info.windowNames.contains("mini_window"))
        assertTrue(info.imageResources.contains("player.bmp"))
        val playerWindow = info.windowLayouts.first { it.name == "player_window" }
        assertEquals(1, playerWindow.controls.size)
        assertEquals(SkinRect(10, 20, 40, 50), playerWindow.controls.single().position)
        assertEquals("play.bmp", playerWindow.controls.single().image)
        assertTrue(info.windowLayouts.any { it.name == "mini_window" && it.controls.isEmpty() })
    }

    @Test fun readsPairedControlElementsAndKeepsTheirAttributes() {
        val file = skinFile(
            """<skin version="2" name="Paired">
                <player_window image="player.bmp">
                    <play position="1,2,31,42" image="play.bmp" image_down="play_down.bmp" image_on="play_on.bmp" text="PLAY" font_size="12" text_color="#FFFFFF"></play>
                    <lyric position="40,2,70,42" image="lyric.bmp"/>
                </player_window>
            </skin>""".trimIndent()
        )
        val controls = SkinPackageReader.inspect(file).windowLayouts.first().controls
        assertEquals(2, controls.size)
        assertEquals("play.bmp", controls[0].image)
        assertEquals("play_down.bmp", controls[0].attributes["image_down"])
        assertEquals("play_on.bmp", controls[0].attributes["image_on"])
        assertEquals("PLAY", controls[0].attributes["text"])
        assertEquals("12", controls[0].attributes["font_size"])
        assertEquals("#FFFFFF", controls[0].attributes["text_color"])
        assertEquals(SkinRect(1, 2, 31, 42), controls[0].position)
        assertEquals("lyric.bmp", controls[1].image)
    }

    @Test fun resolvesGenericV7ButtonsByActionName() {
        val file = skinFile(
            """<skin version="2" name="Generic">
                <player_window image="player.bmp">
                    <button name="play" position="1,2,31,42" image="play.bmp"/>
                    <button command="next" position="40,2,70,42" image="next.bmp"/>
                </player_window>
            </skin>""".trimIndent()
        )
        val controls = SkinPackageReader.inspect(file).windowLayouts.first().controls
        assertEquals(listOf("play", "next"), controls.map { it.name })
    }

    @Test fun readsEmbeddedAndCompanionV7AppearanceSettings() {
        val file = skinFile(
            """<skin version="2" name="TT-07" author="vivi">
                <player_window image="player.bmp"><play position="1,2,3,4" image="play.bmp"/></player_window>
            </skin>""".trimIndent(),
            mapOf(
                "Visual.xml" to """<ttplayer_visual><Visual SpectrumTopColor="#123456" TextColor="#112233"/></ttplayer_visual>""",
                "Lyric.xml" to """<ttplayer_lyric><Lyric TextColor="#223344" HilightColor="#ffffff" BkgndColor="#000000"/></ttplayer_lyric>""",
                "Playlist.xml" to """<ttplayer_playlist><PlayList Color_Text="#334455" Color_Bkgnd="#101010"/></ttplayer_playlist>"""
            )
        )
        val config = File.createTempFile("qianqian-v7-config-", ".skn.xml").apply {
            writeText(
                """<?xml version="1.0" encoding="UTF-8"?>
                    <ttplayer>
                      <Player PlayerWnd="1,2,300,180" LyricVisible="1"/>
                      <Visual SpectrumTopColor="#abcdef"/>
                      <Lyric HilightColor="#00ff00"/>
                      <PlayList Color_Bkgnd="#202020"/>
                    </ttplayer>""".trimIndent(),
                Charsets.UTF_8
            )
            deleteOnExit()
        }
        val info = SkinPackageReader.inspect(file, config)
        assertEquals("1,2,300,180", info.theme.player["playerwnd"])
        assertEquals("#abcdef", info.theme.visual["spectrumtopcolor"])
        assertEquals("#223344", info.theme.lyric["textcolor"])
        assertEquals("#00ff00", info.theme.lyric["hilightcolor"])
        assertEquals("#202020", info.theme.playlist["color_bkgnd"])
        assertEquals(config, info.settingsFile)
    }

    @Test fun acceptsLegacySkinVersionAndXyWidthHeightCoordinates() {
        val file = skinFile("""<skin version="1" name="Legacy">
            <player_window x="2" y="3" width="320" height="180">
                <button name="play" x="10" y="12" width="30" height="24" image="play.bmp"/>
            </player_window>
        </skin>""")
        val info = SkinPackageReader.inspect(file)
        assertEquals(SkinRect(2, 3, 322, 183), info.windowLayouts.first().position)
        assertEquals(SkinRect(10, 12, 40, 36), info.windowLayouts.first().controls.single().position)
    }

    @Test fun parsesRectanglesWithWhitespaceAndSemicolonSeparators() {
        val file = skinFile("""<skin version="2" name="Rect">
            <player_window position="0; 0; 400; 200">
                <play position=" 10 20 40 50 " image="play.bmp"/>
            </player_window>
        </skin>""")
        assertEquals(SkinRect(10, 20, 40, 50), SkinPackageReader.inspect(file).windowLayouts.first().controls.single().position)
    }
}
