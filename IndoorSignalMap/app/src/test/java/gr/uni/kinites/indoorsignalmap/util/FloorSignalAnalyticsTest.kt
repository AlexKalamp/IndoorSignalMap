package gr.uni.kinites.indoorsignalmap.util

import gr.uni.kinites.indoorsignalmap.data.SignalPointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloorSignalAnalyticsTest {

    private fun pt(dbm: Int): SignalPointEntity = SignalPointEntity(
        floorId = 0,
        normalizedX = 0.5f,
        normalizedY = 0.5f,
        dbm = dbm,
        networkType = "5G NR"
    )

    @Test
    fun emptyListReturnsEmptySummary() {
        val summary = FloorSignalAnalytics.compute(emptyList())
        assertTrue(summary.isEmpty)
        assertEquals(0, summary.sampleCount)
        assertNull(summary.avgDbm)
        assertNull(summary.minDbm)
        assertNull(summary.maxDbm)
        assertEquals(0, summary.coverageScore)
    }

    @Test
    fun singleExcellentPointHasFullStrongCoverageAndTopScore() {
        val summary = FloorSignalAnalytics.compute(listOf(pt(-50)))
        assertFalse(summary.isEmpty)
        assertEquals(1, summary.sampleCount)
        assertEquals(-50, summary.avgDbm)
        assertEquals(-50, summary.minDbm)
        assertEquals(-50, summary.maxDbm)
        assertEquals(1, summary.strongCount)
        assertEquals(100, summary.strongPercent)
        assertEquals(0, summary.fairPercent)
        assertEquals(0, summary.weakPercent)
        assertEquals(0, summary.deadPercent)
        assertEquals(100, summary.coverageScore)
    }

    @Test
    fun mixedDemoPointsComputeAccurateBucketsAndMetrics() {
        // Matches the 9 built-in demo points:
        // Strong (>= -80): -48, -56, -66, -74  (4 points -> 44%)
        // Fair (-90..-81): -84, -89            (2 points -> 22%)
        // Weak (-115..-91): -95, -106          (2 points -> 22%)
        // Dead (< -115): -118                  (1 point  -> 11%)
        val points = listOf(-48, -56, -66, -74, -84, -89, -95, -106, -118).map(::pt)
        val summary = FloorSignalAnalytics.compute(points)

        assertEquals(9, summary.sampleCount)
        assertEquals(-82, summary.avgDbm) // -736 / 9 = -81.77 -> -82
        assertEquals(-118, summary.minDbm)
        assertEquals(-48, summary.maxDbm)
        assertEquals(4, summary.strongCount)
        assertEquals(2, summary.fairCount)
        assertEquals(2, summary.weakCount)
        assertEquals(1, summary.deadCount)
        assertEquals(44, summary.strongPercent)
        assertEquals(22, summary.fairPercent)
        assertEquals(22, summary.weakPercent)
        assertEquals(11, summary.deadPercent)
        assertTrue(summary.coverageScore in 45..65)
    }

    @Test
    fun deadSignalClampsScoreToZero() {
        val summary = FloorSignalAnalytics.compute(listOf(pt(-125), pt(-130)))
        assertEquals(2, summary.deadCount)
        assertEquals(100, summary.deadPercent)
        assertEquals(0, summary.coverageScore)
    }
}
