package dev.noteshot.app.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.FileProvider
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.R
import dev.noteshot.app.model.CaptureData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Handles both one-shot captures and reusable MediaProjection sessions.
 *
 * In session mode (Android 14+ friendly), one [MediaProjection] and one [VirtualDisplay] are
 * kept alive with `setSurface(null)` while idle, so subsequent captures re-attach a fresh
 * [ImageReader] surface without re-prompting the user.
 */
class CaptureService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var activeReader: ImageReader? = null
    private var vdWidth = 0
    private var vdHeight = 0
    private var vdDpi = 0
    private var isSessionMode = false
    private var isForeground = false
    private var capturingFrame = false
    private var pendingCaptureRunnable: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SESSION -> {
                if (!isForeground && projection == null) {
                    CaptureSessionState.onSessionStopped()
                    stopSelf()
                } else {
                    releaseProjection()
                    CaptureSessionState.onSessionStopped()
                    finishService()
                }
                return START_NOT_STICKY
            }

            ACTION_CAPTURE_NOW -> {
                val silentSave = intent.getBooleanExtra(EXTRA_SILENT_SAVE, false)
                val delayMs = intent.getLongExtra(EXTRA_DELAY_MS, 0L)
                val forOverlay = intent.getBooleanExtra(EXTRA_FOR_OVERLAY, false)
                if (projection == null || virtualDisplay == null) {
                    CaptureSessionState.onSessionStopped()
                    publishResult(CaptureBridge.Result.Failed, forOverlay)
                    if (!isForeground) stopSelf() else finishService()
                    return START_NOT_STICKY
                }
                scheduleCapture(silentSave, forOverlay, closeAfter = false, delayMs = delayMs)
                return START_NOT_STICKY
            }

            else -> {
                val keepSession = intent?.getBooleanExtra(EXTRA_KEEP_SESSION, false) ?: false
                val captureImmediately = intent?.getBooleanExtra(EXTRA_CAPTURE_IMMEDIATELY, true) ?: true
                val silentSave = intent?.getBooleanExtra(EXTRA_SILENT_SAVE, false) ?: false
                val delayMs = intent?.getLongExtra(EXTRA_DELAY_MS, SHADE_DELAY_MS) ?: SHADE_DELAY_MS
                val forOverlay = intent?.getBooleanExtra(EXTRA_FOR_OVERLAY, false) ?: false

                val projectName = (application as NoteShotApp).repo.getOrCreateActiveProject().name
                startAsForeground(sessionMode = keepSession, projectName = projectName, count = 0)
                releaseProjection()

                val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
                val data = intent?.let { readConsentIntent(it) }
                val newProjection = if (data == null) null else try {
                    getSystemService(MediaProjectionManager::class.java).getMediaProjection(resultCode, data)
                } catch (_: SecurityException) {
                    null
                }
                if (newProjection == null) {
                    CaptureSessionState.onSessionStopped()
                    fail(forOverlay)
                    return START_NOT_STICKY
                }

                val callback = object : MediaProjection.Callback() {
                    override fun onStop() {
                        handler.post {
                            if (projection === newProjection) {
                                releaseProjection()
                                CaptureSessionState.onSessionStopped()
                                finishService()
                            }
                        }
                    }
                }
                newProjection.registerCallback(callback, handler)

                val (w, h, dpi) = currentDisplaySpec()
                val vd = try {
                    newProjection.createVirtualDisplay(
                        "noteshot-capture",
                        w,
                        h,
                        dpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        null,
                        null,
                        handler,
                    )
                } catch (_: SecurityException) {
                    null
                }
                if (vd == null) {
                    runCatching { newProjection.unregisterCallback(callback) }
                    runCatching { newProjection.stop() }
                    CaptureSessionState.onSessionStopped()
                    fail(forOverlay)
                    return START_NOT_STICKY
                }

                projection = newProjection
                projectionCallback = callback
                virtualDisplay = vd
                vdWidth = w
                vdHeight = h
                vdDpi = dpi
                isSessionMode = keepSession

                if (keepSession) {
                    CaptureSessionState.onSessionStarted(projectName)
                    updateNotification(sessionMode = true, projectName = projectName, count = 0)
                }

                if (!captureImmediately) {
                    publishResult(CaptureBridge.Result.SessionReady, forOverlay)
                } else {
                    scheduleCapture(silentSave, forOverlay, closeAfter = !keepSession, delayMs = delayMs)
                }
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        releaseProjection()
        CaptureSessionState.onSessionStopped()
        super.onDestroy()
    }

    private fun scheduleCapture(silentSave: Boolean, forOverlay: Boolean, closeAfter: Boolean, delayMs: Long) {
        pendingCaptureRunnable?.let { handler.removeCallbacks(it) }
        val task = Runnable {
            pendingCaptureRunnable = null
            captureOneFrame(silentSave, forOverlay, closeAfter)
        }
        pendingCaptureRunnable = task
        if (delayMs > 0L) handler.postDelayed(task, delayMs) else handler.post(task)
    }

    private fun captureOneFrame(silentSave: Boolean, forOverlay: Boolean, closeAfter: Boolean) {
        val vd = virtualDisplay ?: run {
            fail(forOverlay)
            return
        }
        if (capturingFrame) return
        capturingFrame = true

        val (w, h, dpi) = currentDisplaySpec()
        if (w != vdWidth || h != vdHeight || dpi != vdDpi) {
            runCatching { vd.resize(w, h, dpi) }
            vdWidth = w
            vdHeight = h
            vdDpi = dpi
        }

        // Every look at the screen uses a surface of its own: the system composes a whole new frame
        // for it, while a surface kept in place can stay on a stale one (see ScreenSettle).
        val settle = ScreenSettle(SETTLE_MAX_MS)
        val startedAt = SystemClock.uptimeMillis()
        var reader: ImageReader? = null
        var latest: Image? = null // last look, kept in case the next one never arrives
        var looks = 0
        var done = false

        lateinit var lookRunnable: Runnable
        lateinit var nudgeRunnable: Runnable
        lateinit var timeoutRunnable: Runnable

        fun cleanupFrame() {
            handler.removeCallbacks(lookRunnable)
            handler.removeCallbacks(nudgeRunnable)
            handler.removeCallbacks(timeoutRunnable)
            runCatching { vd.setSurface(null) }
            runCatching { latest?.close() }
            latest = null
            runCatching { reader?.close() }
            if (activeReader === reader) activeReader = null
            reader = null
            capturingFrame = false
        }

        fun finish(bitmap: Bitmap?) {
            done = true
            cleanupFrame()
            if (bitmap != null) deliver(bitmap, silentSave, forOverlay) else publishResult(CaptureBridge.Result.Failed, forOverlay)
            if (closeAfter) {
                releaseProjection()
                finishService()
            }
        }

        fun latestBitmap(): Bitmap? = latest?.let { image -> runCatching { imageToBitmap(image, w, h) }.getOrNull() }

        fun onLook(source: ImageReader) {
            if (done || source !== reader || latest != null) return
            val image = runCatching { source.acquireLatestImage() }.getOrNull() ?: return
            handler.removeCallbacks(nudgeRunnable)
            latest = image
            looks++
            val now = SystemClock.uptimeMillis()
            if (settle.accepts(now, sample(image, w, h))) {
                Log.d(TAG, "capture taken after $looks looks, ${now - startedAt} ms")
                finish(latestBitmap())
            } else {
                handler.postDelayed(lookRunnable, LOOK_EVERY_MS)
            }
        }

        lookRunnable = Runnable {
            if (done) return@Runnable
            val before = reader
            val beforeImage = latest
            val next = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
            try {
                vd.setSurface(next.surface)
            } catch (_: RuntimeException) {
                next.close()
                done = true
                cleanupFrame()
                fail(forOverlay)
                return@Runnable
            }
            runCatching { beforeImage?.close() }
            runCatching { before?.close() }
            latest = null
            reader = next
            activeReader = next
            next.setOnImageAvailableListener({ onLook(it) }, handler)
            handler.postDelayed(nudgeRunnable, STATIC_NUDGE_MS)
        }
        nudgeRunnable = Runnable {
            if (!done && latest == null) runCatching { vd.resize(w, h, dpi) }
        }
        timeoutRunnable = Runnable {
            if (!done) finish(latestBitmap())
        }

        handler.postDelayed(timeoutRunnable, FRAME_TIMEOUT_MS)
        lookRunnable.run()
    }

    @Suppress("DEPRECATION")
    private fun currentDisplaySpec(): Triple<Int, Int, Int> {
        val dpi = resources.configuration.densityDpi
        return if (Build.VERSION.SDK_INT >= 30) {
            val bounds = getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
            Triple(bounds.width(), bounds.height(), dpi)
        } else {
            val metrics = DisplayMetrics()
            getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(metrics)
            Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        }
    }

    @Suppress("DEPRECATION")
    private fun readConsentIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        else intent.getParcelableExtra(EXTRA_DATA)

    /** Grid of pixels spread over the frame, enough to tell whether the screen is still changing. */
    private fun sample(image: Image, width: Int, height: Int): IntArray {
        val plane = image.planes[0]
        return IntArray(ScreenSettle.COLUMNS * ScreenSettle.ROWS) { i ->
            val x = (i % ScreenSettle.COLUMNS * 2 + 1) * width / (ScreenSettle.COLUMNS * 2)
            val y = (i / ScreenSettle.COLUMNS * 2 + 1) * height / (ScreenSettle.ROWS * 2)
            plane.buffer.getInt(y * plane.rowStride + x * plane.pixelStride)
        }
    }

    private fun imageToBitmap(image: Image, width: Int, height: Int): Bitmap {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * width
        val padded = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(plane.buffer)
        if (rowPadding == 0) return padded
        val cropped = Bitmap.createBitmap(padded, 0, 0, width, height)
        padded.recycle()
        return cropped
    }

    private fun deliver(bitmap: Bitmap, silentSave: Boolean, forOverlay: Boolean) {
        val app = application as NoteShotApp
        val project = app.repo.getOrCreateActiveProject()
        val data = CaptureData(
            id = UUID.randomUUID().toString(),
            projectId = project.id,
            createdAt = System.currentTimeMillis(),
            width = bitmap.width,
            height = bitmap.height,
        )
        if (isSessionMode) {
            CaptureSessionState.onSessionCapture(project.name)
            updateNotification(
                sessionMode = true,
                projectName = project.name,
                count = CaptureSessionState.sessionCaptureCount.value,
            )
        }

        if (silentSave) {
            val askNote = app.prefs.current.quickNote
            CaptureBridge.writeJobs[data.id] = app.appScope.launch {
                val saved = runCatching {
                    app.repo.writeBase(data.projectId, data.id, bitmap)
                    app.repo.saveFlattened(data.projectId, data.id, bitmap)
                    app.repo.saveCapture(data)
                }.isSuccess
                if (!saved) app.repo.deleteCapture(data.projectId, data.id) // no half-written capture
                bitmap.recycle()
                withContext(Dispatchers.Main) {
                    if (saved) {
                        runCatching {
                            val file = app.repo.imageFile(data.projectId, data.id)
                            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                            app.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newUri(app.contentResolver, "NoteShot", uri))
                        }
                        if (!askNote) {
                            Toast.makeText(
                                app,
                                app.getString(R.string.capture_quick_saved, project.name),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        publishResult(
                            CaptureBridge.Result.SilentSaved(project.name, project.id, data.id, askNote),
                            forOverlay,
                        )
                    } else {
                        Toast.makeText(app, R.string.capture_failed, Toast.LENGTH_SHORT).show()
                        publishResult(CaptureBridge.Result.Failed, forOverlay)
                    }
                }
            }
        } else {
            CaptureBridge.put(data.id, CaptureBridge.Pending(bitmap, data))
            publishResult(CaptureBridge.Result.Done(project.id, data.id), forOverlay)
            // Persist in the background so the editor does not wait for PNG encoding.
            // On failure (disk full) the editor still holds the bitmap and writes the base on save.
            CaptureBridge.writeJobs[data.id] = app.appScope.launch {
                runCatching {
                    app.repo.writeBase(data.projectId, data.id, bitmap)
                    app.repo.saveCapture(data)
                }
            }
        }
    }

    private fun publishResult(result: CaptureBridge.Result, forOverlay: Boolean) {
        if (forOverlay) CaptureBridge.publishOverlay(result) else CaptureBridge.publish(result)
    }

    private fun fail(forOverlay: Boolean) {
        publishResult(CaptureBridge.Result.Failed, forOverlay)
        releaseProjection()
        finishService()
    }

    private fun releaseProjection() {
        pendingCaptureRunnable?.let { handler.removeCallbacks(it) }
        pendingCaptureRunnable = null
        capturingFrame = false
        isSessionMode = false
        runCatching { virtualDisplay?.setSurface(null) }
        runCatching { activeReader?.close() }
        activeReader = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        projectionCallback?.let { cb ->
            runCatching { projection?.unregisterCallback(cb) }
        }
        projectionCallback = null
        runCatching { projection?.stop() }
        projection = null
    }

    private fun finishService() {
        isForeground = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.capture_notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    private fun buildNotification(sessionMode: Boolean, projectName: String, count: Int): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_screenshot)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (sessionMode) {
            val captureIntent = Intent(this, CaptureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(CaptureActivity.EXTRA_USE_SESSION, true)
            val capturePi = PendingIntent.getActivity(
                this,
                1,
                captureIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val stopIntent = Intent(this, CaptureService::class.java).setAction(ACTION_STOP_SESSION)
            val stopPi = PendingIntent.getService(
                this,
                2,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val contentText = if (count > 0) {
                resources.getQuantityString(R.plurals.capture_count, count, count)
            } else {
                getString(R.string.session_notification_ready)
            }
            builder
                .setContentTitle(getString(R.string.session_notification_title, projectName))
                .setContentText(contentText)
                .addAction(R.drawable.ic_screenshot, getString(R.string.session_action_capture), capturePi)
                .addAction(R.drawable.ic_stop, getString(R.string.session_action_stop), stopPi)
        } else {
            builder.setContentText(getString(R.string.capture_notification_text))
        }
        return builder.build()
    }

    private fun startAsForeground(sessionMode: Boolean, projectName: String, count: Int) {
        ensureChannel()
        isForeground = true
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(sessionMode, projectName, count),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
        )
    }

    private fun updateNotification(sessionMode: Boolean, projectName: String, count: Int) {
        if (!isForeground) return
        ensureChannel()
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(sessionMode, projectName, count))
    }

    companion object {
        const val ACTION_START_PROJECTION = "dev.noteshot.app.action.START_PROJECTION"
        const val ACTION_CAPTURE_NOW = "dev.noteshot.app.action.CAPTURE_NOW"
        const val ACTION_STOP_SESSION = "dev.noteshot.app.action.STOP_SESSION"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "consent_data"
        const val EXTRA_KEEP_SESSION = "keep_session"
        const val EXTRA_CAPTURE_IMMEDIATELY = "capture_immediately"
        const val EXTRA_SILENT_SAVE = "silent_save"
        const val EXTRA_DELAY_MS = "delay_ms"
        const val EXTRA_FOR_OVERLAY = "for_overlay"

        private const val SHADE_DELAY_MS = 300L
        private const val STATIC_NUDGE_MS = 350L
        private const val FRAME_TIMEOUT_MS = 3000L
        private const val LOOK_EVERY_MS = 120L
        private const val SETTLE_MAX_MS = 1200L
        private const val TAG = "NoteShot"
        private const val CHANNEL_ID = "capture"
        private const val NOTIFICATION_ID = 1
    }
}
