package gr.uni.kinites.indoorsignalmap.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalAveragerTest {

    @Test
    fun emptyListReturnsNull() {
        assertNull(SignalAverager.aggregate(emptyList()))
    }

    @Test
    fun singleSamplePreservesNetworkTypeWithoutSuffix() {
        val result = SignalAverager.aggregate(
            listOf(SignalReading(dbm = -72, networkType = "5G NR", isLiveHardwareReading = true))
        )!!
        assertEquals(-72, result.averageDbm)
        assertEquals(-72, result.minDbm)
        assertEquals(-72, result.maxDbm)
        assertEquals(1, result.sampleCount)
        assertEquals("5G NR", result.networkType)
        assertTrue(result.isLiveHardwareReading)
    }

    @Test
    fun multipleSamplesComputeRoundedAverageMinMaxAndDominantNetwork() {
        val samples = listOf(
            SignalReading(dbm = -70, networkType = "4G LTE", isLiveHardwareReading = true),
            SignalReading(dbm = -73, networkType = "5G NR", isLiveHardwareReading = true),
            SignalReading(dbm = -74, networkType = "5G NR", isLiveHardwareReading = true),
            SignalReading(dbm = -76, networkType = "5G NR", isLiveHardwareReading = true),
            SignalReading(dbm = -71, networkType = "4G LTE", isLiveHardwareReading = true),
            SignalReading(dbm = -75, networkType = "5G NR", isLiveHardwareReading = true)
        )
        // Sum = -439, average = -73.166... -> rounds to -73
        val result = SignalAverager.aggregate(samples)!!
        assertEquals(-73, result.averageDbm)
        assertEquals(-76, result.minDbm)
        assertEquals(-70, result.maxDbm)
        assertEquals(6, result.sampleCount)
        assertEquals("5G NR (avg 6x)", result.networkType)
        assertTrue(result.isLiveHardwareReading)
    }

    @Test
    fun simulatedSamplesReportNonLive() {
        val samples = listOf(
            SignalReading(dbm = -80, networkType = "4G/5G (Test)", isLiveHardwareReading = false),
            SignalReading(dbm = -82, networkType = "4G/5G (Test)", isLiveHardwareReading = false)
        )
        val result = SignalAverager.aggregate(samples)!!
        assertEquals(-81, result.averageDbm)
        assertFalse(result.isLiveHardwareReading)
    }
}
