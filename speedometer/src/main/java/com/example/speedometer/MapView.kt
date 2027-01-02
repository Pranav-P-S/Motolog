package com.example.speedometer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

private const val MAX_TILE_ZOOM = 19

/** Swaps light and dark while keeping hues (invert, then rotate hue by half a turn), tinted night blue. */
private val DARK = ColorMatrixColorFilter(
    ColorMatrix(
        floatArrayOf(
            0.431f, -1.073f, -0.108f, 0f, 205f,
            -0.340f, -0.344f, -0.116f, 0f, 232f,
            -0.361f, -1.216f, 0.727f, 0f, 263f,
            0f, 0f, 0f, 1f, 0f
        )
    )
)

/** Minimal slippy map: OpenStreetMap tiles, one route and one position. */
class MapView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val dp = resources.displayMetrics.density
    private val tileSize = 256 * dp / 1.5 // px per tile at integer zoom

    // Centre as a fraction of the world, 0..1
    private var cx = 0.5
    private var cy = 0.5
    private var zoom = 16.5
    private val worldSize get() = tileSize * 2.0.pow(zoom)

    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.route)
        strokeWidth = 4 * dp
        strokeCap = Paint.Cap.ROUND
    }
    private val plannedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1A73E8.toInt()
        strokeWidth = 5 * dp
        strokeCap = Paint.Cap.ROUND
    }
    private val altPlannedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x9990A4AE.toInt()
        strokeWidth = 4 * dp
        strokeCap = Paint.Cap.ROUND
    }
    private val scrubOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val scrubInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF2A2A.toInt()
        style = Paint.Style.FILL
    }
    private val creditPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9 * dp
        textAlign = Paint.Align.RIGHT
    }
    private val source = Rect()
    private val target = Rect()
    private val lines = FloatArray(4 * 256)
    private val arrow = context.getDrawable(R.drawable.ic_position)!!
    private val pin = context.getDrawable(R.drawable.ic_pin)!!

    private var route: Route? = null
    private var plannedRoutes: List<PlannedRoute> = emptyList()
    private var selectedPlannedIndex = 0
    private var fitPending = false
    private var fitPlannedPending = false
    private var positioned = false
    private var px = 0
    private var py = 0
    private var bearing = 0f
    private var estimated = false

    /** Extends the route to the current position while recording. */
    var live = false

    /** Thumbnails are not interactive and carry no credit line. */
    var interactive = false

    /** Colors the route from blue (0) to red (max speed) when telemetry is present. */
    var heatmap = false
        set(value) {
            field = value
            invalidate()
        }

    /** Reference top speed (m/s) used to normalize the heatmap gradient. */
    var heatmapMaxSpeed = 0f

    /** When true, dragging touches scrub along the route instead of panning the map. */
    var scrubEnabled = false

    /** Highlighted route point index while scrubbing, or -1 if none. */
    var scrubIndex = -1
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var onScrub: ((Int) -> Unit)? = null

    /** Keeps the position centred. Dragging the map turns it off. */
    var follow = true
        set(value) {
            field = value
            if (value && positioned) centre()
            onFollowChanged?.invoke()
            invalidate()
        }
    var onFollowChanged: (() -> Unit)? = null

    var dark = true
        set(value) {
            field = value
            tilePaint.colorFilter = if (value) DARK else null
            creditPaint.color = if (value) Color.LTGRAY else Color.DKGRAY
            invalidate()
        }

    init {
        dark = true
    }

    /** An [estimated] position is drawn faintly. */
    fun setPosition(lat: Double, lon: Double, bearing: Float?, estimated: Boolean = false) {
        positioned = true
        this.estimated = estimated
        px = mercatorX(lon)
        py = mercatorY(lat)
        if (bearing != null) this.bearing = bearing
        if (follow) centre()
        invalidate()
    }

    fun setLiveRoute(route: Route) {
        this.route = route
    }

    /** Shows a finished trip, zoomed to fit. */
    fun showTrip(route: Route?) {
        this.route = route
        fitPending = true
        invalidate()
    }

    /** Shows alternative planned routes on the live map. */
    fun setPlannedRoutes(routes: List<PlannedRoute>, selectedIndex: Int = 0, fit: Boolean = false) {
        plannedRoutes = routes
        selectedPlannedIndex = selectedIndex.coerceIn(0, (routes.size - 1).coerceAtLeast(0))
        if (fit && routes.isNotEmpty()) {
            follow = false
            fitPlannedPending = true
        }
        invalidate()
    }

    fun clearPlannedRoutes() {
        plannedRoutes = emptyList()
        selectedPlannedIndex = 0
        fitPlannedPending = false
        invalidate()
    }

    private fun centre() {
        cx = px.toDouble() / WORLD
        cy = py.toDouble() / WORLD
    }

    private fun fit(route: Route) {
        var left = Int.MAX_VALUE
        var top = Int.MAX_VALUE
        var right = 0
        var bottom = 0
        for (i in 0 until route.size) {
            left = min(left, route.x(i))
            right = max(right, route.x(i))
            top = min(top, route.y(i))
            bottom = max(bottom, route.y(i))
        }
        cx = (left.toDouble() + right) / 2 / WORLD
        cy = (top.toDouble() + bottom) / 2 / WORLD
        val margin = 56 * dp
        val scale = min(
            (width - margin).coerceAtLeast(1f) / max(right - left, 1),
            (height - margin).coerceAtLeast(1f) / max(bottom - top, 1)
        )
        zoomTo(min(log2(scale * WORLD / tileSize), 17.0))
    }

    private fun fitPlanned(routes: List<PlannedRoute>) {
        var left = Int.MAX_VALUE
        var top = Int.MAX_VALUE
        var right = 0
        var bottom = 0
        for (r in routes) {
            val xy = r.xy
            for (i in 0 until xy.size / 2) {
                left = min(left, xy[2 * i])
                right = max(right, xy[2 * i])
                top = min(top, xy[2 * i + 1])
                bottom = max(bottom, xy[2 * i + 1])
            }
        }
        if (left == Int.MAX_VALUE) return
        cx = (left.toDouble() + right) / 2 / WORLD
        cy = (top.toDouble() + bottom) / 2 / WORLD
        val margin = 72 * dp
        val scale = min(
            (width - margin).coerceAtLeast(1f) / max(right - left, 1),
            (height - margin).coerceAtLeast(1f) / max(bottom - top, 1)
        )
        zoomTo(min(log2(scale * WORLD / tileSize), 17.0))
    }

    private fun zoomTo(value: Double) {
        // Never smaller than the view, so there is no empty space above or below the world.
        zoom = value.coerceIn(max(1.0, log2(height / tileSize)), 19.5)
        moveTo(cx, cy)
    }

    private fun moveTo(x: Double, y: Double) {
        cx = x - floor(x) // wraps at the date line
        val half = min(0.5, height / 2 / worldSize)
        cy = y.coerceIn(half, 1 - half)
        invalidate()
    }

    // --- Drawing. Runs on every pan frame. ---

    override fun onDraw(canvas: Canvas) {
        if (fitPending) {
            fitPending = false
            route?.takeIf { it.size > 0 }?.let(::fit)
        }
        if (fitPlannedPending) {
            fitPlannedPending = false
            if (plannedRoutes.isNotEmpty()) fitPlanned(plannedRoutes)
        }
        val world = worldSize
        val left = cx * world - width / 2.0
        val top = cy * world - height / 2.0
        val route = route
        if (positioned || route != null && route.size > 0 || plannedRoutes.isNotEmpty()) drawTiles(canvas, world, left, top)
        if (plannedRoutes.isNotEmpty()) drawPlannedRoutes(canvas, world / WORLD, left, top)
        if (route != null && route.size > 0) drawRoute(canvas, route, world / WORLD, left, top)
        if (route != null && scrubIndex in 0 until route.size) {
            val sx = (route.x(scrubIndex) * (world / WORLD) - left).toFloat()
            val sy = (route.y(scrubIndex) * (world / WORLD) - top).toFloat()
            scrubInnerPaint.color = if (heatmap && route.hasTelemetry) {
                speedColor(route.speed(scrubIndex), heatmapMaxSpeed)
            } else {
                context.getColor(R.color.route)
            }
            canvas.drawCircle(sx, sy, 9 * dp, scrubOuterPaint)
            canvas.drawCircle(sx, sy, 6 * dp, scrubInnerPaint)
        }
        arrow.alpha = if (positioned && estimated) 130 else 255
        if (positioned) mark(canvas, arrow, px, py, bearing, world / WORLD, left, top)
        if (interactive) {
            canvas.drawText("© OpenStreetMap", width - 8 * dp, height - 20 * dp, creditPaint)
        }
    }

    private fun drawTiles(canvas: Canvas, world: Double, left: Double, top: Double) {
        val z = zoom.roundToInt().coerceIn(0, MAX_TILE_ZOOM)
        val count = 1 shl z
        val size = world / count
        val firstRow = floor(top / size).toInt().coerceAtLeast(0)
        val lastRow = floor((top + height) / size).toInt().coerceAtMost(count - 1)
        for (row in firstRow..lastRow) {
            for (column in floor(left / size).toInt()..floor((left + width) / size).toInt()) {
                // Whole pixels, or hairline seams show between tiles.
                target.set(
                    (column * size - left).roundToInt(), (row * size - top).roundToInt(),
                    ((column + 1) * size - left).roundToInt(), ((row + 1) * size - top).roundToInt()
                )
                val x = column and count - 1
                val tile = Tiles.get(z, x, row)
                if (tile != null) canvas.drawBitmap(tile, null, target, tilePaint) else drawParent(canvas, z, x, row)
            }
        }
    }

    /** Until a tile loads, stretches the matching part of a coarser one that is already in memory. */
    private fun drawParent(canvas: Canvas, z: Int, x: Int, y: Int) {
        for (up in 1..min(3, z)) {
            val parent: Bitmap = Tiles.cached(z - up, x shr up, y shr up) ?: continue
            val part = parent.width shr up
            val mask = (1 shl up) - 1
            source.set(0, 0, part, part)
            source.offset((x and mask) * part, (y and mask) * part)
            canvas.drawBitmap(parent, source, target, tilePaint)
            return
        }
    }

    private fun drawPlannedRoutes(canvas: Canvas, scale: Double, left: Double, top: Double) {
        // Draw unselected alternatives first so the chosen route sits cleanly on top.
        for (idx in plannedRoutes.indices) {
            if (idx == selectedPlannedIndex) continue
            drawXyPolyline(canvas, plannedRoutes[idx].xy, altPlannedPaint, scale, left, top)
        }
        val chosen = plannedRoutes.getOrNull(selectedPlannedIndex) ?: return
        drawXyPolyline(canvas, chosen.xy, plannedPaint, scale, left, top)
        val count = chosen.xy.size / 2
        if (count > 0) {
            mark(canvas, pin, chosen.xy[2 * (count - 1)], chosen.xy[2 * (count - 1) + 1], 0f, scale, left, top)
        }
    }

    private fun drawXyPolyline(
        canvas: Canvas,
        xy: IntArray,
        paint: Paint,
        scale: Double,
        left: Double,
        top: Double
    ) {
        val count = xy.size / 2
        if (count < 2) return
        val edge = paint.strokeWidth
        val minStep = 2 * dp
        var n = 0
        var x0 = (xy[0] * scale - left).toFloat()
        var y0 = (xy[1] * scale - top).toFloat()
        for (i in 1 until count) {
            val x = (xy[2 * i] * scale - left).toFloat()
            val y = (xy[2 * i + 1] * scale - top).toFloat()
            if (i < count - 1 && x - x0 < minStep && x0 - x < minStep && y - y0 < minStep && y0 - y < minStep) continue
            if (max(x, x0) > -edge && min(x, x0) < width + edge && max(y, y0) > -edge && min(y, y0) < height + edge) {
                lines[n++] = x0
                lines[n++] = y0
                lines[n++] = x
                lines[n++] = y
                if (n == lines.size) {
                    canvas.drawLines(lines, 0, n, paint)
                    n = 0
                }
            }
            x0 = x
            y0 = y
        }
        canvas.drawLines(lines, 0, n, paint)
    }

    private fun drawRoute(canvas: Canvas, route: Route, scale: Double, left: Double, top: Double) {
        val useHeatmap = heatmap && route.hasTelemetry && heatmapMaxSpeed > 0f
        if (!useHeatmap) {
            routePaint.color = context.getColor(R.color.route)
            drawRouteFlat(canvas, route, scale, left, top)
        } else {
            drawRouteHeatmap(canvas, route, scale, left, top)
        }
        if (!live && !positioned) {
            val end = route.size - 1
            mark(canvas, arrow, route.x(0), route.y(0), 0f, scale, left, top)
            mark(canvas, pin, route.x(end), route.y(end), 0f, scale, left, top)
        }
    }

    private fun drawRouteFlat(canvas: Canvas, route: Route, scale: Double, left: Double, top: Double) {
        val edge = routePaint.strokeWidth
        val minStep = 2 * dp
        var n = 0
        var x0 = (route.x(0) * scale - left).toFloat()
        var y0 = (route.y(0) * scale - top).toFloat()
        val last = if (live && positioned) route.size else route.size - 1
        for (i in 1..last) {
            val x = ((if (i < route.size) route.x(i) else px) * scale - left).toFloat()
            val y = ((if (i < route.size) route.y(i) else py) * scale - top).toFloat()
            // Merge steps too small to see, and skip lines entirely off one side.
            if (i < last && x - x0 < minStep && x0 - x < minStep && y - y0 < minStep && y0 - y < minStep) continue
            if (max(x, x0) > -edge && min(x, x0) < width + edge && max(y, y0) > -edge && min(y, y0) < height + edge) {
                lines[n++] = x0
                lines[n++] = y0
                lines[n++] = x
                lines[n++] = y
                if (n == lines.size) {
                    canvas.drawLines(lines, 0, n, routePaint)
                    n = 0
                }
            }
            x0 = x
            y0 = y
        }
        canvas.drawLines(lines, 0, n, routePaint)
    }

    private fun drawRouteHeatmap(canvas: Canvas, route: Route, scale: Double, left: Double, top: Double) {
        val edge = routePaint.strokeWidth
        val minStep = 2 * dp
        var x0 = (route.x(0) * scale - left).toFloat()
        var y0 = (route.y(0) * scale - top).toFloat()
        val last = route.size - 1
        for (i in 1..last) {
            val x = (route.x(i) * scale - left).toFloat()
            val y = (route.y(i) * scale - top).toFloat()
            if (i < last && x - x0 < minStep && x0 - x < minStep && y - y0 < minStep && y0 - y < minStep) continue
            if (max(x, x0) > -edge && min(x, x0) < width + edge && max(y, y0) > -edge && min(y, y0) < height + edge) {
                routePaint.color = speedColor(route.speed(i), heatmapMaxSpeed)
                canvas.drawLine(x0, y0, x, y, routePaint)
            }
            x0 = x
            y0 = y
        }
    }

    private fun findNearestPoint(touchX: Float, touchY: Float): Int {
        val r = route ?: return -1
        if (r.size == 0) return -1
        val world = worldSize
        val scale = world / WORLD
        val left = cx * world - width / 2.0
        val top = cy * world - height / 2.0
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        for (i in 0 until r.size) {
            val px = (r.x(i) * scale - left).toFloat() - touchX
            val py = (r.y(i) * scale - top).toFloat() - touchY
            val d = px * px + py * py
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    private fun mark(
        canvas: Canvas, icon: Drawable, x: Int, y: Int, angle: Float, scale: Double, left: Double, top: Double
    ) {
        val half = (12 * dp).toInt()
        val lift = if (icon === pin) -half else 0 // the pin's point is at its bottom
        canvas.save()
        canvas.translate((x * scale - left).toFloat(), (y * scale - top).toFloat() + lift)
        canvas.rotate(angle)
        icon.setBounds(-half, -half, half, half)
        icon.draw(canvas)
        canvas.restore()
    }

    // --- Touch ---

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (follow) follow = false
            moveTo(cx + dx / worldSize, cy + dy / worldSize)
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            zoomAround(e.x, e.y, zoom + 1)
            return true
        }
    }).apply { setIsLongpressEnabled(false) } // or a drag after a long press is ignored
    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomAround(detector.focusX, detector.focusY, zoom + log2(detector.scaleFactor.toDouble()))
            return true
        }
    })

    /** Zooms, holding the given screen point still; when following, holds the centre instead. */
    private fun zoomAround(x: Float, y: Float, value: Double) {
        val dx = if (follow) 0.0 else x - width / 2.0
        val dy = if (follow) 0.0 else y - height / 2.0
        val before = worldSize
        zoomTo(value)
        moveTo(cx + dx / before - dx / worldSize, cy + dy / before - dy / worldSize)
    }

    @SuppressLint("ClickableViewAccessibility") // nothing here is a click
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        if (scrubEnabled && route != null && route!!.size > 0) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    val idx = findNearestPoint(event.x, event.y)
                    if (idx >= 0) {
                        scrubIndex = idx
                        onScrub?.invoke(idx)
                    }
                    return true
                }
            }
        }
        pinch.onTouchEvent(event)
        if (!pinch.isInProgress) gestures.onTouchEvent(event)
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Tiles.views += this
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        Tiles.views -= this
    }
}

/** Blue (0 / stopped) -> cyan -> green -> yellow -> red (maxSpeed). */
fun speedColor(speed: Float, maxSpeed: Float): Int {
    if (maxSpeed <= 0f) return 0xFF1E88E5.toInt()
    val t = (speed / maxSpeed).coerceIn(0f, 1f)
    return when {
        t < 0.25f -> lerpColor(0xFF1E88E5.toInt(), 0xFF00BCD4.toInt(), t / 0.25f)
        t < 0.50f -> lerpColor(0xFF00BCD4.toInt(), 0xFF14FF00.toInt(), (t - 0.25f) / 0.25f)
        t < 0.75f -> lerpColor(0xFF14FF00.toInt(), 0xFFFFD600.toInt(), (t - 0.50f) / 0.25f)
        else -> lerpColor(0xFFFFD600.toInt(), 0xFFFF2A2A.toInt(), (t - 0.75f) / 0.25f)
    }
}

private fun lerpColor(a: Int, b: Int, f: Float): Int {
    val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * f).roundToInt()
    val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * f).roundToInt()
    val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).roundToInt()
    return Color.rgb(r, g, bl)
}
