package dev.noteshot.app.export

import org.junit.Assert.assertArrayEquals
import dev.noteshot.app.model.MarkerLayer
import dev.noteshot.app.model.RectLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.TimeZone
import java.util.zip.ZipInputStream

class ExportTest {

    private val utc = TimeZone.getTimeZone("UTC")
    // 2026-11-28 09:05:07 UTC
    private val t0 = 1_795_856_707_000L

    @Test
    fun zipNameFollowsProjectAndTimestamp() {
        assertEquals("General_20261128-0905.zip", ExportNaming.zipName("General", t0, utc))
    }

    @Test
    fun zipNameUsesTheGivenTimeZone() {
        val madrid = TimeZone.getTimeZone("Europe/Madrid") // UTC+1 in November
        assertEquals("General_20261128-1005.zip", ExportNaming.zipName("General", t0, madrid))
    }

    @Test
    fun sanitizeReplacesUnsafeCharactersAndSpaces() {
        assertEquals("Mi_app_v2", ExportNaming.sanitize("  Mi app: v2  ".replace(":", "")))
        assertEquals("a_b_c", ExportNaming.sanitize("a/b\\c"))
        assertEquals("Diseño_móvil", ExportNaming.sanitize("Diseño móvil"))
        assertEquals("proyecto", ExportNaming.sanitize("  ...  "))
        assertEquals("proyecto", ExportNaming.sanitize(""))
    }

    @Test
    fun imageNamesAreZeroPaddedAndOrdered() {
        assertEquals("001.png", ExportNaming.imageName(1))
        assertEquals("012.png", ExportNaming.imageName(12))
        assertEquals("1000.png", ExportNaming.imageName(1000))
    }

    @Test
    fun indexHasOneLinePerCapture() {
        val text = ExportNaming.indexText(listOf(t0, t0 + 61_000L), utc)
        assertEquals(
            "1, 001.png, 2026-11-28 09:05:07\n2, 002.png, 2026-11-28 09:06:08\n",
            text,
        )
        assertEquals(2, text.trim().lines().size)
    }

    @Test
    fun indexCarriesTheCaptionOnOneLine() {
        val text = ExportNaming.indexText(listOf(t0, t0 + 1000L), utc, listOf("Abre  Ajustes\ny pulsa Wi-Fi", "  "))
        assertEquals(
            "1, 001.png, 2026-11-28 09:05:07, Abre Ajustes y pulsa Wi-Fi\n2, 002.png, 2026-11-28 09:05:08\n",
            text,
        )
    }

    @Test
    fun fileNameFollowsTheFormat() {
        assertEquals("General_20261128-0905.pdf", ExportNaming.fileName("General", t0, ExportFormat.Pdf, utc))
        assertEquals(ExportFormat.Zip, ExportFormat.of(null))
        assertEquals(ExportFormat.Zip, ExportFormat.of("rar"))
        assertEquals(ExportFormat.Pdf, ExportFormat.of("pdf"))
    }

    @Test
    fun pdfImageFitsTheBoxWithoutDistortion() {
        // Tall phone screenshot in a 523 x 700 box: height is the limit.
        assertEquals(700f / 2992f, PdfLayout.fitScale(1344, 2992, 523f, 700f), 1e-6f)
        // Wide image: width is the limit.
        assertEquals(523f / 4000f, PdfLayout.fitScale(4000, 1000, 523f, 700f), 1e-6f)
        assertEquals(0f, PdfLayout.fitScale(0, 100, 523f, 700f), 0f)
        assertEquals(1, PdfLayout.sampleSize(1344, 1999, 2000))
        assertEquals(2, PdfLayout.sampleSize(1344, 2992, 2000))
        assertEquals(4, PdfLayout.sampleSize(8000, 100, 2000))
    }

    @Test
    fun zipContainsImagesInOrderThenIndex() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val files = (1..3).map { i -> File(dir, "src$i").apply { writeBytes(byteArrayOf(i.toByte(), 9, 9)) } }
            val items = files.mapIndexed { i, f -> ExportItem(f, t0 + i * 1000L) }
            val out = ByteArrayOutputStream()
            ExportZip.write(out, items, utc)

