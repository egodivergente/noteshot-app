package dev.noteshot.app.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dev.noteshot.app.MainActivity
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.R
import dev.noteshot.app.editor.EditorActivity
import dev.noteshot.app.ui.Haptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * User-enabled foreground service (`specialUse`) hosting a slim edge trigger handle and an
 * optional ephemeral ○ / ✕ gesture pad over other apps.
 */
class EdgeTriggerService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: CapturePreferences

    private var handleView: EdgeHandleView? = null
    private var handleLp: WindowManager.LayoutParams? = null
    private var pullIndicatorView: PullIndicatorView? = null
    private var pullIndicatorLp: WindowManager.LayoutParams? = null
    private var gesturePadView: GesturePadView? = null

    private var collectorsStarted = false
    private var isForeground = false
    private var safetyRestoreRunnable: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
        prefs = (application as NoteShotApp).prefs
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            prefs.update { it.copy(edgeEnabled = false) }
            teardownOverlays()
            CaptureSessionState.setEdgeRunning(false)
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        val canDraw = Settings.canDrawOverlays(this)
        // The handle goes first: when the system brings the service back on its own, a visible
        // overlay is what lets it run in the foreground again.
        if (canDraw) ensureHandleAttached(prefs.current)
        if (!startAsForeground()) {
            // The setting stays on, so opening the app puts the handle back.
            teardownOverlays()
            CaptureSessionState.setEdgeRunning(false)
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        if (!canDraw) {
            prefs.update { it.copy(edgeEnabled = false) }
            CaptureSessionState.setEdgeRunning(false)
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        CaptureSessionState.setEdgeRunning(true)
        startCollectorsIfNeeded()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        serviceScope.cancel()
        teardownOverlays()
        CaptureSessionState.setEdgeRunning(false)
        super.onDestroy()
    }

    private fun startCollectorsIfNeeded() {
        if (collectorsStarted) return
        collectorsStarted = true

        serviceScope.launch {
            prefs.settings.collect { settings ->
                if (!settings.edgeEnabled || !Settings.canDrawOverlays(this@EdgeTriggerService)) {
                    teardownOverlays()
                    CaptureSessionState.setEdgeRunning(false)
                    stopServiceCleanly()
                    return@collect
                }
                applyHandleSettings(settings)
            }
        }

        serviceScope.launch {
            CaptureSessionState.editorInForeground.collect { inEditor ->
                val hv = handleView ?: return@collect
                val lp = handleLp ?: return@collect
                hv.hiddenByEditor = inEditor
                if (inEditor) {
                    dismissGesturePad()
                    dismissPullIndicator()
                    lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                } else {
                    lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                }
                runCatching { windowManager.updateViewLayout(hv, lp) }
                hv.invalidate()
            }
        }

        serviceScope.launch {
            CaptureSessionState.sessionActive.collect { active ->
                handleView?.sessionActive = active
                handleView?.invalidate()
            }
        }

        serviceScope.launch {
            CaptureBridge.overlayResults.collect { result ->
                safetyRestoreRunnable?.let { handler.removeCallbacks(it) }
                safetyRestoreRunnable = null
                handleView?.setHiddenForCapture(false)
                when (result) {
                    is CaptureBridge.Result.Done -> {
                        runCatching {
                            startActivity(
                                EditorActivity.intent(
                                    this@EdgeTriggerService,
                                    result.projectId,
                                    result.captureId,
                                    isNew = true,
                                ),
                            )
                        }
                    }
                    CaptureBridge.Result.Failed ->
                        Toast.makeText(this@EdgeTriggerService, R.string.capture_failed, Toast.LENGTH_SHORT).show()
                    is CaptureBridge.Result.SilentSaved ->
                        if (result.askNote) QuickNoteActivity.start(this@EdgeTriggerService, result)
                    CaptureBridge.Result.SessionReady -> Unit
                }
            }
        }
    }

    private fun ensureHandleAttached(settings: CaptureSettings) {
        if (handleView != null) {
            applyHandleSettings(settings)
            return
        }
        val hv = EdgeHandleView(this)
        val lp = WindowManager.LayoutParams(
            dp(TOUCH_WIDTH_DP).roundToInt(),
            dp(settings.edgeHeightDp).roundToInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        handleView = hv
        handleLp = lp
        applyHandleLayoutParams(settings, lp)
        if (CaptureSessionState.editorInForeground.value) {
            hv.hiddenByEditor = true
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        hv.sessionActive = CaptureSessionState.sessionActive.value
        hv.applySettings(settings)
        runCatching { windowManager.addView(hv, lp) }
    }

    private fun applyHandleSettings(settings: CaptureSettings) {
        val hv = handleView ?: return
        val lp = handleLp ?: return
        hv.applySettings(settings)
        applyHandleLayoutParams(settings, lp)
        runCatching { windowManager.updateViewLayout(hv, lp) }
    }

    private fun applyHandleLayoutParams(settings: CaptureSettings, lp: WindowManager.LayoutParams) {
        val (_, screenH) = screenBounds()
        val heightPx = dp(settings.edgeHeightDp).roundToInt()
        val minY = dp(48f).roundToInt()
        val maxY = (screenH - dp(64f) - heightPx).roundToInt().coerceAtLeast(minY)
        lp.width = dp(TOUCH_WIDTH_DP).roundToInt()
        lp.height = heightPx
        lp.gravity = Gravity.TOP or if (settings.edgeSide == EdgeSide.Left) Gravity.START else Gravity.END
        lp.x = 0
        lp.y = (minY + (maxY - minY) * settings.edgePositionFraction).roundToInt().coerceIn(minY, maxY)
    }

    private fun showPullIndicator(settings: CaptureSettings, centerY: Int) {
        if (pullIndicatorView != null) return
        val indicator = PullIndicatorView(this, settings.edgeSide)
        val sizePx = dp(92f).roundToInt()
        val lp = WindowManager.LayoutParams(
            sizePx,
            sizePx * 2,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or if (settings.edgeSide == EdgeSide.Left) Gravity.START else Gravity.END
            x = 0
            y = (centerY - sizePx).coerceAtLeast(0)
        }
        pullIndicatorView = indicator
        pullIndicatorLp = lp
        runCatching { windowManager.addView(indicator, lp) }
    }

    private fun updatePullIndicator(progress: Float, armed: Boolean) {
        pullIndicatorView?.update(progress, armed)
    }

    private fun dismissPullIndicator() {
        val v = pullIndicatorView ?: return
        pullIndicatorView = null
        pullIndicatorLp = null
        runCatching { windowManager.removeView(v) }
    }

    private fun openGesturePad() {
        if (gesturePadView != null || CaptureSessionState.editorInForeground.value) return
        val settings = prefs.current
        val pad = GesturePadView(
            context = this,
            crossAction = settings.crossAction,
            hapticsEnabled = settings.hapticsEnabled,
            onRecognized = { gesture ->
                dismissGesturePad()
                when (gesture) {
                    RecognizedGesture.Circle -> triggerCapture(silentSave = false)
                    RecognizedGesture.Cross -> when (settings.crossAction) {
                        CrossGestureAction.QuickSave -> triggerCapture(silentSave = true)
                        CrossGestureAction.OpenEditor -> triggerCapture(silentSave = false)
                        CrossGestureAction.Cancel -> Unit
                    }
                    RecognizedGesture.Unknown -> Unit
                }
            },
            onCancel = { dismissGesturePad() },
        )
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        gesturePadView = pad
        runCatching { windowManager.addView(pad, lp) }
    }

    private fun dismissGesturePad() {
        val pad = gesturePadView ?: return
        gesturePadView = null
        runCatching { windowManager.removeView(pad) }
    }

    private fun triggerCapture(silentSave: Boolean) {
        dismissGesturePad()
        dismissPullIndicator()
        val hv = handleView
        hv?.setHiddenForCapture(true)

        safetyRestoreRunnable?.let { handler.removeCallbacks(it) }
        if (CaptureSessionState.sessionActive.value) {
            val restore = Runnable {
                safetyRestoreRunnable = null
                handleView?.setHiddenForCapture(false)
            }
            safetyRestoreRunnable = restore
            handler.postDelayed(restore, SAFETY_RESTORE_MS)
            handler.postDelayed({
                val intent = Intent(this, CaptureService::class.java)
                    .setAction(CaptureService.ACTION_CAPTURE_NOW)
                    .putExtra(CaptureService.EXTRA_SILENT_SAVE, silentSave)
                    .putExtra(CaptureService.EXTRA_DELAY_MS, 0L)
                    .putExtra(CaptureService.EXTRA_FOR_OVERLAY, true)
                startService(intent)
            }, OVERLAY_HIDE_SETTLE_MS)
        } else {
            val intent = Intent(this, CaptureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(CaptureActivity.EXTRA_KEEP_SESSION, prefs.current.keepSession)
                .putExtra(CaptureActivity.EXTRA_SILENT_SAVE, silentSave)
                .putExtra(CaptureActivity.EXTRA_DELAY_MS, 220L)
            runCatching { startActivity(intent) }
            handler.postDelayed({
                handleView?.setHiddenForCapture(false)
            }, ONE_SHOT_RESTORE_MS)
        }
    }

    private fun teardownOverlays() {
        dismissGesturePad()
        dismissPullIndicator()
        handleView?.let { v -> runCatching { windowManager.removeView(v) } }
        handleView = null
        handleLp = null
    }

    private fun stopServiceCleanly() {
        if (isForeground) {
            isForeground = false
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    /** False when Android does not allow it now (a restart in the background). */
    private fun startAsForeground(): Boolean {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.edge_notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val openAppIntent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val openPi = PendingIntent.getActivity(
            this,
            10,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val hideIntent = Intent(this, EdgeTriggerService::class.java).setAction(ACTION_STOP)
        val hidePi = PendingIntent.getService(
            this,
            11,
            hideIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_screenshot)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.edge_notification_text))
            .setContentIntent(openPi)
            .addAction(R.drawable.ic_close, getString(R.string.edge_notification_hide), hidePi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

        // Android 12+ throws an IllegalStateException when it refuses a start from the background.
        isForeground = try {
            if (Build.VERSION.SDK_INT >= 34) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: IllegalStateException) {
            Log.w(TAG, "edge handle not restarted in the background", e)
            false
        }
        return isForeground
    }

    @Suppress("DEPRECATION")
    private fun screenBounds(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= 30) {
            val b = windowManager.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val m = DisplayMetrics()
            getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }

    private fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    // ------------------------------------------------------------------------- EdgeHandleView

    private inner class EdgeHandleView(context: Context) : View(context) {
        private var currentSettings = prefs.current
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private val swipeThresholdPx = dp(SWIPE_THRESHOLD_DP)

        var hiddenByEditor = false
        var sessionActive = false
        private var hiddenForCapture = false
        private var repositioning = false
        private var draggingHorizontal = false
        private var armed = false
        private var gesturePadOpened = false

        private var downRawX = 0f
        private var downRawY = 0f
        private var downLpY = 0

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1f)
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        private val longPressRunnable = Runnable {
            if (draggingHorizontal || hiddenForCapture || hiddenByEditor) return@Runnable
            repositioning = true
            Haptics.longPress(this, currentSettings.hapticsEnabled)
            invalidate()
        }

        fun applySettings(settings: CaptureSettings) {
            currentSettings = settings
            invalidate()
        }

        fun setHiddenForCapture(hidden: Boolean) {
            if (hiddenForCapture == hidden) return
            hiddenForCapture = hidden
            invalidate()
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (Build.VERSION.SDK_INT >= 29 && width > 0 && height > 0) {
                val cap = dp(120f).roundToInt()
                systemGestureExclusionRects = listOf(Rect(0, 0, width, height.coerceAtMost(cap)))
            }
        }

        override fun onDraw(canvas: Canvas) {
            if (hiddenForCapture || hiddenByEditor) return
            val baseAlpha = when {
                repositioning -> 235
                else -> (currentSettings.edgeOpacity * 255f).roundToInt().coerceIn(0, 225)
            }
            if (baseAlpha == 0 && !sessionActive) return

            val pillW = dp(if (repositioning) 6f else 4.5f)
            val pillH = (height * 0.72f).coerceAtLeast(dp(36f))
            val top = (height - pillH) / 2f
            val inset = dp(2.5f)
            val left = if (currentSettings.edgeSide == EdgeSide.Left) inset else width - inset - pillW
            val rect = RectF(left, top, left + pillW, top + pillH)

            fillPaint.color = when {
                repositioning -> Color.argb(235, 30, 136, 229)
                sessionActive -> Color.argb(baseAlpha.coerceAtLeast(110), 76, 175, 80)
                else -> Color.argb(baseAlpha, 248, 249, 252)
            }
            borderPaint.color = Color.argb((baseAlpha * 0.65f).roundToInt().coerceIn(28, 160), 20, 22, 26)
            val radius = pillW / 2f
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
            canvas.drawRoundRect(rect, radius, radius, borderPaint)

            if (sessionActive && !repositioning) {
                dotPaint.color = Color.argb(220, 255, 255, 255)
                canvas.drawCircle(rect.centerX(), rect.top + dp(5f), dp(1.5f), dotPaint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (hiddenForCapture || hiddenByEditor) return false
            val lp = handleLp ?: return false

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    handler.removeCallbacks(longPressRunnable)
                    downRawX = event.rawX
                    downRawY = event.rawY
                    downLpY = lp.y
                    repositioning = false
                    draggingHorizontal = false
                    armed = false
                    gesturePadOpened = false
                    handler.postDelayed(longPressRunnable, LONG_PRESS_DELAY_MS)
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (repositioning) {
                        val (_, screenH) = screenBounds()
                        val minY = dp(48f).roundToInt()
                        val maxY = (screenH - dp(64f) - height).roundToInt().coerceAtLeast(minY)
                        lp.y = (downLpY + (event.rawY - downRawY)).roundToInt().coerceIn(minY, maxY)
                        runCatching { windowManager.updateViewLayout(this, lp) }
                        return true
                    }

                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (hypot(dx, dy) > touchSlop) {
                        handler.removeCallbacks(longPressRunnable)
                    }

                    val inwardPx = if (currentSettings.edgeSide == EdgeSide.Right) -dx else dx
                    if (currentSettings.edgeTriggerMode == EdgeTriggerMode.GesturePad) {
                        if (!gesturePadOpened && inwardPx > dp(16f)) {
                            gesturePadOpened = true
                            Haptics.gestureStart(this, currentSettings.hapticsEnabled)
                            openGesturePad()
                        }
                        return true
                    }

                    if (!draggingHorizontal && inwardPx > touchSlop * 0.8f && abs(inwardPx) > abs(dy) * 0.8f) {
                        draggingHorizontal = true
                        Haptics.gestureStart(this, currentSettings.hapticsEnabled)
                        showPullIndicator(currentSettings, lp.y + height / 2)
                    }
                    if (draggingHorizontal) {
                        val progress = (inwardPx / swipeThresholdPx).coerceIn(0f, 1.15f)
                        val nowArmed = inwardPx >= swipeThresholdPx
                        if (nowArmed != armed) {
                            armed = nowArmed
                            if (armed) {
                                Haptics.threshold(this, currentSettings.hapticsEnabled)
                            } else {
                                Haptics.tick(this, currentSettings.hapticsEnabled)
                            }
                        }
                        updatePullIndicator(progress, armed)
                    }
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    dismissPullIndicator()

                    if (repositioning) {
                        repositioning = false
                        val (_, screenH) = screenBounds()
                        val minY = dp(48f).roundToInt()
                        val maxY = (screenH - dp(64f) - height).roundToInt().coerceAtLeast(minY)
                        val span = (maxY - minY).coerceAtLeast(1)
                        val fraction = ((lp.y - minY).toFloat() / span.toFloat()).coerceIn(0.15f, 0.85f)
                        prefs.update { it.copy(edgePositionFraction = fraction) }
                        Haptics.confirm(this, currentSettings.hapticsEnabled)
                        invalidate()
                        return true
                    }

                    val isUp = event.actionMasked == MotionEvent.ACTION_UP
                    if (currentSettings.edgeTriggerMode == EdgeTriggerMode.Swipe) {
                        if (isUp && draggingHorizontal && armed) {
                            Haptics.confirm(this, currentSettings.hapticsEnabled)
                            triggerCapture(silentSave = false)
                        } else if (draggingHorizontal) {
                            Haptics.tick(this, currentSettings.hapticsEnabled)
                        }
                    } else if (isUp && !gesturePadOpened) {
                        Haptics.gestureStart(this, currentSettings.hapticsEnabled)
                        openGesturePad()
                    }

                    draggingHorizontal = false
                    armed = false
                    gesturePadOpened = false
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }

    // ------------------------------------------------------------------------- PullIndicatorView

    private inner class PullIndicatorView(
        context: Context,
        private val side: EdgeSide,
    ) : View(context) {
        private var progress = 0f
        private var armed = false

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = dp(3f)
        }
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = dp(2.2f)
            color = Color.WHITE
        }

        fun update(newProgress: Float, isArmed: Boolean) {
            progress = newProgress
            armed = isArmed
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            if (progress <= 0.02f) return
            val clamped = progress.coerceIn(0f, 1f)
            val radius = dp(18f + 16f * clamped)
            val cx = if (side == EdgeSide.Right) width - radius * 0.45f else radius * 0.45f
            val cy = height / 2f

            bgPaint.color = if (armed) {
                Color.argb(230, 30, 136, 229)
            } else {
                Color.argb((180 * clamped).roundToInt().coerceAtLeast(45), 24, 26, 32)
            }
            canvas.drawCircle(cx, cy, radius, bgPaint)

            ringPaint.color = if (armed) Color.WHITE else Color.argb(190, 144, 202, 249)
            val arcRect = RectF(cx - radius + dp(3f), cy - radius + dp(3f), cx + radius - dp(3f), cy + radius - dp(3f))
            canvas.drawArc(arcRect, -90f, 360f * clamped, false, ringPaint)

            // Minimal viewfinder icon inside the bubble
            val box = dp(7f)
            val frameLeft = cx - box
            val frameTop = cy - box * 0.75f
            val frameRight = cx + box
            val frameBottom = cy + box * 0.75f
            canvas.drawRoundRect(RectF(frameLeft, frameTop, frameRight, frameBottom), dp(2f), dp(2f), iconPaint)
            canvas.drawCircle(cx, cy, dp(2.6f), iconPaint)
        }
    }

    companion object {
        const val ACTION_START = "dev.noteshot.app.edge.START"
        const val ACTION_STOP = "dev.noteshot.app.edge.STOP"

        private const val TOUCH_WIDTH_DP = 22f
        private const val SWIPE_THRESHOLD_DP = 56f
        private const val LONG_PRESS_DELAY_MS = 420L
        private const val OVERLAY_HIDE_SETTLE_MS = 70L
        private const val ONE_SHOT_RESTORE_MS = 700L
        private const val SAFETY_RESTORE_MS = 4000L
        private const val CHANNEL_ID = "edge_trigger"
        private const val NOTIFICATION_ID = 2
        private const val TAG = "NoteShot"

        fun start(context: Context) {
            val intent = Intent(context, EdgeTriggerService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, EdgeTriggerService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
