package gr.uni.kinites.indoorsignalmap.util

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import gr.uni.kinites.indoorsignalmap.data.SignalPointEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ExportResult(
    val internalFilePath: String,
    val downloadsFileName: String?,
    val recordCount: Int,
    val mimeType: String = "application/octet-stream"
)

/**
 * Exports recorded signal measurements to CSV, JSON, or rendered PNG heatmap reports, and creates
 * FileProvider-backed share intents for the Android Share Sheet.
 */
object SignalDataExporter {

    const val MIME_CSV = "text/csv"
    const val MIME_JSON = "application/json"
    const val MIME_PNG = "image/png"

    private val timestampFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun exportToCsv(context: Context, points: List<SignalPointEntity>): ExportResult {
        val content = buildCsvContent(points)
        val fileName = "indoor_signal_map_${System.currentTimeMillis()}.csv"
        return saveTextExportFile(context, fileName, MIME_CSV, content, points.size)
    }

    fun exportToJson(context: Context, points: List<SignalPointEntity>): ExportResult {
        val content = buildJsonContent(points)
        val fileName = "indoor_signal_map_${System.currentTimeMillis()}.json"
        return saveTextExportFile(context, fileName, MIME_JSON, content, points.size)
    }

    fun exportToPng(
        context: Context,
        reportBitmap: Bitmap,
        floorId: Int,
        sampleCount: Int
    ): ExportResult {
        val fileName = "indoor_signal_map_floor${floorId}_${System.currentTimeMillis()}.png"
        val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
        val internalFile = File(exportDir, fileName)
        FileOutputStream(internalFile).use { out ->
            reportBitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
        }

        var savedPictureName: String? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            var insertedUri: Uri? = null
            try {
                val relPath = "${Environment.DIRECTORY_PICTURES}/IndoorSignalMap"
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, MIME_PNG)
                    put(MediaStore.Images.Media.RELATIVE_PATH, relPath)
                }
                insertedUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (insertedUri != null) {
                    val written = resolver.openOutputStream(insertedUri)?.use { out ->
                        reportBitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
                    } ?: false
                    if (written) {
                        savedPictureName = "$relPath/$fileName"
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
            downloadsFileName = savedPictureName,
            recordCount = sampleCount,
            mimeType = MIME_PNG
        )
    }

    fun createShareIntent(
        context: Context,
        result: ExportResult,
        chooserTitle: String
    ): Intent {
        val file = File(result.internalFilePath)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = result.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, chooserTitle)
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

    private fun saveTextExportFile(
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
            var insertedUri: Uri? = null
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
            recordCount = count,
            mimeType = mimeType
        )
    }

    private fun floorName(floorId: Int): String = when (floorId) {
        0 -> "Ισόγειο (Ground Floor)"
        1 -> "1ος Όροφος (1st Floor)"
        2 -> "2ος Όροφος (2nd Floor)"
        else -> "Όροφος $floorId"
    }
}
