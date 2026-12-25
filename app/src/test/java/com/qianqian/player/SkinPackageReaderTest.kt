package com.qianqian.player

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkinPackageReaderTest {
    private fun skinFile(xml: String): File {
        val file = File.createTempFile("qianqian-skin-", ".skn")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("Skin.xml"))
            zip.write(xml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("player.bmp"))
            zip.write(byteArrayOf(0x42, 0x4d))
            zip.closeEntry()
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

    @Test fun rejectsUnsupportedSkinVersion() {
        val file = skinFile("""<skin version="1" name="Old"/>""")
        val error = runCatching { SkinPackageReader.inspect(file) }.exceptionOrNull()
        assertTrue(error?.message?.contains("不支持的千千静听皮肤格式版本") == true)
    }
}
