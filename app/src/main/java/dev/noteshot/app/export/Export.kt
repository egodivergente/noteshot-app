package dev.noteshot.app.export

import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Naming rules for the exported ZIP (pure JVM, unit-tested). */
object ExportNaming {

    /** Makes a project name safe for a file name; never returns an empty string. */
    fun sanitize(name: String): String =
        name.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), "_")
            .trim('_', '.')
            .ifEmpty { "proyecto" }

    /** `<project>_<yyyyMMdd-HHmm>.zip` */
    fun zipName(projectName: String, timeMillis: Long, zone: TimeZone = TimeZone.getDefault()): String =
        fileName(projectName, timeMillis, ExportFormat.Zip, zone)

    /** `<project>_<yyyyMMdd-HHmm>.<zip|pdf>` */
    fun fileName(projectName: String, timeMillis: Long, kind: ExportFormat, zone: TimeZone = TimeZone.getDefault()): String =
        "${sanitize(projectName)}_${format("yyyyMMdd-HHmm", timeMillis, zone)}.${kind.extension}"

    /** `001.png`, `002.png`, ... (1-based, creation order). */
    fun imageName(number: Int): String = String.format(Locale.ROOT, "%03d.png", number)

    /** `003-marca2.png`: the part of capture 3 around its mark 2, at full size. It sorts next to `003.png`. */
    fun markCropName(captureNumber: Int, markId: Int): String =
        String.format(Locale.ROOT, "%03d-marca%d.png", captureNumber, markId)

    /** ①, ②… as drawn on the image; plain `(21)` beyond the circled digits. */
    fun circled(number: Int): String = if (number in 1..20) (0x2460 + number - 1).toChar().toString() else "($number)"

    /** One line per capture: `number, file name, date-time`, plus `, caption` when it has one. */
    fun indexText(
        createdAt: List<Long>,
        zone: TimeZone = TimeZone.getDefault(),
        captions: List<String> = emptyList(),
    ): String =
        createdAt.withIndex().joinToString(separator = "\n", postfix = "\n") { (i, time) ->
            val caption = captions.getOrNull(i).orEmpty().replace(Regex("\\s+"), " ").trim()
            "${i + 1}, ${imageName(i + 1)}, ${format("yyyy-MM-dd HH:mm:ss", time, zone)}" +
                if (caption.isEmpty()) "" else ", $caption"
        }

    const val PROJECT_URL = "https://github.com/egodivergente/noteshot-app"
    const val AI_README_NAME = "LEEME-PARA-IA.md"

    /** Some chat apps accept only this many files per chat; beyond it the PDF guide is the better route. */
    const val CHAT_FILE_LIMIT = 20

    /**
     * Bilingual note placed in the ZIP so an AI or an agent knows what it is looking at. [marks] and
     * [crops] say whether the ZIP carries `marcas.json` and enlarged cuts, so nothing absent is described.
     */
    fun aiReadme(count: Int, marks: Boolean = false, crops: Boolean = false): String {
        val es = buildList {
            add("- Las marcas dibujadas (flechas, números, texto…) señalan lo que hay que revisar o corregir.")
            add("- Las zonas pixeladas ocultan datos privados a propósito: no intentes leerlas.")
            add("- index.txt lista cada captura: número, archivo, fecha y hora y, si existe, la nota de la persona. Esa nota es la instrucción principal de esa captura.")
            if (marks) add("- ${MarksJson.NAME} lista las marcas de cada captura como datos: tipo, posición en píxeles y, en los números, la nota escrita para ese número. La nota de un número es la instrucción concreta sobre ese punto.")
            if (crops) add("- ${markCropName(1, 2)} es la zona de la marca 2 de la captura 001 a tamaño real: úsala para ver el detalle. ${MarksJson.NAME} dice qué parte de la captura ocupa cada recorte.")
        }
        val en = buildList {
            add("- Drawn marks (arrows, numbers, text…) point to what needs review or fixing.")
            add("- Pixelated areas hide private data on purpose: do not try to read them.")
            add("- index.txt lists each capture: number, file, date and time and, if present, the person's note. That note is the main instruction for that capture.")
            if (marks) add("- ${MarksJson.NAME} lists the marks of each capture as data: type, position in pixels and, for numbers, the note written for that number. The note of a number is the concrete instruction about that spot.")
            if (crops) add("- ${markCropName(1, 2)} is the area of mark 2 of capture 001 at full size: use it to see the detail. ${MarksJson.NAME} tells which part of the capture each cut covers.")
        }
        return listOf(
            "# NoteShot · LEEME PARA IA / README FOR AI",
            "",
            "## Español",
            "Este paquete contiene $count capturas de pantalla, numeradas por orden de captura (001.png, 002.png…).",
            *es.toTypedArray(),
            "",
            "Revisa las capturas en orden, localiza cada marca y responde con el cambio concreto que propones para cada una.",
            "",
            "## English",
            "This package holds $count screenshots, numbered in capture order (001.png, 002.png…).",
            *en.toTypedArray(),
            "",
            "Go through the captures in order, find each mark and answer with the concrete change you propose for each one.",
            "",
            "---",
            "NoteShot · free and open source: $PROJECT_URL",
        ).joinToString("\n", postfix = "\n")
    }

    /**
     * Text sent along with the images: a header plus one numbered line per capture that has a note,
     * followed by the notes of its numbers ([numberNotes], one list per capture).
     */
    fun shareText(
        header: String,
        captions: List<String>,
        numberNotes: List<List<Pair<Int, String>>> = emptyList(),
    ): String {
        val lines = ArrayList<String>()
        captions.forEachIndexed { i, raw ->
            val caption = raw.replace(Regex("\\s+"), " ").trim()
            val notes = numberNotes.getOrNull(i).orEmpty()
            if (caption.isEmpty() && notes.isEmpty()) return@forEachIndexed
            lines.add(if (caption.isEmpty()) "${i + 1}." else "${i + 1}. $caption")
            notes.forEach { (number, note) -> lines.add("   ${circled(number)} $note") }
        }
        return if (lines.isEmpty()) header else header + "\n\n" + lines.joinToString("\n")
    }

    private fun format(pattern: String, time: Long, zone: TimeZone): String =
        SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = zone }.format(Date(time))
}

