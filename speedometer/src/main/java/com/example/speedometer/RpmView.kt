package com.example.speedometer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.roundToInt

private const val BARS = 32

/** Engine speed as a row of bars that light up, with the number beside it and a label saying it is experimental. */
class RpmView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val dp = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity
    private val dim = context.getColor(R.color.surface)
    private val accent = context.getColor(R.color.accent)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 20 * sp
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.RIGHT
        fontFeatureSettings = "tnum"
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.muted)
        textSize = 11 * sp
    }
    private val tag = context.getString(R.string.experimental)
    private val unit = context.getString(R.string.rpm)

    private var max = 8000f
    private var target = 0f
    private var shown = 0f
    private var label = "–"
    private var note = ""
    private var caption = tag
    private var pace = 1f // of the phone's animations
    private var frameAt = 0L

    /** [rpm] null shows a dash, with [note] saying why. */
    fun set(rpm: Float?, max: Float, note: String) {
        val value = rpm?.let { (it / 10).roundToInt() * 10 }
        val text = value?.let { "%,d".format(it) } ?: "–"
        if (text == label && max == this.max && note == this.note) return
        this.max = max
        this.note = note
        label = text
        caption = if (note.isEmpty()) tag else "$tag · $note"
        pace = context.animationScale
        target = value?.toFloat() ?: 0f
        frameAt = 0
        contentDescription = if (value == null) "$unit: $note" else "$value $unit"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        ease()
        val numberWidth = big.measureText("00,000")
        val barsWidth = width - numberWidth - 14 * dp
        val top = small.textSize + 6 * dp
        val pitch = barsWidth / BARS
        val lit = (shown / max * BARS).roundToInt().coerceIn(0, BARS)
        for (i in 0 until BARS) {
            fill.color = if (i < lit) accent else dim
            val x = i * pitch
            canvas.drawRoundRect(x, top, x + pitch - 2.5f * dp, height.toFloat(), 1.5f * dp, 1.5f * dp, fill)
        }
        small.textAlign = Paint.Align.LEFT
        canvas.drawText(caption, 0f, small.textSize, small)
        small.textAlign = Paint.Align.RIGHT
        canvas.drawText(unit, width.toFloat(), small.textSize, small)
        canvas.drawText(label, width.toFloat(), height - 7 * dp, big)
    }

    /** Readings come eight times a second; the bars glide between them. */
    private fun ease() {
        val gap = target - shown
        if (pace == 0f || abs(gap) < max / BARS / 4) {
            shown = target
            return
        }
        val now = drawingTime
        val dt = if (frameAt == 0L) 16 else (now - frameAt).coerceIn(1, 100)
        frameAt = now
        shown += gap * (dt / 90f / pace).coerceAtMost(1f)
        postInvalidateOnAnimation()
    }
}
