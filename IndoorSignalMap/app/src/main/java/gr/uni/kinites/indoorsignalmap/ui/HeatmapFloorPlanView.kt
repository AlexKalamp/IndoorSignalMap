package gr.uni.kinites.indoorsignalmap.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import gr.uni.kinites.indoorsignalmap.data.SignalPointEntity
import gr.uni.kinites.indoorsignalmap.util.SignalColorMapper
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Interactive floor-plan canvas view with pinch-to-zoom, panning, tap-to-record / tap-to-inspect
 * markers, long-press averaged-sampling target reticle, and an offscreen-cached signal overlay.
 */
class HeatmapFloorPlanView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var floorBitmap: Bitmap? = null
    private var overlayBitmap: Bitmap? = null
    private var overlayCanvas: Canvas? = null
    private var overlayDirty: Boolean = true

    private var signalPoints: List<SignalPointEntity> = emptyList()

    var selectedPointId: Long? = null
        set(value) {
            if (field != value) {
                field = value
                overlayDirty = true
                invalidate()
            }
        }

    private var samplingNormX: Float? = null
    private var samplingNormY: Float? = null

    /**
     * When true, draws translucent radial-gradient heatmap circles beneath markers.
     * When false, draws larger solid markers only.
     */
    var useRadialHeatmap: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                overlayDirty = true
                invalidate()
            }
        }

    /**
     * Heatmap radius expressed as a fraction of the floor plan's shorter side,
     * ensuring consistent visual sizing across both built-in and high-res custom floor plans.
     */
    var heatmapRadiusFactor: Float = DEFAULT_RADIUS_FACTOR
        set(value) {
            val clamped = value.coerceIn(MIN_RADIUS_FACTOR, MAX_RADIUS_FACTOR)
            if (field != clamped) {
                field = clamped
                overlayDirty = true
                invalidate()
            }
        }

    var onFloorTapListener: ((normalizedX: Float, normalizedY: Float) -> Unit)? = null
    var onPointSelectedListener: ((point: SignalPointEntity) -> Unit)? = null
    var onFloorLongPressListener: ((normalizedX: Float, normalizedY: Float) -> Unit)? = null
    var onZoomChangedListener: ((scaleFactor: Float) -> Unit)? = null

    private val transformMatrix = Matrix()
    private val inverseMatrix = Matrix()
    private val matrixValues = FloatArray(9)
    private val tapPointBuffer = FloatArray(2)
    private val labelRect = RectF()

    private var baseScale = 1f
    private var minScale = 0.8f
    private var maxScale = 5.0f
    private var isInitializedMatrix = false

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val centerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val centerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 3f
    }
    private val selectedRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#2563EB")
        strokeWidth = 5f
    }
    private val samplingReticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#2563EB")
        strokeWidth = 4f
    }
    private val samplingFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(65, 37, 99, 235)
    }
    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(190, 15, 23, 42)
    }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 20f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#CBD5E1")
        strokeWidth = 3f
    }

    private val scaleGestureDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val currentScale = getCurrentScale()
                if (currentScale <= 0f) return false
                val targetScale = (currentScale * detector.scaleFactor).coerceIn(minScale, maxScale)
                val scaleFactor = targetScale / currentScale

                transformMatrix.postScale(scaleFactor, scaleFactor, detector.focusX, detector.focusY)
                constrainMatrixBounds()
                onZoomChangedListener?.invoke(getCurrentScale() / baseScale)
                invalidate()
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                performClick()
                handleTapAtScreenPoint(e.x, e.y)
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (!scaleGestureDetector.isInProgress) {
                    handleLongPressAtScreenPoint(e.x, e.y)
                }
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val currentScale = getCurrentScale()
                val currentZoom = currentScale / baseScale
                if (currentZoom > 1.6f) {
                    resetZoomAndPan()
                } else {
                    val targetScale = (currentScale * 1.8f).coerceIn(minScale, maxScale)
                    val factor = targetScale / currentScale
                    transformMatrix.postScale(factor, factor, e.x, e.y)
                    constrainMatrixBounds()
                    onZoomChangedListener?.invoke(getCurrentScale() / baseScale)
                    invalidate()
                }
                return true
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float
            ): Boolean {
                if (!scaleGestureDetector.isInProgress) {
                    transformMatrix.postTranslate(-distanceX, -distanceY)
                    constrainMatrixBounds()
                    invalidate()
                }
                return true
            }
        }
    )

    fun setFloorPlanBitmap(bitmap: Bitmap) {
        if (floorBitmap === bitmap) return
        floorBitmap = bitmap
        isInitializedMatrix = false
        overlayDirty = true
        fitBitmapToView()
        onZoomChangedListener?.invoke(1.0f)
        invalidate()
    }

    fun setPoints(points: List<SignalPointEntity>) {
        signalPoints = points
        if (selectedPointId != null && points.none { it.id == selectedPointId }) {
            selectedPointId = null
        }
        overlayDirty = true
        invalidate()
    }

    fun setSamplingTarget(normX: Float?, normY: Float?) {
        samplingNormX = normX
        samplingNormY = normY
        invalidate()
    }

    fun resetZoomAndPan() {
        isInitializedMatrix = false
        fitBitmapToView()
        onZoomChangedListener?.invoke(1.0f)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fitBitmapToView()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        releaseOverlayBitmap()
    }

    private fun releaseOverlayBitmap() {
        overlayBitmap?.recycle()
        overlayBitmap = null
        overlayCanvas = null
        overlayDirty = true
    }

    private fun ensureOverlayBitmap(width: Int, height: Int): Canvas {
        val existing = overlayBitmap
        if (existing != null && !existing.isRecycled && existing.width == width && existing.height == height) {
            return overlayCanvas ?: Canvas(existing).also { overlayCanvas = it }
        }
        existing?.recycle()
        val created = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        overlayBitmap = created
        return Canvas(created).also { overlayCanvas = it }
    }

    private fun computeScaleRatio(bmp: Bitmap): Float {
        val minDim = min(bmp.width, bmp.height).toFloat()
        return (minDim / REFERENCE_MIN_DIM).coerceIn(0.4f, 4.0f)
    }

    private fun rebuildOverlayBitmap(bmp: Bitmap) {
        val canvas = ensureOverlayBitmap(bmp.width, bmp.height)
        overlayBitmap?.eraseColor(Color.TRANSPARENT)

        val bmpW = bmp.width.toFloat()
        val bmpH = bmp.height.toFloat()
        val minDim = min(bmpW, bmpH)
        val scaleRatio = computeScaleRatio(bmp)

        val radius = (minDim * heatmapRadiusFactor).coerceIn(minDim * MIN_RADIUS_FACTOR, minDim * MAX_RADIUS_FACTOR)
        val markerRadius = (if (useRadialHeatmap) 11f else 22f) * scaleRatio
        centerStrokePaint.strokeWidth = 3f * scaleRatio
        selectedRingPaint.strokeWidth = 5f * scaleRatio
        labelTextPaint.textSize = 20f * scaleRatio
        borderPaint.strokeWidth = 3f * scaleRatio

        val padX = 10f * scaleRatio
        val pillTopOffset = 36f * scaleRatio
        val pillBottomOffset = 8f * scaleRatio
        val textBaselineOffset = 15f * scaleRatio
        val cornerRadius = 8f * scaleRatio

        // Pass 1: Draw radial gradients beneath all markers so markers and labels stay crisp.
        if (useRadialHeatmap) {
            for (pt in signalPoints) {
                val cx = pt.normalizedX * bmpW
                val cy = pt.normalizedY * bmpH

                val centerColor = SignalColorMapper.getInterpolatedColor(
                    dbm = pt.dbm,
                    alpha = SignalColorMapper.DEFAULT_HEATMAP_ALPHA
                )
                val midColor = SignalColorMapper.getInterpolatedColor(
                    dbm = pt.dbm,
                    alpha = (SignalColorMapper.DEFAULT_HEATMAP_ALPHA * 0.55f).toInt()
                )
                val edgeColor = Color.argb(
                    0,
                    Color.red(centerColor),
                    Color.green(centerColor),
                    Color.blue(centerColor)
                )

                gradientPaint.shader = RadialGradient(
                    cx,
                    cy,
                    radius,
                    intArrayOf(centerColor, midColor, edgeColor),
                    GRADIENT_STOPS,
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, radius, gradientPaint)
            }
            gradientPaint.shader = null
        }

        // Pass 2: Draw markers, selection halo, and dBm value badges.
        for (pt in signalPoints) {
            val cx = pt.normalizedX * bmpW
            val cy = pt.normalizedY * bmpH

            if (pt.id == selectedPointId) {
                canvas.drawCircle(cx, cy, markerRadius + 10f * scaleRatio, selectedRingPaint)
            }

            centerDotPaint.color = SignalColorMapper.getInterpolatedColor(pt.dbm, 240)
            canvas.drawCircle(cx, cy, markerRadius, centerDotPaint)
            canvas.drawCircle(cx, cy, markerRadius, centerStrokePaint)

            val labelText = "${pt.dbm} dBm"
            val textWidth = labelTextPaint.measureText(labelText)
            labelRect.set(
                cx - textWidth / 2f - padX,
                cy - markerRadius - pillTopOffset,
                cx + textWidth / 2f + padX,
                cy - markerRadius - pillBottomOffset
            )
            canvas.drawRoundRect(labelRect, cornerRadius, cornerRadius, labelBgPaint)
            canvas.drawText(labelText, cx, cy - markerRadius - textBaselineOffset, labelTextPaint)
        }

        overlayDirty = false
    }

    private fun fitBitmapToView() {
        val bmp = floorBitmap ?: return
        if (width <= 0 || height <= 0) return

        val pad = 20f
        val availW = (width - pad * 2).coerceAtLeast(1f)
        val availH = (height - pad * 2).coerceAtLeast(1f)

        val scaleX = availW / bmp.width.toFloat()
        val scaleY = availH / bmp.height.toFloat()
        baseScale = min(scaleX, scaleY)
        minScale = baseScale * 0.75f
        maxScale = baseScale * 5.0f

        val dx = (width - bmp.width * baseScale) / 2f
        val dy = (height - bmp.height * baseScale) / 2f

        transformMatrix.reset()
        transformMatrix.postScale(baseScale, baseScale)
        transformMatrix.postTranslate(dx, dy)
        isInitializedMatrix = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val bmp = floorBitmap ?: return
        if (bmp.isRecycled) return
        if (!isInitializedMatrix) {
            fitBitmapToView()
        }
        if (overlayDirty) {
            rebuildOverlayBitmap(bmp)
        }

        canvas.save()
        canvas.concat(transformMatrix)

        canvas.drawBitmap(bmp, 0f, 0f, bitmapPaint)
        overlayBitmap?.takeIf { !it.isRecycled }?.let { overlay ->
            canvas.drawBitmap(overlay, 0f, 0f, bitmapPaint)
        }

        // Draw active long-press averaged sampling reticle if in progress.
        val sNx = samplingNormX
        val sNy = samplingNormY
        if (sNx != null && sNy != null) {
            val scaleRatio = computeScaleRatio(bmp)
            val cx = sNx * bmp.width.toFloat()
            val cy = sNy * bmp.height.toFloat()
            val outerR = 30f * scaleRatio
            val crossHalf = 40f * scaleRatio
            samplingReticlePaint.strokeWidth = 4f * scaleRatio
            canvas.drawCircle(cx, cy, outerR, samplingFillPaint)
            canvas.drawCircle(cx, cy, outerR, samplingReticlePaint)
            canvas.drawLine(cx - crossHalf, cy, cx + crossHalf, cy, samplingReticlePaint)
            canvas.drawLine(cx, cy - crossHalf, cx, cy + crossHalf, samplingReticlePaint)
        }

        canvas.drawRect(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat(), borderPaint)

        canvas.restore()
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        var handled = scaleGestureDetector.onTouchEvent(event)
        handled = gestureDetector.onTouchEvent(event) || handled
        return handled || super.onTouchEvent(event)
    }

    private fun mapScreenToBitmap(screenX: Float, screenY: Float): Boolean {
        if (!transformMatrix.invert(inverseMatrix)) return false
        tapPointBuffer[0] = screenX
        tapPointBuffer[1] = screenY
        inverseMatrix.mapPoints(tapPointBuffer)
        return true
    }

    private fun findHitPoint(bmp: Bitmap, bitmapX: Float, bitmapY: Float): SignalPointEntity? {
        if (signalPoints.isEmpty()) return null
        val currentScale = getCurrentScale().coerceAtLeast(0.01f)
        val screenHitRadiusPx = HIT_TARGET_DP * resources.displayMetrics.density
        val markerRadiusBmp = (if (useRadialHeatmap) 11f else 22f) * computeScaleRatio(bmp)
        val hitRadiusBmp = max(screenHitRadiusPx / currentScale, markerRadiusBmp * 1.4f)

        val bmpW = bmp.width.toFloat()
        val bmpH = bmp.height.toFloat()

        var closest: SignalPointEntity? = null
        var closestDist = Float.MAX_VALUE
        // Iterate in reverse so topmost drawn markers win ties.
        for (i in signalPoints.lastIndex downTo 0) {
            val pt = signalPoints[i]
            val dist = hypot(pt.normalizedX * bmpW - bitmapX, pt.normalizedY * bmpH - bitmapY)
            if (dist <= hitRadiusBmp && dist < closestDist) {
                closestDist = dist
                closest = pt
            }
        }
        return closest
    }

    private fun handleTapAtScreenPoint(screenX: Float, screenY: Float) {
        val bmp = floorBitmap ?: return
        if (!mapScreenToBitmap(screenX, screenY)) return

        val bitmapX = tapPointBuffer[0]
        val bitmapY = tapPointBuffer[1]

        // 1. Check if the user tapped an existing marker to inspect/edit/delete it.
        val hitPoint = findHitPoint(bmp, bitmapX, bitmapY)
        if (hitPoint != null && onPointSelectedListener != null) {
            selectedPointId = hitPoint.id
            onPointSelectedListener?.invoke(hitPoint)
            return
        }

        // 2. Otherwise record a new measurement inside the floor-plan bounds.
        if (bitmapX in 0f..bmp.width.toFloat() && bitmapY in 0f..bmp.height.toFloat()) {
            selectedPointId = null
            val normX = (bitmapX / bmp.width.toFloat()).coerceIn(0f, 1f)
            val normY = (bitmapY / bmp.height.toFloat()).coerceIn(0f, 1f)
            onFloorTapListener?.invoke(normX, normY)
        }
    }

    private fun handleLongPressAtScreenPoint(screenX: Float, screenY: Float) {
        val bmp = floorBitmap ?: return
        if (!mapScreenToBitmap(screenX, screenY)) return

        val bitmapX = tapPointBuffer[0]
        val bitmapY = tapPointBuffer[1]

        if (bitmapX in 0f..bmp.width.toFloat() && bitmapY in 0f..bmp.height.toFloat()) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            selectedPointId = null
            val normX = (bitmapX / bmp.width.toFloat()).coerceIn(0f, 1f)
            val normY = (bitmapY / bmp.height.toFloat()).coerceIn(0f, 1f)
            onFloorLongPressListener?.invoke(normX, normY)
        }
    }

    private fun getCurrentScale(): Float {
        transformMatrix.getValues(matrixValues)
        return matrixValues[Matrix.MSCALE_X]
    }

    private fun constrainMatrixBounds() {
        val bmp = floorBitmap ?: return
        transformMatrix.getValues(matrixValues)
        val scale = matrixValues[Matrix.MSCALE_X]
        val transX = matrixValues[Matrix.MTRANS_X]
        val transY = matrixValues[Matrix.MTRANS_Y]

        val scaledW = bmp.width * scale
        val scaledH = bmp.height * scale

        val margin = 80f
        val minX = min(margin, width - scaledW - margin)
        val maxX = max(width - margin, scaledW + margin) - scaledW
        val minY = min(margin, height - scaledH - margin)
        val maxY = max(height - margin, scaledH + margin) - scaledH

        val clampedX = transX.coerceIn(minX, maxX)
        val clampedY = transY.coerceIn(minY, maxY)

        if (clampedX != transX || clampedY != transY) {
            transformMatrix.postTranslate(clampedX - transX, clampedY - transY)
        }
    }

    companion object {
        private const val REFERENCE_MIN_DIM = 900f
        private const val HIT_TARGET_DP = 28f
        const val DEFAULT_RADIUS_FACTOR = 0.105f
        const val MIN_RADIUS_FACTOR = 0.03f
        const val MAX_RADIUS_FACTOR = 0.30f
        private val GRADIENT_STOPS = floatArrayOf(0f, 0.55f, 1f)
    }
}
