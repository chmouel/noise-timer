package com.chmouel.noisetimer

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAssetsTest {
    @Test
    fun `every recording has text and a bundled mono Opus file for each language`() {
        val clips = listOf("clips", "shuffle").flatMap { name ->
            File("../hack/voices/$name.tsv").readLines().drop(1).map { line ->
                val fields = line.split('\t')
                assertEquals(3, fields.size)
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
