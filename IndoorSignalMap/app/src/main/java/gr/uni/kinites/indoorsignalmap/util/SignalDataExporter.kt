package gr.uni.kinites.indoorsignalmap.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import gr.uni.kinites.indoorsignalmap.data.SignalPointEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ExportResult(
    val internalFilePath: String,
    val downloadsFileName: String?,
    val recordCount: Int
)

/**
 * Exports recorded signal measurements to CSV or JSON in app internal storage and (on API 29+)
 * the device Downloads folder via MediaStore.
 */
object SignalDataExporter {

    private val timestampFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun exportToCsv(context: Context, points: List<SignalPointEntity>): ExportResult {
        val content = buildCsvContent(points)
        val fileName = "indoor_signal_map_${System.currentTimeMillis()}.csv"
        return saveExportFile(context, fileName, "text/csv", content, points.size)
    }

    fun exportToJson(context: Context, points: List<SignalPointEntity>): ExportResult {
        val content = buildJsonContent(points)
        val fileName = "indoor_signal_map_${System.currentTimeMillis()}.json"
        return saveExportFile(context, fileName, "application/json", content, points.size)
    }

    fun buildCsvContent(
        points: List<SignalPointEntity>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val formatter = timestampFormatter.withZone(zoneId)
        val sb = StringBuilder()
        sb.appendLine("id,floor_id,floor_name,normalized_x,normalized_y,dbm,quality,hex_color,network_type,timestamp_iso")
        for (p in points) {
            val floorName = escapeCsv(floorName(p.floorId))
            val quality = escapeCsv(SignalColorMapper.getQualityLabel(p.dbm))
            val hex = SignalColorMapper.toHexString(p.dbm)
            val netType = escapeCsv(p.networkType)
            val dateStr = escapeCsv(formatter.format(Instant.ofEpochMilli(p.timestamp)))
            sb.appendLine(
                "${p.id},${p.floorId},$floorName," +
                    String.format(Locale.US, "%.4f,%.4f", p.normalizedX, p.normalizedY) +
                    ",${p.dbm},$quality,$hex,$netType,$dateStr"
            )
        }
        return sb.toString()
    }

    fun buildJsonContent(
        points: List<SignalPointEntity>,
        exportedAt: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val formatter = timestampFormatter.withZone(zoneId)
        val root = JSONObject()
        root.put("project", "Indoor Mobile Signal Map")
        root.put("exported_at", formatter.format(exportedAt))
        root.put("total_measurements", points.size)

        val arr = JSONArray()
        for (p in points) {
            val item = JSONObject().apply {
                put("id", p.id)
                put("floorId", p.floorId)
                put("floorName", floorName(p.floorId))
                put("normalizedX", p.normalizedX.toDouble())
                put("normalizedY", p.normalizedY.toDouble())
                put("dbm", p.dbm)
                put("quality", SignalColorMapper.getQualityLabel(p.dbm))
                put("colorHex", SignalColorMapper.toHexString(p.dbm))
                put("networkType", p.networkType)
                put("timestamp", p.timestamp)
                put("timestampFormatted", formatter.format(Instant.ofEpochMilli(p.timestamp)))
            }
            arr.put(item)
        }
        root.put("measurements", arr)

        return root.toString(2)
    }

    internal fun escapeCsv(value: String): String {
        val escaped = value.replace("\"", "\"\"").replace("\r", " ").replace("\n", " ")
        return "\"$escaped\""
    }

    private fun saveExportFile(
        context: Context,
        fileName: String,
        mimeType: String,
        content: String,
        count: Int
    ): ExportResult {
        val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
        val internalFile = File(exportDir, fileName)
        internalFile.writeText(content, Charsets.UTF_8)

        var savedDownloadName: String? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            var insertedUri: android.net.Uri? = null
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                insertedUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (insertedUri != null) {
                    val written = resolver.openOutputStream(insertedUri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                        true
                    } ?: false
                    if (written) {
                        savedDownloadName = "Downloads/$fileName"
                    } else {
                        resolver.delete(insertedUri, null, null)
                    }
                }
            } catch (_: Exception) {
                if (insertedUri != null) {
                    try {
                        resolver.delete(insertedUri, null, null)
                    } catch (_: Exception) {
                    }
                }
            }
        }

        return ExportResult(
            internalFilePath = internalFile.absolutePath,
            downloadsFileName = savedDownloadName,
            recordCount = count
        )
    }

    private fun floorName(floorId: Int): String = when (floorId) {
        0 -> "Ισόγειο (Ground Floor)"
        1 -> "1ος Όροφος (1st Floor)"
        2 -> "2ος Όροφος (2nd Floor)"
        else -> "Όροφος $floorId"
    }
}
