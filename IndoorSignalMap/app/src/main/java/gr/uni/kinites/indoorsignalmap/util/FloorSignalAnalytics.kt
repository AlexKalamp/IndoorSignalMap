package gr.uni.kinites.indoorsignalmap.util

import gr.uni.kinites.indoorsignalmap.data.SignalPointEntity
import kotlin.math.roundToInt

data class FloorAnalyticsSummary(
    val sampleCount: Int,
    val avgDbm: Int?,
    val minDbm: Int?,
    val maxDbm: Int?,
    val strongCount: Int,
    val fairCount: Int,
    val weakCount: Int,
    val deadCount: Int,
    val strongPercent: Int,
    val fairPercent: Int,
    val weakPercent: Int,
    val deadPercent: Int,
    val coverageScore: Int
) {
    val isEmpty: Boolean get() = sampleCount == 0
}

/**
 * Pure-Kotlin signal analytics calculator for a floor's recorded measurements.
 *
 * Buckets follow the app's dBm scale:
 *  - Strong : >= -80 dBm (Excellent + Good)
 *  - Fair   : -90..-81 dBm
 *  - Weak   : -115..-91 dBm (Poor + Marginal)
 *  - Dead   : < -115 dBm (No Signal)
 */
object FloorSignalAnalytics {

    private const val SCORE_MIN_DBM = -120f
    private const val SCORE_MAX_DBM = -50f

    fun compute(points: List<SignalPointEntity>): FloorAnalyticsSummary {
        if (points.isEmpty()) {
            return FloorAnalyticsSummary(
                sampleCount = 0,
                avgDbm = null,
                minDbm = null,
                maxDbm = null,
                strongCount = 0,
                fairCount = 0,
                weakCount = 0,
                deadCount = 0,
                strongPercent = 0,
                fairPercent = 0,
                weakPercent = 0,
                deadPercent = 0,
                coverageScore = 0
            )
        }

        var sumDbm = 0L
        var minDbm = Int.MAX_VALUE
        var maxDbm = Int.MIN_VALUE
        var strong = 0
        var fair = 0
        var weak = 0
        var dead = 0
        var scoreSum = 0f

        for (pt in points) {
            val dbm = pt.dbm
            sumDbm += dbm
            if (dbm < minDbm) minDbm = dbm
            if (dbm > maxDbm) maxDbm = dbm

            when {
                dbm >= -80 -> strong++
                dbm >= -90 -> fair++
                dbm >= -115 -> weak++
                else -> dead++
            }

            val normalized = ((dbm - SCORE_MIN_DBM) / (SCORE_MAX_DBM - SCORE_MIN_DBM))
                .coerceIn(0f, 1f)
            scoreSum += normalized * 100f
        }

        val count = points.size
        val avgDbm = (sumDbm.toDouble() / count.toDouble()).roundToInt()
        val coverageScore = (scoreSum / count.toFloat()).roundToInt().coerceIn(0, 100)

        return FloorAnalyticsSummary(
            sampleCount = count,
            avgDbm = avgDbm,
            minDbm = minDbm,
            maxDbm = maxDbm,
            strongCount = strong,
            fairCount = fair,
            weakCount = weak,
            deadCount = dead,
            strongPercent = percent(strong, count),
            fairPercent = percent(fair, count),
            weakPercent = percent(weak, count),
            deadPercent = percent(dead, count),
            coverageScore = coverageScore
        )
    }

    private fun percent(part: Int, total: Int): Int {
        if (total <= 0) return 0
        return ((part * 100f) / total.toFloat()).roundToInt().coerceIn(0, 100)
    }
}
