package com.example.speedometer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

private const val W = 100f // digit width, height, stroke and pitch in drawing units
private const val H = 184f
private const val T = 28f
private const val PITCH = 116f
private const val SLANT = 0.1f

/** Lit segments per digit; bits 0..6 are a..g. */
private val DIGITS = intArrayOf(0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F)

/** Segment shapes in the order a..g, shared by every digit. */
private val SEGMENTS: Array<Path> = run {
    fun polygon(vararg p: Float) = Path().apply {
        moveTo(p[0], p[1])
        for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
        close()
    }
    fun Path.mirror(x: Boolean, y: Boolean) = Path().also {
        transform(Matrix().apply { setScale(if (x) -1f else 1f, if (y) -1f else 1f, W / 2, H / 2) }, it)
    }
    val gap = 1.5f
    val tip = T * 0.4f
    val a = polygon(2 * gap, 0f, W - 2 * gap, 0f, W - T - gap, T, T + gap, T)
    val f = polygon(0f, 2 * gap, T, T + 2 * gap, T, H / 2 - T / 2 - gap, tip, H / 2 - gap, 0f, H / 2 - T * 0.3f)
    val g = polygon(
        tip + gap, H / 2, T + gap, H / 2 - T / 2, W - T - gap, H / 2 - T / 2,
        W - tip - gap, H / 2, W - T - gap, H / 2 + T / 2, T + gap, H / 2 + T / 2
    )
    arrayOf(a, f.mirror(true, false), f.mirror(true, true), a.mirror(false, true), f.mirror(false, true), f, g)
}

/** Seven-segment number, scaled to fit and centred. Leading zeros are drawn grey. */
class SegmentView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accent = context.getColor(R.color.accent)
    private val alert = context.getColor(R.color.alert)
    private var text = ""
    private var firstLit = 0
    private var color = accent

    fun set(value: Int, minDigits: Int = 1, over: Boolean = false) {
        val digits = value.toString()
        val new = digits.padStart(minDigits, '0')
        val newColor = if (over) alert else accent
        if (new == text && newColor == color) return
        text = new
        firstLit = new.length - digits.length
        color = newColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val slant = H * SLANT
        val w = PITCH * (text.length - 1) + W + slant
        val scale = min(width / w, height / H)
        canvas.translate((width - w * scale) / 2, (height - H * scale) / 2)
        canvas.scale(scale, scale)
        canvas.translate(slant, 0f)
        canvas.skew(-SLANT, 0f)
        for (i in text.indices) {
            val lit = DIGITS[text[i] - '0']
            val on = if (i < firstLit) Color.GRAY else color
            for (s in SEGMENTS.indices) {
                paint.color = on
                if (lit shr s and 1 == 0) paint.alpha = 28
                canvas.drawPath(SEGMENTS[s], paint)
            }
            canvas.translate(PITCH, 0f)
        }
    }
}
