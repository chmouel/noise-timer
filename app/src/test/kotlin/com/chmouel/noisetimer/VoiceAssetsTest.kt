package com.chmouel.noisetimer

import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAssetsTest {
    @Test
    fun `voice defaults match the device language regardless of region`() {
        assertEquals(VoiceLanguage.PORTUGUESE, VoiceLanguage.deviceDefault(Locale.forLanguageTag("pt-BR")))
        assertEquals(VoiceLanguage.FRENCH, VoiceLanguage.deviceDefault(Locale.CANADA_FRENCH))
        assertEquals(VoiceLanguage.ENGLISH, VoiceLanguage.deviceDefault(Locale.JAPAN))
    }

    @Test
    fun `every recording has text and a bundled mono Opus file for each language`() {
        val languages = VoiceLanguage.entries.map { it.code }
        val sources = File("../hack/voices")
        for (code in languages) assertTrue(File(sources, "$code.txt").readText().isNotBlank())
        val clips = listOf("clips", "shuffle").flatMap { name ->
            val rows = File(sources, "$name.tsv").readLines()
            assertEquals(listOf("id") + languages, rows.first().split('\t'))
            rows.drop(1).map { line ->
                val fields = line.split('\t')
                assertEquals(languages.size + 1, fields.size)
                assertTrue(fields.all { it.isNotBlank() })
                if (name == "shuffle") "shuffle/${fields.first()}" else fields.first()
            }
        }
        assertEquals(515, clips.toSet().size)
        for (language in VoiceLanguage.entries) {
            val root = File("src/main/assets/voices/${language.code}")
            val files = root.walk().filter { it.isFile }.toList()
            assertEquals(clips.map { "$it.ogg" }.sorted(), files.map { it.relativeTo(root).path }.sorted())
            for (file in files) {
                val header = file.readBytes()
                assertEquals(file.path, "OggS", String(header, 0, 4))
                assertEquals(file.path, "OpusHead", String(header, 28, 8))
                assertEquals(file.path, 1, header[37].toInt())
            }
        }
    }
}
