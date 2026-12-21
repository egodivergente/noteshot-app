package dev.noteshot.app.capture

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import dev.noteshot.app.R
import dev.noteshot.app.ui.Haptics
import kotlin.math.hypot

/**
 * Full-screen translucent gesture pad allowing the user to draw a circle (○) or cross (✕).
 * Supports both single-stroke circles and two-stroke crosses (`\` + `/`) within a 650 ms window.
 */
class GesturePadView(
    context: Context,
    private val crossAction: CrossGestureAction,
    private val hapticsEnabled: Boolean,
    private val onRecognized: (RecognizedGesture) -> Unit,
    private val onCancel: () -> Unit,
) : View(context) {

    private enum class FeedbackState { Drawing, Confirmed, Rejected }

    private val handler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val minGestureSizePx = dp(64f)

    private val currentStroke = ArrayList<StrokePoint>()
    private var pendingFirstStroke: List<StrokePoint>? = null
    private val livePath = Path()
    private val pendingPath = Path()

    private var state = FeedbackState.Drawing
    private var hintText = defaultHint()
    private var downX = 0f
    private var downY = 0f
    private var movedBeyondSlop = false
    private var pressingClose = false
    private var dismissing = false

    private var closeCenterX = 0f
    private var closeCenterY = 0f
    private val closeTouchRadius = dp(28f)
    private val closeVisualRadius = dp(18f)

    private val scrimPaint = Paint().apply {
        color = Color.argb(74, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(218, 22, 24, 29)
        style = Paint.Style.FILL
    }
    private val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(56, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = sp(13.5f)
        textAlign = Paint.Align.CENTER
    }
    private val closeGlyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(2f)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = dp(12f)
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = dp(5f)
    }

    private val secondStrokeTimeout = Runnable {
        if (dismissing || pendingFirstStroke == null) return@Runnable
        pendingFirstStroke = null
        pendingPath.reset()
        showRejection()
    }

    private val resetRejectionRunnable = Runnable {
        if (dismissing) return@Runnable
        state = FeedbackState.Drawing
        hintText = defaultHint()
        livePath.reset()
        currentStroke.clear()
        invalidate()
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestFocus()
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && !dismissing) {
            dismissing = true
            Haptics.tick(this, hapticsEnabled)
            onCancel()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        closeCenterX = w - dp(34f)
        closeCenterY = dp(64f)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)

        // Top hint pill
        val textW = hintPaint.measureText(hintText)
        val pillW = (textW + dp(32f)).coerceAtMost(width - dp(96f))
        val pillH = dp(38f)
        val pillLeft = ((width - pillW) / 2f).coerceAtLeast(dp(16f))
        val pillTop = dp(45f)
        val pillRect = RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
        canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillBgPaint)
        canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillBorderPaint)
        val textY = pillRect.centerY() - (hintPaint.descent() + hintPaint.ascent()) / 2f
        canvas.drawText(hintText, pillRect.centerX(), textY, hintPaint)

        // Top-right close button
        canvas.drawCircle(closeCenterX, closeCenterY, closeVisualRadius, pillBgPaint)
        canvas.drawCircle(closeCenterX, closeCenterY, closeVisualRadius, pillBorderPaint)
        val arm = dp(6f)
        canvas.drawLine(closeCenterX - arm, closeCenterY - arm, closeCenterX + arm, closeCenterY + arm, closeGlyphPaint)
        canvas.drawLine(closeCenterX + arm, closeCenterY - arm, closeCenterX - arm, closeCenterY + arm, closeGlyphPaint)

        val (glowColor, mainColor) = when (state) {
            FeedbackState.Drawing -> Color.argb(115, 66, 165, 245) to Color.WHITE
            FeedbackState.Confirmed -> Color.argb(145, 76, 175, 80) to Color.rgb(165, 240, 175)
            FeedbackState.Rejected -> Color.argb(135, 239, 83, 80) to Color.rgb(255, 168, 165)
        }
        glowPaint.color = glowColor
        strokePaint.color = mainColor

        if (!pendingPath.isEmpty) {
            canvas.drawPath(pendingPath, glowPaint)
            canvas.drawPath(pendingPath, strokePaint)
        }
        if (!livePath.isEmpty) {
            canvas.drawPath(livePath, glowPaint)
            canvas.drawPath(livePath, strokePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (dismissing) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                handler.removeCallbacks(secondStrokeTimeout)
                handler.removeCallbacks(resetRejectionRunnable)
                downX = event.x
                downY = event.y
                movedBeyondSlop = false

                if (hypot(downX - closeCenterX, downY - closeCenterY) <= closeTouchRadius) {
                    pressingClose = true
                    return true
                }
                pressingClose = false
                if (state == FeedbackState.Rejected) {
                    state = FeedbackState.Drawing
                    hintText = defaultHint()
                }
                currentStroke.clear()
                livePath.reset()
                currentStroke.add(StrokePoint(downX, downY))
                livePath.moveTo(downX, downY)
                Haptics.gestureStart(this, hapticsEnabled)
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (pressingClose) return true
                val x = event.x
                val y = event.y
                if (!movedBeyondSlop && hypot(x - downX, y - downY) > touchSlop) {
                    movedBeyondSlop = true
                }
                val last = currentStroke.lastOrNull()
                if (last == null || hypot(x - last.x, y - last.y) >= 4f) {
                    currentStroke.add(StrokePoint(x, y))
                    livePath.lineTo(x, y)
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (pressingClose) {
                    pressingClose = false
                    if (hypot(event.x - closeCenterX, event.y - closeCenterY) <= closeTouchRadius * 1.25f) {
                        dismissing = true
                        Haptics.tick(this, hapticsEnabled)
                        onCancel()
                    }
                    return true
                }
                handleStrokeComplete()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                pressingClose = false
                currentStroke.clear()
                livePath.reset()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleStrokeComplete() {
        val stroke = currentStroke.toList()
        val first = pendingFirstStroke

        if (!movedBeyondSlop && first == null) {
            dismissing = true
            Haptics.tick(this, hapticsEnabled)
            onCancel()
            return
        }

        if (first != null) {
            pendingFirstStroke = null
            val two = GestureRecognizer.recognizeTwoStrokes(first, stroke, minGestureSizePx)
            if (two == RecognizedGesture.Cross) {
                confirmGesture(RecognizedGesture.Cross)
                return
            }
            val single = GestureRecognizer.recognizeSingleStroke(stroke, minGestureSizePx)
            if (single == RecognizedGesture.Circle) {
                pendingPath.reset()
                confirmGesture(RecognizedGesture.Circle)
                return
            }
            pendingPath.reset()
            showRejection()
            return
        }

        val single = GestureRecognizer.recognizeSingleStroke(stroke, minGestureSizePx)
        if (single == RecognizedGesture.Circle) {
            confirmGesture(RecognizedGesture.Circle)
            return
        }

        if (GestureRecognizer.isPotentialCrossFirstStroke(stroke, minGestureSizePx)) {
            pendingFirstStroke = stroke
            pendingPath.set(livePath)
            livePath.reset()
            currentStroke.clear()
            hintText = context.getString(R.string.gesture_pad_second_stroke)
            Haptics.tick(this, hapticsEnabled)
            handler.postDelayed(secondStrokeTimeout, SECOND_STROKE_WINDOW_MS)
            invalidate()
            return
        }

        showRejection()
    }

    private fun confirmGesture(gesture: RecognizedGesture) {
        dismissing = true
        state = FeedbackState.Confirmed
        Haptics.confirm(this, hapticsEnabled)
        invalidate()
        handler.postDelayed({ onRecognized(gesture) }, CONFIRM_FLASH_MS)
    }

    private fun showRejection() {
        state = FeedbackState.Rejected
        hintText = context.getString(R.string.gesture_pad_retry)
        Haptics.reject(this, hapticsEnabled)
        invalidate()
        handler.postDelayed(resetRejectionRunnable, REJECT_FLASH_MS)
    }

    private fun defaultHint(): String = when (crossAction) {
        CrossGestureAction.QuickSave -> context.getString(R.string.gesture_pad_hint_quick)
        CrossGestureAction.OpenEditor -> context.getString(R.string.gesture_pad_hint_editor)
        CrossGestureAction.Cancel -> context.getString(R.string.gesture_pad_hint_cancel)
    }

    private fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    private fun sp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private companion object {
        const val SECOND_STROKE_WINDOW_MS = 650L
        const val CONFIRM_FLASH_MS = 90L
        const val REJECT_FLASH_MS = 450L
    }
}
