package com.example.speedometer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val START_ANGLE = 150f
private const val SWEEP = 240f

/**
 * The dial, in two layers: what changes once a second at most stays as drawn while the needle and its arc move
 * on top.
 */
class GaugeView(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    private val track = context.getColor(R.color.surface)
    private val muted = context.getColor(R.color.muted)
    private val accent = context.getColor(R.color.accent)
    private val alert = context.getColor(R.color.alert)
    private val hole = context.getColor(R.color.background)

    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bold = Typeface.DEFAULT_BOLD

    private var r = 0f
    private var cx = 0f
    private var cy = 0f
    private var majorTicks = FloatArray(0)
    private var minorTicks = FloatArray(0)
    private val needle = Path()

    private var scale = GaugeScale(240)
    private var unit = ""
    private var limit = 0f
    private var peak = 0f
    private var labelTexts = scale.labels.map(Int::toString)
    private var speedLabel = ""
    private val needleAt = Glide(rate = 6f, tolerance = 0.05f) // all but there when the next fix comes, a second later
    private var over = false
    private var frameAt = 0L
    private var pace = 1f // of the phone's animations

    private val face = object : View(context) {
        override fun onDraw(canvas: Canvas) = drawFace(canvas)
    }
    private val hand = object : View(context) {
        override fun onDraw(canvas: Canvas) = drawHand(canvas)
    }

    init {
        addView(face)
        addView(hand)
    }

    /** Speeds are in [unit]. Beyond [max] the needle rests at the end while the number keeps counting. */
    fun set(speed: Float, max: Int, unit: String, over: Boolean, limit: Float, peak: Float) {
        val rescaled = max != scale.max
        if (rescaled) {
            scale = GaugeScale(max)
            labelTexts = scale.labels.map(Int::toString)
            layoutTicks()
        }
        val label = speed.roundToInt().toString()
        if (rescaled || label != speedLabel || unit != this.unit || over != this.over) {
            speedLabel = label
            this.unit = unit
            contentDescription = "$label $unit"
            face.invalidate()
        }
        if (rescaled || speed != needleAt.target || over != this.over || limit != this.limit || peak != this.peak) {
            if (needleAt.resting) frameAt = 0
            needleAt.target = speed
            pace = context.animationScale
            this.limit = limit
            this.peak = peak
            hand.invalidate()
        }
        this.over = over
    }

    /** Degrees from the start of the dial, stopping at its end. */
    private fun sweepTo(speed: Float) = SWEEP * (speed / scale.max).coerceIn(0f, 1f)

    private fun radians(speed: Float) = (START_ANGLE + sweepTo(speed)) * PI.toFloat() / 180

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        r = min(w * 0.42f, h / 1.76f)
        cx = w / 2f
        cy = (h - 1.76f * r) / 2 + r
        needle.rewind()
        needle.moveTo(cx, cy - 0.085f * r)
        needle.lineTo(cx + 0.40f * r, cy)
        needle.lineTo(cx, cy + 0.085f * r)
        needle.close()
        layoutTicks()
    }

    private fun layoutTicks() {
        val fifth = scale.step / 5f
        majorTicks = ticks(scale.labels.map(Int::toFloat), 0.71f)
        minorTicks = ticks((0..(scale.max / fifth).toInt()).map { it * fifth }, 0.74f)
    }

    private fun ticks(speeds: List<Float>, inner: Float) = speeds.flatMap {
        val x = cos(radians(it)) * r
        val y = sin(radians(it)) * r
        listOf(cx + inner * x, cy + inner * y, cx + 0.77f * x, cy + 0.77f * y)
    }.toFloatArray()

    private fun drawFace(canvas: Canvas) {
        drawArc(canvas, track, SWEEP)
        fill.color = muted
        fill.strokeWidth = 0.011f * r
        canvas.drawLines(majorTicks, fill)
        fill.strokeWidth = 0.006f * r
        canvas.drawLines(minorTicks, fill)

        text.typeface = bold
        text.color = muted
        text.textSize = 0.093f * r
        for (i in scale.labels.indices) {
            val angle = radians(scale.labels[i].toFloat())
            canvas.drawText(
                labelTexts[i], cx + 0.61f * r * cos(angle), cy + 0.61f * r * sin(angle) + 0.033f * r, text
            )
        }

        text.color = if (over) alert else Color.WHITE
        text.textSize = 0.29f * r
        canvas.drawText(speedLabel, cx, cy + 0.56f * r, text)
        text.typeface = Typeface.DEFAULT
        text.color = muted
        text.textSize = 0.105f * r
        canvas.drawText(unit, cx, cy + 0.73f * r, text)
    }

    private fun drawHand(canvas: Canvas) {
        ease()
        val sweep = sweepTo(needleAt.value)
        val color = if (over) alert else accent
        if (sweep > 0.5f) drawArc(canvas, color, sweep)
        drawMark(canvas, peak, Color.WHITE)
        drawMark(canvas, limit, alert)

        fill.color = color
        canvas.save()
        canvas.rotate(START_ANGLE + sweep, cx, cy)
        canvas.drawPath(needle, fill)
        canvas.restore()
        canvas.drawCircle(cx, cy, 0.1f * r, fill)
        fill.color = hole
        canvas.drawCircle(cx, cy, 0.062f * r, fill)
        fill.color = color
        canvas.drawCircle(cx, cy, 0.04f * r, fill)
    }

    private fun drawArc(canvas: Canvas, color: Int, sweep: Float) {
        val a = r * 0.9275f
        arc.strokeWidth = 0.145f * r
        arc.color = color
        canvas.drawArc(cx - a, cy - a, cx + a, cy + a, START_ANGLE, sweep, false, arc)
    }

    /** A line across the track, for speeds that are set and on the dial. */
    private fun drawMark(canvas: Canvas, speed: Float, color: Int) {
        if (speed <= 0 || speed > scale.max + 0.5f) return // converting units leaves a tiny error at the very end
        val angle = radians(speed)
        fill.color = color
        fill.strokeWidth = 0.025f * r
        canvas.drawLine(
            cx + 0.855f * r * cos(angle), cy + 0.855f * r * sin(angle), cx + r * cos(angle), cy + r * sin(angle), fill
        )
    }

    /** Glides the needle between the once-a-second fixes, then stops drawing until the next change. */
    private fun ease() {
        if (needleAt.resting) return
        if (pace == 0f) return needleAt.finish()
        val now = hand.drawingTime // the display's own clock, so that every frame moves the needle by its due
        needleAt.step((if (frameAt == 0L) 16 else (now - frameAt).coerceIn(0, 100)) / pace)
        frameAt = now
        if (!needleAt.resting) hand.postInvalidateOnAnimation()
    }
}
