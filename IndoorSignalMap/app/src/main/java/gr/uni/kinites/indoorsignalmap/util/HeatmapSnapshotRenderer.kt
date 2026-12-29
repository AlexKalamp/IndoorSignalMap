package gr.uni.kinites.indoorsignalmap.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import gr.uni.kinites.indoorsignalmap.ui.HeatmapRenderMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

/**
 * Composes a self-contained shareable PNG report combining the floor plan, rendered heatmap
 * overlay, header metadata, color scale legend, and floor analytics summary.
 */
object HeatmapSnapshotRenderer {

    private val headerDateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

    fun composeReportBitmap(
        floorBitmap: Bitmap,
        overlayBitmap: Bitmap?,
        floorTitle: String,
        renderMode: HeatmapRenderMode,
        analytics: FloorAnalyticsSummary
    ): Bitmap {
        val mapW = floorBitmap.width
        val mapH = floorBitmap.height
        val scale = (max(mapW, mapH) / 1200f).coerceIn(0.6f, 2.0f)

        val pad = (24f * scale).toInt()
        val headerH = (96f * scale).toInt()
        val footerH = (118f * scale).toInt()

        val totalW = mapW + pad * 2
        val totalH = headerH + mapH + footerH + pad * 2

        val output = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.parseColor("#F8FAFC"))

        // 1. Header Banner
        val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, 0f, totalW.toFloat(), headerH.toFloat(), headerBgPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 30f * scale
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 19f * scale
        }

        canvas.drawText(
            "Indoor Signal Map — $floorTitle",
            pad.toFloat(),
            42f * scale,
            titlePaint
        )

        val modeName = when (renderMode) {
            HeatmapRenderMode.IDW -> "IDW Heatmap"
            HeatmapRenderMode.RADIAL -> "Radial Heatmap"
            HeatmapRenderMode.MARKERS -> "Markers Only"
        }
        val exportedAt = headerDateFormatter
            .withZone(ZoneId.systemDefault())
            .format(Instant.now())
        val statsText = if (analytics.isEmpty) {
            "0 samples"
        } else {
            "Avg ${analytics.avgDbm} dBm • Max ${analytics.maxDbm} • Min ${analytics.minDbm} • Score ${analytics.coverageScore}%"
        }
        canvas.drawText(
            "$modeName  |  $statsText  |  $exportedAt",
            pad.toFloat(),
            76f * scale,
            subtitlePaint
        )

        // 2. Floor Plan + Rendered Heatmap Overlay
        val mapTop = (headerH + pad).toFloat()
        val mapLeft = pad.toFloat()
        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(floorBitmap, mapLeft, mapTop, bitmapPaint)
        if (overlayBitmap != null && !overlayBitmap.isRecycled) {
            val dest = RectF(mapLeft, mapTop, mapLeft + mapW, mapTop + mapH)
            canvas.drawBitmap(overlayBitmap, null, dest, bitmapPaint)
        }

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 3f * scale
        }
        canvas.drawRect(mapLeft, mapTop, mapLeft + mapW, mapTop + mapH, borderPaint)

        // 3. Footer Color Legend & Coverage Breakdown
        val footerTop = mapTop + mapH + pad * 0.7f
        val legendH = 44f * scale
        val legendEntries = listOf(
            Triple(SignalColorMapper.COLOR_EXCELLENT, "-60..-40 Excellent", Color.BLACK),
            Triple(SignalColorMapper.COLOR_GOOD, "-80..-61 Good", Color.BLACK),
            Triple(SignalColorMapper.COLOR_FAIR, "-90..-81 Fair", Color.BLACK),
            Triple(SignalColorMapper.COLOR_POOR, "-100..-91 Poor", Color.BLACK),
            Triple(SignalColorMapper.COLOR_VERY_POOR, "-115..-101 Marginal", Color.WHITE),
            Triple(SignalColorMapper.COLOR_NO_SIGNAL, "<-115 No Signal", Color.WHITE)
        )
        val cellW = mapW.toFloat() / legendEntries.size
        val cellBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val cellTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 15f * scale
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        for ((index, entry) in legendEntries.withIndex()) {
            val left = mapLeft + index * cellW
            val right = left + cellW
            cellBgPaint.color = entry.first
            canvas.drawRect(left, footerTop, right, footerTop + legendH, cellBgPaint)
            cellTextPaint.color = entry.third
            canvas.drawText(
                entry.second,
                (left + right) / 2f,
                footerTop + legendH * 0.65f,
                cellTextPaint
            )
        }

        val footerInfoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            textSize = 18f * scale
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val breakdownLine = if (analytics.isEmpty) {
            "No measurements recorded on this floor."
        } else {
            "Samples: ${analytics.sampleCount}  •  " +
                "Strong: ${analytics.strongPercent}% (${analytics.strongCount})  •  " +
                "Fair: ${analytics.fairPercent}% (${analytics.fairCount})  •  " +
                "Weak: ${analytics.weakPercent}% (${analytics.weakCount})  •  " +
                "Dead: ${analytics.deadPercent}% (${analytics.deadCount})"
        }
        canvas.drawText(
            breakdownLine,
            mapLeft,
            footerTop + legendH + 34f * scale,
            footerInfoPaint
        )

        return output
    }
}
