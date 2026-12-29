package gr.uni.kinites.indoorsignalmap.util

import gr.uni.kinites.indoorsignalmap.data.SignalPointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IdwHeatmapInterpolatorTest {

    private fun point(x: Float, y: Float, dbm: Int): SignalPointEntity {
        return SignalPointEntity(
            floorId = 0,
            normalizedX = x,
            normalizedY = y,
            dbm = dbm,
            networkType = "5G NR"
        )
    }

    @Test
    fun emptyPointsProduceAllTransparentPixels() {
        val pixels = IdwHeatmapInterpolator.renderGridPixels(
            points = emptyList(),
            gridWidth = 32,
            gridHeight = 24
        )
        assertEquals(32 * 24, pixels.size)
        assertTrue(pixels.all { it == 0 })
    }

    @Test
    fun singlePointColorsCenterAndFadesOutsideRadius() {
        val pixels = IdwHeatmapInterpolator.renderGridPixels(
            points = listOf(point(0.2f, 0.5f, -55)),
            gridWidth = 50,
            gridHeight = 50,
            aspectRatio = 1f,
            influenceRadius = 0.2f,
            maxAlpha = 180
        )

        // Cell near (0.2, 0.5) -> col ~10, row ~25 should be full green at alpha 180
        val centerPixel = pixels[25 * 50 + 10]
        assertEquals(180, (centerPixel ushr 24) and 0xFF)
        assertEquals("#00FF00", SignalColorMapper.toHexStringFromColor(centerPixel))

        // Far corner (0.95, 0.95) is well beyond 1.45 * 0.2 = 0.29 -> transparent
        val farPixel = pixels[48 * 50 + 48]
        assertEquals(0, farPixel)
    }

    @Test
    fun twoSymmetricPointsInterpolateMidpointToAverageDbm() {
        val pts = listOf(
            point(0.3f, 0.5f, -60),  // Green #00FF00
            point(0.7f, 0.5f, -110)  // Red   #FF0000
        )
        val pixels = IdwHeatmapInterpolator.renderGridPixels(
            points = pts,
            gridWidth = 101,
            gridHeight = 101,
            aspectRatio = 1f,
            influenceRadius = 0.35f,
            maxAlpha = 200
        )

        // Exact midpoint (col 50, row 50) -> avg(-60, -110) = -85 dBm -> Yellow #FFFF00
        val midPixel = pixels[50 * 101 + 50]
        assertEquals(200, (midPixel ushr 24) and 0xFF)
        assertEquals("#FFFF00", SignalColorMapper.toHexStringFromColor(midPixel))
    }

    @Test
    fun computeGridDimensionsRespectsAspectRatioAndCap() {
        val (w, h) = IdwHeatmapInterpolator.computeGridDimensions(1200, 900, maxGridDim = 128)
        assertEquals(128, w)
        assertEquals(96, h)

        val (pw, ph) = IdwHeatmapInterpolator.computeGridDimensions(900, 1200, maxGridDim = 128)
        assertEquals(96, pw)
        assertEquals(128, ph)
    }
}
