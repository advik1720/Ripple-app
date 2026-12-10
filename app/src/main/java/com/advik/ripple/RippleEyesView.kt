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

class RippleEyesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class Mood {
        IDLE,
        LISTENING,
        THINKING,
        HAPPY,
        CURIOUS,
        EXCITED,
        SLEEPY,
        CLOCK
    }

    private var currentMood: Mood = Mood.IDLE
    private var isSpeaking: Boolean = false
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

    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E5FF")
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E5FF")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val handler = Handler(Looper.getMainLooper())
    private val frameRunnable = object : Runnable {
        override fun run() {
            animPhase += 0.08f
            updateBlink()
            invalidate()
            handler.postDelayed(this, 33L)
        }
    }

    private val blinkTriggerRunnable = object : Runnable {
        override fun run() {
            if (currentMood != Mood.CLOCK && currentMood != Mood.SLEEPY && !isBlinking) {
                isBlinking = true
                blinkProgress = 0f
            }
            handler.postDelayed(this, 3400L)
        }
    }

    init {
        handler.post(frameRunnable)
        handler.postDelayed(blinkTriggerRunnable, 2500L)
    }

    fun setMood(mood: Mood) {
        currentMood = mood
        invalidate()
    }

    fun setSpeaking(speaking: Boolean) {
        isSpeaking = speaking
        invalidate()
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

        if (currentMood == Mood.CLOCK) {
            drawClockMode(canvas, cx, cy, w, h)
            return
        }

        val baseSize = min(w, h) * 0.24f
        var eyeW = baseSize
        var eyeH = baseSize * 1.15f
        val eyeSpacing = baseSize * 1.15f

        when (currentMood) {
            Mood.LISTENING -> {
                val pulse = 1f + 0.06f * sin(animPhase * 2f)
                eyeW = baseSize * 1.16f * pulse
                eyeH = baseSize * 1.32f * pulse
            }
            Mood.EXCITED -> {
                val bounce = 1f + 0.08f * sin(animPhase * 3f)
                eyeW = baseSize * 1.12f * bounce
                eyeH = baseSize * 1.24f * bounce
            }
            Mood.SLEEPY -> {
                eyeH = baseSize * 0.28f
            }
            Mood.CURIOUS -> {
                eyeH = baseSize * 1.22f
            }
            else -> Unit
        }

        if (isSpeaking) {
            val talkScale = 1f + 0.09f * sin(animPhase * 4f)
            eyeH *= talkScale
        }

        val blinkFactor = if (isBlinking) {
            val curve = sin(blinkProgress * Math.PI).toFloat()
            (1f - curve * 0.92f).coerceAtLeast(0.08f)
        } else {
            1f
        }

        val effectiveH = eyeH * blinkFactor
        val cornerRadius = min(eyeW, effectiveH) * 0.34f

        val leftCenterX = cx - eyeSpacing
        val rightCenterX = cx + eyeSpacing
        val centerY = cy + (if (currentMood == Mood.EXCITED) sin(animPhase * 3f) * 10f else 0f)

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

        canvas.drawRoundRect(leftRect, cornerRadius, cornerRadius, eyePaint)
        canvas.drawRoundRect(rightRect, cornerRadius, cornerRadius, eyePaint)

        if (currentMood == Mood.LISTENING) {
            drawListeningWaves(canvas, leftCenterX, rightCenterX, centerY, eyeW)
        }

        if (currentMood == Mood.CURIOUS) {
            textPaint.textSize = baseSize * 0.55f
            canvas.drawText("?", rightCenterX + eyeW * 0.72f, centerY - effectiveH * 0.45f, textPaint)
        }
    }

    private fun drawListeningWaves(
        canvas: Canvas,
        leftX: Float,
        rightX: Float,
        cy: Float,
        eyeW: Float
    ) {
        for (i in 1..2) {
            val offset = i * 22f + (sin(animPhase * 2.5f) * 5f)
            val arcH = eyeW * 0.45f
            val leftArc = RectF(
                leftX - eyeW * 0.75f - offset,
                cy - arcH,
                leftX - eyeW * 0.45f - offset,
                cy + arcH
            )
            val rightArc = RectF(
                rightX + eyeW * 0.45f + offset,
                cy - arcH,
                rightX + eyeW * 0.75f + offset,
                cy + arcH
            )
            canvas.drawArc(leftArc, 130f, 100f, false, wavePaint)
            canvas.drawArc(rightArc, -50f, 100f, false, wavePaint)
        }
    }

    private fun drawClockMode(canvas: Canvas, cx: Float, cy: Float, w: Float, h: Float) {
        val now = Date()
        val timeStr = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(now)
        val dateStr = SimpleDateFormat("EEE, dd MMM", Locale.getDefault()).format(now)

        textPaint.textSize = min(w, h) * 0.22f
        canvas.drawText(timeStr, cx, cy, textPaint)

        textPaint.textSize = min(w, h) * 0.06f
        canvas.drawText(dateStr, cx, cy + min(w, h) * 0.11f, textPaint)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacks(frameRunnable)
        handler.removeCallbacks(blinkTriggerRunnable)
    }
}