enum class ExportFormat(val extension: String, val mime: String) {
    Zip("zip", "application/zip"),
    Pdf("pdf", "application/pdf");

    companion object {
        fun of(extension: String?): ExportFormat = entries.firstOrNull { it.extension == extension } ?: Zip
    }
}

class ExportItem(val file: File, val createdAt: Long, val caption: String = "", val marks: CaptureMarks? = null)

/** Images copied as 001.png, 002.png… plus the text shared with them. */
class ImageShare(val files: List<File>, val text: String)

object ExportZip {
    /**
     * Writes 001.png, 002.png, ... in the given (creation) order, then index.txt and the AI note.
     *
     * With [crops], each image is followed by the enlarged cuts of its marks (`001-marca2.png`):
     * it receives an image and the boxes to cut from it and returns one PNG per box, or null for a
     * cut that could not be made (it is then simply left out). When any capture has marks,
     * `marcas.json` describes them all.
     */
    fun write(
        out: OutputStream,
        items: List<ExportItem>,
        zone: TimeZone = TimeZone.getDefault(),
        crops: ((File, List<PxBox>) -> List<ByteArray?>)? = null,
    ) {
        ZipOutputStream(out).use { zip ->
            val cropNames = HashMap<Pair<Int, Int>, String>()
            items.forEachIndexed { i, item ->
                zip.putNextEntry(ZipEntry(ExportNaming.imageName(i + 1)))
                item.file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                val wanted = item.marks?.marks.orEmpty().filter { it.crop != null }
                if (crops == null || wanted.isEmpty()) return@forEachIndexed
                val cuts = runCatching { crops(item.file, wanted.map { it.crop!! }) }.getOrNull().orEmpty()
                for ((m, mark) in wanted.withIndex()) {
                    val bytes = cuts.getOrNull(m) ?: continue
                    val name = ExportNaming.markCropName(i + 1, mark.id)
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                    cropNames[i + 1 to mark.id] = name
                }
            }
            zip.putNextEntry(ZipEntry("index.txt"))
            zip.write(ExportNaming.indexText(items.map { it.createdAt }, zone, items.map { it.caption }).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            val hasMarks = items.any { !it.marks?.marks.isNullOrEmpty() }
            if (hasMarks) {
                zip.putNextEntry(ZipEntry(MarksJson.NAME))
                zip.write(MarksJson.text(items) { capture, mark -> cropNames[capture to mark.id] }.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry(ExportNaming.AI_README_NAME))
            zip.write(ExportNaming.aiReadme(items.size, hasMarks, cropNames.isNotEmpty()).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }
}

/** Page geometry of the PDF guide, in PostScript points (pure JVM, unit-tested). */
object PdfLayout {
    const val PAGE_W = 595 // A4
    const val PAGE_H = 842
    const val MARGIN = 36f
    const val GAP = 12f

    /** Largest scale at which an image fits the box; never enlarges beyond [maxScale]. */
    fun fitScale(imageW: Int, imageH: Int, boxW: Float, boxH: Float, maxScale: Float = Float.MAX_VALUE): Float {
        if (imageW <= 0 || imageH <= 0 || boxW <= 0f || boxH <= 0f) return 0f
        return minOf(boxW / imageW, boxH / imageH, maxScale)
    }

    /** Power-of-two subsampling so the longer side stays at or under [maxSide]. */
    fun sampleSize(imageW: Int, imageH: Int, maxSide: Int): Int {
        var sample = 1
        while (maxOf(imageW, imageH) / sample > maxSide) sample *= 2
        return sample
    }
}

/** Shared ZIPs live in the cache only long enough for the receiving app to read them. */
object ExportCache {
    const val MAX_AGE_MS = 60 * 60 * 1000L

    fun stale(files: List<File>, now: Long, maxAgeMs: Long = MAX_AGE_MS): List<File> =
        files.filter { now - it.lastModified() >= maxAgeMs }

    fun deleteStale(dir: File, now: Long, maxAgeMs: Long = MAX_AGE_MS) {
        stale(dir.listFiles()?.toList() ?: emptyList(), now, maxAgeMs).forEach { it.delete() }
    }
}