            val names = ArrayList<String>()
            val contents = HashMap<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    names.add(e.name)
                    contents[e.name] = zip.readBytes()
                }
            }
            assertEquals(listOf("001.png", "002.png", "003.png", "index.txt", "LEEME-PARA-IA.md"), names)
            val readme = String(contents.getValue("LEEME-PARA-IA.md"), Charsets.UTF_8)
            assertTrue(readme.contains("3 capturas"))
            assertTrue(readme.contains("3 screenshots"))
            assertTrue(readme.contains(ExportNaming.PROJECT_URL))
            assertArrayEquals(byteArrayOf(1, 9, 9), contents["001.png"])
            assertArrayEquals(byteArrayOf(3, 9, 9), contents["003.png"])
            val index = String(contents.getValue("index.txt"), Charsets.UTF_8)
            assertEquals(3, index.trim().lines().size)
            assertTrue(index.startsWith("1, 001.png, 2026-11-28 09:05:07"))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun unzip(bytes: ByteArray): Pair<List<String>, Map<String, ByteArray>> {
        val names = ArrayList<String>()
        val contents = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                names.add(e.name)
                contents[e.name] = zip.readBytes()
            }
        }
        return names to contents
    }

    /** Capture 1 with a number that has a note and a frame; capture 2 with nothing drawn on it. */
    private fun itemsWithMarks(dir: File): List<ExportItem> {
        val layers = listOf(
            MarkerLayer(1, 300f, 400f, 42f, "más a la izquierda"),
            RectLayer(2, 600f, 1000f, 900f, 1300f, 0xFFE53935.toInt(), 9f),
        )
        return listOf(
            ExportItem(File(dir, "a").apply { writeBytes(byteArrayOf(1)) }, t0, "botón desalineado", Marks.of(layers, 1080, 2400)),
            ExportItem(File(dir, "b").apply { writeBytes(byteArrayOf(2)) }, t0 + 1000L, "", Marks.of(emptyList(), 1080, 2400)),
        )
    }

    @Test
    fun zipCarriesTheMarksAndTheCutsThatCouldBeMade() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val asked = ArrayList<List<PxBox>>()
            val out = ByteArrayOutputStream()
            ExportZip.write(out, itemsWithMarks(dir), utc) { _, boxes ->
                asked.add(boxes)
                boxes.mapIndexed { i, _ -> if (i == 0) byteArrayOf(7, 7) else null } // the second cut fails
            }
            val (names, contents) = unzip(out.toByteArray())
            assertEquals(listOf("001.png", "001-marca1.png", "002.png", "index.txt", "marcas.json", "LEEME-PARA-IA.md"), names)
            assertArrayEquals(byteArrayOf(7, 7), contents["001-marca1.png"])
            // Cuts are asked for once, only for the capture that has marks, in the order of the marks.
            assertEquals(listOf(listOf(PxBox(0, 100, 600, 700), PxBox(552, 952, 948, 1348))), asked)
            val marks = String(contents.getValue("marcas.json"), Charsets.UTF_8)
            assertTrue(marks.contains("\"note\": \"más a la izquierda\""))
            assertTrue(marks.contains("001-marca1.png"))
            assertFalse(marks.contains("001-marca2.png")) // a cut that is not in the ZIP is not announced
            val readme = String(contents.getValue("LEEME-PARA-IA.md"), Charsets.UTF_8)
            assertTrue(readme.contains("marcas.json"))
            assertTrue(readme.contains("001-marca2.png"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun zipWithoutCutsStillListsTheMarks() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val expected = listOf("001.png", "002.png", "index.txt", "marcas.json", "LEEME-PARA-IA.md")
            val plain = ByteArrayOutputStream()
            ExportZip.write(plain, itemsWithMarks(dir), utc)
            val (names, contents) = unzip(plain.toByteArray())
            assertEquals(expected, names)
            assertFalse(String(contents.getValue("marcas.json"), Charsets.UTF_8).contains("crop"))
            val readme = String(contents.getValue("LEEME-PARA-IA.md"), Charsets.UTF_8)
            assertTrue(readme.contains("marcas.json"))
            assertFalse(readme.contains("-marca"))

            // Cutting can fail as a whole (an image that cannot be read): the export is still complete.
            val broken = ByteArrayOutputStream()
            ExportZip.write(broken, itemsWithMarks(dir), utc) { _, _ -> error("unreadable") }
            assertEquals(expected, unzip(broken.toByteArray()).first)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun readmeOnlyDescribesWhatTheZipCarries() {
        val plain = ExportNaming.aiReadme(2)
        assertFalse(plain.contains("marcas.json"))
        val withMarks = ExportNaming.aiReadme(2, marks = true)
        assertTrue(withMarks.contains("marcas.json"))
        assertFalse(withMarks.contains("-marca"))
        val withCuts = ExportNaming.aiReadme(2, marks = true, crops = true)
        assertTrue(withCuts.contains("001-marca2.png"))
        // Both languages say the same.
        assertEquals(2, Regex("marcas\\.json lista|marcas\\.json lists").findAll(withCuts).count())
    }

    @Test
    fun cutNamesSortNextToTheirCapture() {
        assertEquals("003-marca2.png", ExportNaming.markCropName(3, 2))
        assertEquals("012-marca10.png", ExportNaming.markCropName(12, 10))
        assertTrue(listOf("003.png", "004.png", "003-marca2.png").sorted().indexOf("003-marca2.png") < 2)
    }

    @Test
    fun circledNumbersLookLikeTheOnesOnTheImage() {
        assertEquals("①", ExportNaming.circled(1))
        assertEquals("⑳", ExportNaming.circled(20))
        assertEquals("(21)", ExportNaming.circled(21))
        assertEquals("(0)", ExportNaming.circled(0))
    }

    @Test
    fun shareTextAddsTheNotesOfTheNumbers() {
        val text = ExportNaming.shareText(
            "3 capturas.",
            listOf("botón desalineado", "", ""),
            listOf(listOf(1 to "más a la izquierda", 3 to "sobra"), listOf(2 to "falta el icono"), emptyList()),
        )
        assertEquals(
            "3 capturas.\n\n1. botón desalineado\n   ① más a la izquierda\n   ③ sobra\n2.\n   ② falta el icono",
            text,
        )
    }

    @Test
    fun emptyProjectStillProducesAnIndex() {
        val out = ByteArrayOutputStream()
        ExportZip.write(out, emptyList(), utc)
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            assertEquals("index.txt", zip.nextEntry?.name)
        }
    }

    @Test
    fun shareTextListsOnlyCapturesWithANote() {
        val text = ExportNaming.shareText("3 capturas.", listOf("botón  desalineado", "", "falta   el título"))
        assertEquals("3 capturas.\n\n1. botón desalineado\n3. falta el título", text)
    }

    @Test
    fun shareTextIsJustTheHeaderWithoutNotes() {
        assertEquals("2 capturas.", ExportNaming.shareText("2 capturas.", listOf("", "  ")))
    }

    @Test
    fun staleExportsAreOnlyTheOldOnes() {
        val dir = java.nio.file.Files.createTempDirectory("exports").toFile()
        try {
            val now = 10_000_000L
            val old = java.io.File(dir, "old.zip").apply { writeText("a"); setLastModified(now - ExportCache.MAX_AGE_MS) }
            val fresh = java.io.File(dir, "fresh.zip").apply { writeText("b"); setLastModified(now - 60_000L) }
            assertEquals(listOf(old), ExportCache.stale(listOf(old, fresh), now))
            ExportCache.deleteStale(dir, now)
            assertEquals(listOf("fresh.zip"), dir.list()!!.toList())
            ExportCache.deleteStale(java.io.File(dir, "missing"), now) // a missing folder is not an error
        } finally {
            dir.deleteRecursively()
        }
    }
}
