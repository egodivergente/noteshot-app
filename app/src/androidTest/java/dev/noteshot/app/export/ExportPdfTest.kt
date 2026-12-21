package dev.noteshot.app.export

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class ExportPdfTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun onePagePerCaptureAndTheImageIsOnThePage() {
        val dir = File(context.cacheDir, "pdf-test").apply { deleteRecursively(); mkdirs() }
        try {
            val items = listOf(Color.RED to "Abre Ajustes", Color.BLUE to "").mapIndexed { i, (color, caption) ->
                val file = File(dir, "$i.png")
                val bitmap = Bitmap.createBitmap(1344, 2992, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
                FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                ExportItem(file, 1_795_856_707_000L + i, caption)
            }
            val pdf = File(dir, "out.pdf")
            FileOutputStream(pdf).use { ExportPdf.write(it, "Prueba", items) }

            assertTrue(pdf.readBytes().copyOf(4).contentEquals("%PDF".toByteArray()))
            PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                assertEquals(2, renderer.pageCount)
                renderer.openPage(0).use { page ->
                    assertEquals(PdfLayout.PAGE_W, page.width)
                    val render = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                    render.eraseColor(Color.WHITE)
                    page.render(render, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    // Centre of the page is inside the red screenshot; the top-left corner is margin.
                    val centre = render.getPixel(page.width / 2, page.height / 2)
                    assertTrue(Color.red(centre) > 200 && Color.green(centre) < 60 && Color.blue(centre) < 60)
                    assertEquals(Color.WHITE, render.getPixel(5, 5))
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    /** A page without its image must fail the export: otherwise the captures could be deleted after it. */
    @Test
    fun anUnreadableImageFailsTheExport() {
        val dir = File(context.cacheDir, "pdf-test-missing").apply { deleteRecursively(); mkdirs() }
        try {
            val broken = File(dir, "broken.png").apply { writeText("not a png") }
            for (file in listOf(File(dir, "missing.png"), broken)) {
                val result = runCatching {
                    FileOutputStream(File(dir, "out.pdf")).use { ExportPdf.write(it, "Prueba", listOf(ExportItem(file, 0L, ""))) }
                }
                assertTrue(file.name, result.exceptionOrNull() is java.io.IOException)
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
