package gr.uni.kinites.indoorsignalmap.util

import gr.uni.kinites.indoorsignalmap.data.SignalPointEntity
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure-Kotlin Inverse Distance Weighting (Shepard's IDW, p=2) grid interpolator for continuous
 * indoor signal heatmaps. Uses aspect-ratio-corrected Euclidean distances and smooth spatial
 * falloff outside measured regions so unmeasured corners remain unobstructed.
 */
object IdwHeatmapInterpolator {

    const val DEFAULT_BASE_INFLUENCE_RADIUS = 0.24f

    /**
     * Renders an ARGB pixel buffer of size [gridWidth] x [gridHeight].
     *
     * @param points Recorded measurements in normalized [0..1] floor-plan coordinates.
     * @param gridWidth Width of the interpolation grid in pixels (e.g. 128).
     * @param gridHeight Height of the interpolation grid in pixels (e.g. 96).
     * @param aspectRatio Floor-plan aspect ratio (`bitmapWidth / bitmapHeight`) for isotropic distance.
     * @param influenceRadius Normalized influence radius along the shorter axis (e.g. 0.10..0.55).
     * @param maxAlpha Peak heatmap opacity in [0..255].
     */
    fun renderGridPixels(
        points: List<SignalPointEntity>,
        gridWidth: Int,
        gridHeight: Int,
        aspectRatio: Float = 1f,
        influenceRadius: Float = DEFAULT_BASE_INFLUENCE_RADIUS,
        maxAlpha: Int = SignalColorMapper.DEFAULT_HEATMAP_ALPHA
    ): IntArray {
        val totalPixels = gridWidth * gridHeight
        val pixels = IntArray(totalPixels)
        if (points.isEmpty() || gridWidth <= 0 || gridHeight <= 0 || maxAlpha <= 0) {
            return pixels
        }

        val clampedMaxAlpha = maxAlpha.coerceIn(0, 255)
        val safeAspect = aspectRatio.coerceIn(0.2f, 5.0f)
        val xScale = if (safeAspect >= 1f) safeAspect else 1f
        val yScale = if (safeAspect < 1f) 1f / safeAspect else 1f

        val radius = influenceRadius.coerceIn(0.05f, 0.85f)
        val innerFullRadius = radius * 0.65f
        val outerFadeRadius = radius * 1.45f
        val outerFadeRadiusSq = outerFadeRadius * outerFadeRadius
        val fadeSpan = (outerFadeRadius - innerFullRadius).coerceAtLeast(1e-4f)

        val count = points.size
        val px = FloatArray(count)
        val py = FloatArray(count)
        val pDbm = FloatArray(count)
        for (i in 0 until count) {
            px[i] = points[i].normalizedX * xScale
            py[i] = points[i].normalizedY * yScale
            pDbm[i] = points[i].dbm.toFloat()
        }

        val invW = 1f / gridWidth.toFloat()
        val invH = 1f / gridHeight.toFloat()

        var idx = 0
        for (row in 0 until gridHeight) {
            val gy = ((row + 0.5f) * invH) * yScale
            for (col in 0 until gridWidth) {
                val gx = ((col + 0.5f) * invW) * xScale

                var weightedDbmSum = 0f
                var weightSum = 0f
                var minDistSq = Float.MAX_VALUE
                var exactDbm = 0f
                var hasExact = false

                for (i in 0 until count) {
                    val dx = gx - px[i]
                    val dy = gy - py[i]
                    val distSq = dx * dx + dy * dy
                    if (distSq < minDistSq) {
                        minDistSq = distSq
                    }
                    if (distSq < 1e-6f) {
                        exactDbm = pDbm[i]
                        hasExact = true
                        break
                    }
                    // Include contributions up to 2.2x outer fade radius for smooth transitions.
                    val cutoffSq = outerFadeRadiusSq * 4.84f
                    if (distSq <= cutoffSq) {
                        val w = 1f / distSq
                        weightedDbmSum += w * pDbm[i]
                        weightSum += w
                    }
                }

                if (minDistSq >= outerFadeRadiusSq || (!hasExact && weightSum <= 0f)) {
                    pixels[idx++] = 0
                    continue
                }

                val interpolatedDbm = if (hasExact) {
                    exactDbm.roundToInt()
                } else {
                    (weightedDbmSum / weightSum).roundToInt()
                }

                val nearestDist = sqrt(minDistSq)
                val alphaFactor = if (nearestDist <= innerFullRadius) {
                    1f
                } else {
                    val t = ((outerFadeRadius - nearestDist) / fadeSpan).coerceIn(0f, 1f)
                    // Smoothstep cubic falloff for visually seamless edges
                    t * t * (3f - 2f * t)
                }

                val cellAlpha = (clampedMaxAlpha * alphaFactor).roundToInt().coerceIn(0, 255)
                pixels[idx++] = if (cellAlpha == 0) {
                    0
                } else {
                    SignalColorMapper.getInterpolatedColor(interpolatedDbm, cellAlpha)
                }
            }
        }

        return pixels
    }

    /**
     * Computes grid dimensions proportional to the floor-plan aspect ratio while keeping the
     * longer side capped at [maxGridDim] (default 128) for fast millisecond rendering.
     */
    fun computeGridDimensions(
        bitmapWidth: Int,
        bitmapHeight: Int,
        maxGridDim: Int = 128
    ): Pair<Int, Int> {
        if (bitmapWidth <= 0 || bitmapHeight <= 0) return maxGridDim to maxGridDim
        val longest = maxOf(bitmapWidth, bitmapHeight).toFloat()
        val scale = min(1f, maxGridDim.toFloat() / longest)
        val w = (bitmapWidth * scale).roundToInt().coerceIn(16, maxGridDim)
        val h = (bitmapHeight * scale).roundToInt().coerceIn(16, maxGridDim)
        return w to h
    }
}
