package gr.uni.kinites.indoorsignalmap.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalColorMapperTest {

    @Test
    fun discreteColorsMatchSpecZones() {
        assertEquals(SignalColorMapper.COLOR_EXCELLENT, SignalColorMapper.getDiscreteColor(-40, 255))
        assertEquals(SignalColorMapper.COLOR_EXCELLENT, SignalColorMapper.getDiscreteColor(-60, 255))
        assertEquals(SignalColorMapper.COLOR_GOOD, SignalColorMapper.getDiscreteColor(-61, 255))
        assertEquals(SignalColorMapper.COLOR_GOOD, SignalColorMapper.getDiscreteColor(-80, 255))
        assertEquals(SignalColorMapper.COLOR_FAIR, SignalColorMapper.getDiscreteColor(-85, 255))
        assertEquals(SignalColorMapper.COLOR_POOR, SignalColorMapper.getDiscreteColor(-95, 255))
        assertEquals(SignalColorMapper.COLOR_VERY_POOR, SignalColorMapper.getDiscreteColor(-105, 255))
        assertEquals(SignalColorMapper.COLOR_VERY_POOR, SignalColorMapper.getDiscreteColor(-115, 255))
        assertEquals(SignalColorMapper.COLOR_NO_SIGNAL, SignalColorMapper.getDiscreteColor(-116, 255))
    }

    @Test
    fun interpolatedAnchorsMatchZoneMidpoints() {
        assertEquals("#00FF00", SignalColorMapper.toHexString(-50, interpolated = true))
        assertEquals("#00FF00", SignalColorMapper.toHexString(-60, interpolated = true))
        assertEquals("#99FF00", SignalColorMapper.toHexString(-70, interpolated = true))
        assertEquals("#FFFF00", SignalColorMapper.toHexString(-85, interpolated = true))
        assertEquals("#FF9900", SignalColorMapper.toHexString(-95, interpolated = true))
        assertEquals("#FF0000", SignalColorMapper.toHexString(-105, interpolated = true))
        assertEquals("#FF0000", SignalColorMapper.toHexString(-115, interpolated = true))
        assertEquals("#444444", SignalColorMapper.toHexString(-120, interpolated = true))
        assertEquals("#444444", SignalColorMapper.toHexString(-135, interpolated = true))
    }

    @Test
    fun interpolatedAlphaIsClampedProperly() {
        val transparent = SignalColorMapper.getInterpolatedColor(-60, -20)
        assertEquals(0, (transparent ushr 24) and 0xFF)

        val opaque = SignalColorMapper.getInterpolatedColor(-60, 999)
        assertEquals(255, (opaque ushr 24) and 0xFF)

        val defaultAlpha = SignalColorMapper.getInterpolatedColor(-60)
        assertEquals(SignalColorMapper.DEFAULT_HEATMAP_ALPHA, (defaultAlpha ushr 24) and 0xFF)
    }

    @Test
    fun qualityLabelsCoverAllRanges() {
        assertTrue(SignalColorMapper.getQualityLabel(-55).contains("Excellent"))
        assertTrue(SignalColorMapper.getQualityLabel(-72).contains("Good"))
        assertTrue(SignalColorMapper.getQualityLabel(-85).contains("Fair"))
        assertTrue(SignalColorMapper.getQualityLabel(-95).contains("Poor"))
        assertTrue(SignalColorMapper.getQualityLabel(-110).contains("Οριακό"))
        assertTrue(SignalColorMapper.getQualityLabel(-120).contains("No Signal"))
    }
}
