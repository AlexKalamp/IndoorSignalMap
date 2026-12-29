package gr.uni.kinites.indoorsignalmap.util

import gr.uni.kinites.indoorsignalmap.data.SignalPointEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class SignalDataExporterTest {

    private val samplePoints = listOf(
        SignalPointEntity(
            id = 1L,
            floorId = 0,
            normalizedX = 0.25f,
            normalizedY = 0.5f,
            dbm = -58,
            networkType = "5G \"NR\", Test",
            timestamp = 1_700_000_000_000L
        ),
        SignalPointEntity(
            id = 2L,
            floorId = 2,
            normalizedX = 0.75f,
            normalizedY = 0.125f,
            dbm = -118,
            networkType = "4G LTE",
            timestamp = 1_700_000_060_000L
        )
    )

    @Test
    fun csvOutputContainsHeaderEscapedFieldsAndFormattedCoords() {
        val csv = SignalDataExporter.buildCsvContent(samplePoints, ZoneOffset.UTC)
        val lines = csv.trim().lines()

        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("id,floor_id,floor_name,normalized_x,normalized_y,dbm"))
        assertTrue(lines[1].contains("0.2500,0.5000,-58"))
        assertTrue(lines[1].contains("\"5G \"\"NR\"\", Test\""))
        assertTrue(lines[1].contains("#00FF00"))
        assertTrue(lines[2].contains("0.7500,0.1250,-118"))
        assertTrue(lines[2].contains("#444444"))
    }

    @Test
    fun jsonOutputIsValidAndIncludesAllMeasurements() {
        val jsonStr = SignalDataExporter.buildJsonContent(
            points = samplePoints,
            exportedAt = Instant.ofEpochMilli(1_700_000_120_000L),
            zoneId = ZoneOffset.UTC
        )
        val root = JSONObject(jsonStr)
        assertEquals("Indoor Mobile Signal Map", root.getString("project"))
        assertEquals(2, root.getInt("total_measurements"))

        val measurements = root.getJSONArray("measurements")
        assertEquals(2, measurements.length())

        val first = measurements.getJSONObject(0)
        assertEquals(1L, first.getLong("id"))
        assertEquals(-58, first.getInt("dbm"))
        assertEquals("#00FF00", first.getString("colorHex"))
        assertEquals("5G \"NR\", Test", first.getString("networkType"))

        val second = measurements.getJSONObject(1)
        assertEquals(2, second.getInt("floorId"))
        assertEquals(-118, second.getInt("dbm"))
        assertEquals("#444444", second.getString("colorHex"))
    }

    @Test
    fun mimeTypeConstantsMatchStandardTypes() {
        assertEquals("text/csv", SignalDataExporter.MIME_CSV)
        assertEquals("application/json", SignalDataExporter.MIME_JSON)
        assertEquals("image/png", SignalDataExporter.MIME_PNG)
    }
}
