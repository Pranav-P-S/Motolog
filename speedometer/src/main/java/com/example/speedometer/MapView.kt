package com.example.speedometer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.AnimationUtils
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

private const val MAX_TILE_ZOOM = 19

/** Speeds are told apart by this many colours: one path each, as drawing every step by itself is slow. */
private const val HEAT_LEVELS = 32
private val HEAT_COLORS = IntArray(HEAT_LEVELS) { speedColor(it.toFloat(), HEAT_LEVELS - 1f) }

private fun heatLevel(speed: Float, maxSpeed: Float) = (speed / maxSpeed * (HEAT_LEVELS - 1)).roundToInt().coerceIn(0, HEAT_LEVELS - 1)

private const val GLIDE = 1000f // ms, the time between fixes
private const val MAX_GLIDE = 20_000 // map units, under 800 m; anything further is a jump, not a movement

private fun Paint.line() {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}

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

/**
 * A route as lines on the screen, one path per colour. Worked out a little past the edges and then kept: panning
 * only moves it, so it is done again just when the view has moved far, or the zoom or the route has changed.
 */
private class Lines(colors: Int = 1) {
    private val paths = Array(colors) { Path() }
    private var xy: IntArray? = null
    private var count = 0
    private var scale = 0.0
    private var left = 0.0
    private var top = 0.0
    private var width = 0
    private var height = 0

    fun forget() {
        xy = null
    }

    /** False if these lines will not do for this view, which they then expect to be [build]t for. */
    fun cover(xy: IntArray, count: Int, scale: Double, left: Double, top: Double, width: Int, height: Int): Boolean {
        if (xy === this.xy && count == this.count && scale == this.scale && width == this.width && height == this.height &&
            abs(left - this.left) <= width / 2 && abs(top - this.top) <= height / 2
        ) return true
        this.xy = xy
        this.count = count
        this.scale = scale
        this.left = left
        this.top = top
        this.width = width
        this.height = height
        return false
    }

    /** Merges steps under [minStep] pixels. [color] picks the path for the step that ends at a point. */
    inline fun build(minStep: Float, color: (Int) -> Int) {
        for (path in paths) path.rewind()
        val xy = xy!!
        if (count < 2) return
        val minX = -width / 2 - EDGE
        val maxX = width * 1.5f + EDGE
        val minY = -height / 2 - EDGE
        val maxY = height * 1.5f + EDGE
        var joined = -1 // the path that ends where this step begins
        var x0 = (xy[0] * scale - left).toFloat()
        var y0 = (xy[1] * scale - top).toFloat()
        for (i in 1 until count) {
            val x = (xy[2 * i] * scale - left).toFloat()
            val y = (xy[2 * i + 1] * scale - top).toFloat()
            if (i < count - 1 && abs(x - x0) < minStep && abs(y - y0) < minStep) continue
            if (max(x, x0) > minX && min(x, x0) < maxX && max(y, y0) > minY && min(y, y0) < maxY) {
                val now = color(i)
                if (now != joined) paths[now].moveTo(x0, y0)
                paths[now].lineTo(x, y)
                joined = now
            } else {
                joined = -1
            }
            x0 = x
            y0 = y
        }
    }

    fun draw(canvas: Canvas, paint: Paint, left: Double, top: Double, colors: IntArray? = null) {
        canvas.save()
        canvas.translate((this.left - left).toFloat(), (this.top - top).toFloat())
        for (i in paths.indices) {
            if (paths[i].isEmpty) continue
            if (colors != null) paint.color = colors[i]
            canvas.drawPath(paths[i], paint)
        }
        canvas.restore()
    }

