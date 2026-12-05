package com.example.guitartuner

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Экран тюнера: название ноты, частота и стрелочная шкала ±50 центов. */
class TunerView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    // Текущие показания
    private var label = "—"
    private var freq = 0f
    private var cents = 0f
    private var lastSignal = 0L
    private var shownCents = 0f
    private var message = "Сыграйте струну"

    private val colIdle = Color.parseColor("#5C6470")
    private val colText = Color.parseColor("#ECEFF3")
    private val colDim = Color.parseColor("#8A93A0")
    private val colGood = Color.parseColor("#3DDC84")
    private val colNear = Color.parseColor("#FFB020")
    private val colFar = Color.parseColor("#FF5252")

    private val pNote = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val pTick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val pZone = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val pNeedle = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val arcRect = RectF()

    fun setReading(stringLabel: String, frequency: Float, centsOff: Float) {
        label = stringLabel
        freq = frequency
        cents = centsOff
        lastSignal = SystemClock.uptimeMillis()
        invalidate()
    }

    fun setMessage(text: String) {
        message = text
        invalidate()
    }

    private fun isActive() = SystemClock.uptimeMillis() - lastSignal < 1200

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val active = isActive()

        // Плавное движение стрелки
        val goal = if (active) cents.coerceIn(-50f, 50f) else 0f
        shownCents += (goal - shownCents) * 0.12f
        if (abs(goal - shownCents) > 0.05f || active) postInvalidateOnAnimation()

        val absC = abs(cents)
        val accent = when {
            !active -> colIdle
            absC < 5f -> colGood
            absC < 15f -> colNear
            else -> colFar
        }

        // --- Название струны и частота ---
        val noteSize = min(w * 0.22f, h * 0.12f)
        pNote.textSize = noteSize
        pNote.color = if (active) accent else colText
        val noteY = h * 0.16f
        canvas.drawText(label, w / 2, noteY, pNote)

        pText.textSize = dp(18f)
        pText.color = colDim
        val freqText = if (active) String.format("%.1f Гц", freq) else " "
        canvas.drawText(freqText, w / 2, noteY + dp(30f), pText)

        // --- Шкала ---
        val cx = w / 2
        val r = min(w * 0.44f, h * 0.40f)
        val cy = h * 0.74f
        val maxAngle = 60.0 // градусов от вертикали для ±50 центов

        fun angleFor(c: Float) = Math.toRadians(c / 50.0 * maxAngle)

        // Зелёная зона ±5 центов
        arcRect.set(cx - r, cy - r, cx + r, cy + r)
        pZone.strokeWidth = dp(10f)
        pZone.color = colGood
        pZone.alpha = if (active && absC < 5f) 255 else 90
        val zoneSweep = (5.0 / 50.0 * maxAngle).toFloat()
        canvas.drawArc(arcRect, -90f - zoneSweep, zoneSweep * 2, false, pZone)

        // Деления
        pText.textSize = dp(12f)
        pText.color = colDim
        for (c in -50..50 step 5) {
            val a = angleFor(c.toFloat())
            val long = c % 25 == 0
            val len = if (long) dp(22f) else if (c % 10 == 0) dp(14f) else dp(8f)
            val rOut = r - dp(12f)
            val rIn = rOut - len
            pTick.strokeWidth = if (long) dp(3f) else dp(1.5f)
            pTick.color = if (c == 0) colText else colIdle
            val sx = sin(a).toFloat()
            val cyy = cos(a).toFloat()
            canvas.drawLine(cx + rIn * sx, cy - rIn * cyy, cx + rOut * sx, cy - rOut * cyy, pTick)
            if (long) {
                val rl = rIn - dp(16f)
                val txt = if (c > 0) "+$c" else c.toString()
                canvas.drawText(txt, cx + rl * sx, cy - rl * cyy + dp(4f), pText)
            }
        }

        // Стрелка
        val na = angleFor(shownCents)
        val nr = r - dp(8f)
        pNeedle.color = accent
        pNeedle.strokeWidth = dp(4f)
        canvas.drawLine(cx, cy, cx + nr * sin(na).toFloat(), cy - nr * cos(na).toFloat(), pNeedle)
        canvas.drawCircle(cx, cy, dp(10f), pNeedle)

        // --- Центы и подсказка ---
        pText.textSize = dp(22f)
        pText.color = if (active) accent else colDim
        val centsText = if (active) {
            val rc = cents.roundToInt()
            when {
                rc > 0 -> "+$rc центов"
                rc < 0 -> "−${-rc} центов"
                else -> "0 центов"
            }
        } else " "
        canvas.drawText(centsText, cx, cy + dp(44f), pText)

        pText.textSize = dp(17f)
        pText.color = colText
        val hint = when {
            !active -> message
            absC < 5f -> "Настроено"
            cents < 0 -> "Низко — подтяните струну"
            else -> "Высоко — ослабьте струну"
        }
        canvas.drawText(hint, cx, cy + dp(74f), pText)
    }
}
