package com.advik.ripple

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class RippleEyesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class Mode {
        EYES,
        CLOCK
    }

    private var currentMode: Mode = Mode.EYES
    private var targetLookX: Float = 0f
    private var targetLookY: Float = 0f
    private var currentLookX: Float = 0f
    private var currentLookY: Float = 0f

    private var animPhase: Float = 0f
    private var blinkProgress: Float = 0f
    private var isBlinking: Boolean = false

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#000000")
        style = Paint.Style.FILL
    }

    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E5FF")
        style = Paint.Style.FILL
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E5FF")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val handler = Handler(Looper.getMainLooper())

    private val frameRunnable = object : Runnable {
        override fun run() {
            animPhase += 0.06f
            currentLookX += (targetLookX - currentLookX) * 0.18f
            currentLookY += (targetLookY - currentLookY) * 0.18f
            updateBlink()
            invalidate()
            handler.postDelayed(this, 33L)
        }
    }

    private val blinkRunnable = object : Runnable {
        override fun run() {
            if (currentMode == Mode.EYES && !isBlinking) {
                isBlinking = true
                blinkProgress = 0f
            }
            val nextBlinkDelay = Random.nextLong(2200L, 4800L)
            handler.postDelayed(this, nextBlinkDelay)
        }
    }

    private val clockCycleRunnable = object : Runnable {
        override fun run() {
            if (currentMode == Mode.EYES) {
                currentMode = Mode.CLOCK
                invalidate()
                handler.postDelayed({
                    if (currentMode == Mode.CLOCK) {
                        currentMode = Mode.EYES
                        invalidate()
                    }
                }, 4500L)
            }
            val nextClockDelay = Random.nextLong(18000L, 35000L)
            handler.postDelayed(this, nextClockDelay)
        }
    }

    init {
        handler.post(frameRunnable)
        handler.postDelayed(blinkRunnable, 2400L)
        handler.postDelayed(clockCycleRunnable, 15000L)
    }

    fun setLookTarget(normX: Float, normY: Float) {
        targetLookX = normX.coerceIn(-1f, 1f)
        targetLookY = normY.coerceIn(-1f, 1f)
    }

    private fun updateBlink() {
        if (isBlinking) {
            blinkProgress += 0.22f
            if (blinkProgress >= 1f) {
                blinkProgress = 0f
                isBlinking = false
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f

        if (currentMode == Mode.CLOCK) {
            drawClock(canvas, cx, cy, w, h)
            return
        }

        val baseSize = min(w, h) * 0.25f
        val eyeW = baseSize
        val eyeH = baseSize * 1.18f
        val spacing = baseSize * 1.18f

        val blinkFactor = if (isBlinking) {
            val curve = sin(blinkProgress * Math.PI).toFloat()
            (1f - curve * 0.92f).coerceAtLeast(0.08f)
        } else {
            1f
        }

        val effectiveH = eyeH * blinkFactor
        val radius = min(eyeW, effectiveH) * 0.36f

        val maxShiftX = baseSize * 0.32f
        val maxShiftY = baseSize * 0.22f
        val shiftX = currentLookX * maxShiftX
        val shiftY = currentLookY * maxShiftY + sin(animPhase) * 3f

        val leftCenterX = cx - spacing + shiftX
        val rightCenterX = cx + spacing + shiftX
        val centerY = cy + shiftY

        val leftRect = RectF(
            leftCenterX - eyeW / 2f,
            centerY - effectiveH / 2f,
            leftCenterX + eyeW / 2f,
            centerY + effectiveH / 2f
        )
        val rightRect = RectF(
            rightCenterX - eyeW / 2f,
            centerY - effectiveH / 2f,
            rightCenterX + eyeW / 2f,
            centerY + effectiveH / 2f
        )

        canvas.drawRoundRect(leftRect, radius, radius, eyePaint)
        canvas.drawRoundRect(rightRect, radius, radius, eyePaint)
    }

    private fun drawClock(canvas: Canvas, cx: Float, cy: Float, w: Float, h: Float) {
        val now = Date()
        val timeText = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(now)
        val dateText = SimpleDateFormat("EEE, dd MMM", Locale.getDefault()).format(now)

        textPaint.textSize = min(w, h) * 0.22f
        canvas.drawText(timeText, cx, cy, textPaint)

        textPaint.textSize = min(w, h) * 0.06f
        canvas.drawText(dateText, cx, cy + min(w, h) * 0.11f, textPaint)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacks(frameRunnable)
        handler.removeCallbacks(blinkRunnable)
        handler.removeCallbacks(clockCycleRunnable)
    }
}
