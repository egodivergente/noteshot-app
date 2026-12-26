package dev.noteshot.app.capture

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import dev.noteshot.app.MainActivity
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.R
import dev.noteshot.app.editor.EditorActivity
import dev.noteshot.app.model.CaptureData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.max

/**
 * Entry from the system share sheet: images sent to NoteShot become captures of the active
 * project. One image opens the editor; several open the project. This is the route that needs no
 * screen-capture consent: take a normal screenshot and share it here.
 */
class ImportActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            finish() // the import is already running; staying would leave an invisible screen on top
            return
        }
        val shared = readUris(intent)
        val uris = shared.filter { it.scheme == "content" }.take(MAX_IMAGES)
        val app = application as NoteShotApp
        lifecycleScope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching {
                    val project = app.repo.getOrCreateActiveProject()
                    val start = System.currentTimeMillis()
                    val ids = uris.mapIndexedNotNull { i, uri ->
                        val bitmap = decode(uri) ?: return@mapIndexedNotNull null
                        // +i keeps the order in which the images were shared.
                        val data = CaptureData(UUID.randomUUID().toString(), project.id, start + i, bitmap.width, bitmap.height)
                        val stored = runCatching {
                            app.repo.writeBase(project.id, data.id, bitmap)
                            app.repo.saveCapture(data)
                        }.isSuccess
                        bitmap.recycle()
                        if (!stored) app.repo.deleteCapture(project.id, data.id)
                        data.id.takeIf { stored }
                    }
                    project.id to ids
                }.getOrNull()
            }
            val ids = imported?.second.orEmpty()
            if (ids.isNotEmpty() && ids.size < shared.size) {
                val text = getString(R.string.import_partial, ids.size, shared.size)
                Toast.makeText(this@ImportActivity, text, Toast.LENGTH_LONG).show()
            }
            when {
                imported == null || ids.isEmpty() ->
                    Toast.makeText(this@ImportActivity, R.string.import_failed, Toast.LENGTH_SHORT).show()
                ids.size == 1 ->
                    startActivity(EditorActivity.intent(this@ImportActivity, imported.first, ids[0], isNew = true))
                else -> startActivity(
                    Intent(this@ImportActivity, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_OPEN_PROJECT, imported.first)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                )
            }
            finish()
        }
    }

    @Suppress("DEPRECATION")
    private fun readUris(intent: Intent?): List<Uri> = when (intent?.action) {
        Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        else -> emptyList()
    }

    /** Decodes with EXIF orientation applied, downsampled so that no side exceeds [MAX_SIDE]. */
    private fun decode(uri: Uri): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            var sample = 1
            while (max(info.size.width, info.size.height) / sample > MAX_SIDE) sample *= 2
            decoder.setTargetSampleSize(sample)
        }
    }.getOrNull()

    private companion object {
        const val MAX_SIDE = 4096
        const val MAX_IMAGES = 50
    }
}
