package dev.noteshot.app.export

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
