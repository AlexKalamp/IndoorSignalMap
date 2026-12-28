package gr.uni.kinites.indoorsignalmap.util

import kotlin.math.roundToInt

data class AveragedSignalSummary(
    val averageDbm: Int,
    val minDbm: Int,
    val maxDbm: Int,
    val sampleCount: Int,
    val networkType: String,
    val isLiveHardwareReading: Boolean
)

/**
 * Aggregates multiple consecutive RF readings collected during long-press averaged sampling.
 */
object SignalAverager {

    fun aggregate(samples: List<SignalReading>): AveragedSignalSummary? {
        if (samples.isEmpty()) return null

        val avgDbm = samples.map { it.dbm }.average().roundToInt()
        val minDbm = samples.minOf { it.dbm }
        val maxDbm = samples.maxOf { it.dbm }
        val isLive = samples.any { it.isLiveHardwareReading }

        // Pick the most frequent network type (ties broken by most recent sample).
        val counts = LinkedHashMap<String, Int>()
        for (sample in samples) {
            counts[sample.networkType] = (counts[sample.networkType] ?: 0) + 1
        }
        var dominantType = samples.last().networkType
        var bestCount = -1
        for ((type, count) in counts) {
            if (count >= bestCount) {
                bestCount = count
                dominantType = type
            }
        }

        val labeledType = if (samples.size > 1) {
            "$dominantType (avg ${samples.size}x)"
        } else {
            dominantType
        }

        return AveragedSignalSummary(
            averageDbm = avgDbm,
            minDbm = minDbm,
            maxDbm = maxDbm,
            sampleCount = samples.size,
            networkType = labeledType,
            isLiveHardwareReading = isLive
        )
    }
}