    private companion object {
        const val EDGE = 20f // px, more than half a line's width
    }
}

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
        strokeWidth = 4 * dp
        line()
    }
    private val plannedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1A73E8.toInt()
        strokeWidth = 5 * dp
        line()
    }
    private val altPlannedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x9990A4AE.toInt()
        strokeWidth = 4 * dp
        line()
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
    private val routeColor = context.getColor(R.color.route)
    private val routeLines = Lines()
    private val heatLines by lazy(LazyThreadSafetyMode.NONE) { Lines(HEAT_LEVELS) }
    private val arrow = context.getDrawable(R.drawable.ic_position)!!
    private val pin = context.getDrawable(R.drawable.ic_pin)!!

    private var route: Route? = null
    private var plannedRoutes: List<PlannedRoute> = emptyList()
    private var plannedLines: List<Lines> = emptyList()
    private var selectedPlannedIndex = 0
    private var fitPending = false
    private var fitPlannedPending = false
    private var positioned = false

    // The marker, on its way from one fix to the next
    private var px = 0
    private var py = 0
    private var bearing = 0f
    private var fromX = 0
    private var fromY = 0
    private var fromBearing = 0f
    private var toX = 0
    private var toY = 0
    private var toBearing = 0f
    private var movedAt = 0L
    private var moving = false
    private var glideTime = GLIDE // ms, shorter if the phone speeds up animations
    private var drawnPoints = 0 // of a live route: the newest ones lie ahead of a marker that is under way
    private var pointsAtFix = 0
    private var estimated = false

    /** Extends the route to the current position while recording. */
    var live = false
        set(value) {
            if (field != value) invalidate()
            field = value
        }

    /** Thumbnails are not interactive and carry no credit line. They are drawn once and then moved as a picture. */
    var interactive = false
        set(value) {
            field = value
            setLayerType(if (value) LAYER_TYPE_NONE else LAYER_TYPE_HARDWARE, null)
        }

    /** Colors the route from blue (0) to red (max speed) when telemetry is present. */
    var heatmap = false
        set(value) {
            field = value
            invalidate()
        }

    /** Reference top speed (m/s) used to normalize the heatmap gradient. */
    var heatmapMaxSpeed = 0f
        set(value) {
            field = value
            heatLines.forget()
            invalidate()
        }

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
        interactive = false
    }

    /** Moves the marker there in step with the once-a-second fixes. An [estimated] position is drawn faintly. */
    fun setPosition(lat: Double, lon: Double, bearing: Float?, estimated: Boolean = false) {
        val x = mercatorX(lon)
        val y = mercatorY(lat)
        val direction = bearing ?: toBearing
        if (positioned && x == toX && y == toY && direction == toBearing && estimated == this.estimated) return
        val far = abs(x.toLong() - toX) + abs(y.toLong() - toY) > MAX_GLIDE
        this.estimated = estimated
        fromX = px
        fromY = py
        fromBearing = this.bearing
        toX = x
        toY = y
        toBearing = direction
        moving = true
        drawnPoints = pointsAtFix
        pointsAtFix = route?.size ?: 0
        glideTime = GLIDE * context.animationScale
        if (!positioned || far || glideTime == 0f) arrive()
        positioned = true
        movedAt = AnimationUtils.currentAnimationTimeMillis()
        if (follow) centre()
        invalidate()
    }

    private fun arrive() {
        moving = false
        px = toX
        py = toY
        bearing = toBearing
        drawnPoints = Int.MAX_VALUE
    }

    /** Where the marker is in this frame. */
    private fun glide() {
        if (!moving) return
        val part = (drawingTime - movedAt).coerceAtLeast(0) / glideTime
        if (part >= 1) {
            arrive()
        } else {
            px = fromX + ((toX - fromX) * part).roundToInt()
            py = fromY + ((toY - fromY) * part).roundToInt()
            bearing = fromBearing + turn(fromBearing, toBearing) * part
            postInvalidateOnAnimation()
        }
        if (follow) centre()
    }

    fun setLiveRoute(route: Route) {
        if (this.route !== route) invalidate()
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
        if (routes !== plannedRoutes) plannedLines = routes.map { Lines() }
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
        glide()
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
                routeColor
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
            if (idx != selectedPlannedIndex) drawPlanned(canvas, idx, altPlannedPaint, scale, left, top)
        }
        val chosen = plannedRoutes.getOrNull(selectedPlannedIndex) ?: return
        drawPlanned(canvas, selectedPlannedIndex, plannedPaint, scale, left, top)
        val count = chosen.xy.size / 2
        if (count > 0) {
            mark(canvas, pin, chosen.xy[2 * (count - 1)], chosen.xy[2 * (count - 1) + 1], 0f, scale, left, top)
        }
    }

    private fun drawPlanned(canvas: Canvas, index: Int, paint: Paint, scale: Double, left: Double, top: Double) {
        val xy = plannedRoutes[index].xy
        val lines = plannedLines[index]
        if (!lines.cover(xy, xy.size / 2, scale, left, top, width, height)) lines.build(2 * dp) { 0 }
        lines.draw(canvas, paint, left, top)
    }

    private fun drawRoute(canvas: Canvas, route: Route, scale: Double, left: Double, top: Double) {
        if (heatmap && route.hasTelemetry && heatmapMaxSpeed > 0f) {
            if (!heatLines.cover(route.xy, route.size, scale, left, top, width, height)) {
                heatLines.build(2 * dp) { heatLevel(route.speed(it), heatmapMaxSpeed) }
            }
            heatLines.draw(canvas, routePaint, left, top, HEAT_COLORS)
        } else {
            routePaint.color = routeColor
            // While recording, the line ends at the marker.
            val toMarker = live && positioned
            val known = if (toMarker) min(route.size, drawnPoints).coerceAtLeast(1) else route.size
            if (!routeLines.cover(route.xy, known, scale, left, top, width, height)) routeLines.build(2 * dp) { 0 }
            routeLines.draw(canvas, routePaint, left, top)
            if (toMarker) canvas.drawLine(
                (route.x(known - 1) * scale - left).toFloat(), (route.y(known - 1) * scale - top).toFloat(),
                (px * scale - left).toFloat(), (py * scale - top).toFloat(), routePaint
            )
        }
        if (!live && !positioned) {
            val end = route.size - 1
            mark(canvas, arrow, route.x(0), route.y(0), 0f, scale, left, top)
            mark(canvas, pin, route.x(end), route.y(end), 0f, scale, left, top)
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
