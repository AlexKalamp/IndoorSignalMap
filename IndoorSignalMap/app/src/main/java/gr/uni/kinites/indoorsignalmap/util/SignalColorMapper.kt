package gr.uni.kinites.indoorsignalmap.util

import java.util.Locale

/**
 * Signal-strength color scale and linear interpolation aligned with the specification zones:
 *
 *  >= -60 dBm           -> Excellent           -> Green  #00FF00
 *  -80 dBm .. -61 dBm   -> Good                -> Lime   #99FF00
 *  -90 dBm .. -81 dBm   -> Fair                -> Yellow #FFFF00
 * -100 dBm .. -91 dBm   -> Poor                -> Orange #FF9900
 * -115 dBm .. -101 dBm  -> Very Poor / Marginal-> Red    #FF0000
 * < -115 dBm            -> No Signal           -> Gray   #444444
 *
 * Uses pure ARGB bit operations so it has zero Android runtime dependency and is JVM unit-testable.
 */
object SignalColorMapper {

    const val COLOR_EXCELLENT = 0xFF00FF00.toInt() // #00FF00
    const val COLOR_GOOD      = 0xFF99FF00.toInt() // #99FF00
    const val COLOR_FAIR      = 0xFFFFFF00.toInt() // #FFFF00
    const val COLOR_POOR      = 0xFFFF9900.toInt() // #FF9900
    const val COLOR_VERY_POOR = 0xFFFF0000.toInt() // #FF0000
    const val COLOR_NO_SIGNAL = 0xFF444444.toInt() // #444444

    /**
     * Default alpha value (~55% = 140 / 255).
     */
    const val DEFAULT_HEATMAP_ALPHA = 140

    fun getQualityLabel(dbm: Int): String {
        return when {
            dbm >= -60 -> "Εξαιρετικό (Excellent)"
            dbm in -80..-61 -> "Πολύ Καλό (Good)"
            dbm in -90..-81 -> "Μέτριο (Fair)"
            dbm in -100..-91 -> "Κακό (Poor)"
            dbm in -115..-101 -> "Πολύ Κακό / Οριακό"
            else -> "Καμία Σύνδεση (No Signal)"
        }
    }

    fun getDiscreteColor(dbm: Int, alpha: Int = 255): Int {
        val base = when {
            dbm >= -60 -> COLOR_EXCELLENT
            dbm in -80..-61 -> COLOR_GOOD
            dbm in -90..-81 -> COLOR_FAIR
            dbm in -100..-91 -> COLOR_POOR
            dbm in -115..-101 -> COLOR_VERY_POOR
            else -> COLOR_NO_SIGNAL
        }
        return applyAlpha(base, alpha.coerceIn(0, 255))
    }

    /**
     * Smoothly interpolates between zone midpoints so each zone's core matches its discrete color:
     *   >= -60  : #00FF00 (Green)
     *   -70     : #99FF00 (Lime)
     *   -85     : #FFFF00 (Yellow)
     *   -95     : #FF9900 (Orange)
     *   -105..-115 : #FF0000 (Red)
     *   <= -120 : #444444 (Gray)
     */
    fun getInterpolatedColor(dbm: Int, alpha: Int = DEFAULT_HEATMAP_ALPHA): Int {
        val clampedAlpha = alpha.coerceIn(0, 255)

        return when {
            dbm >= -60 -> applyAlpha(COLOR_EXCELLENT, clampedAlpha)
            dbm >= -70 -> {
                val t = (-60f - dbm) / 10f
                lerpColor(COLOR_EXCELLENT, COLOR_GOOD, t, clampedAlpha)
            }
            dbm >= -85 -> {
                val t = (-70f - dbm) / 15f
                lerpColor(COLOR_GOOD, COLOR_FAIR, t, clampedAlpha)
            }
            dbm >= -95 -> {
                val t = (-85f - dbm) / 10f
                lerpColor(COLOR_FAIR, COLOR_POOR, t, clampedAlpha)
            }
            dbm >= -105 -> {
                val t = (-95f - dbm) / 10f
                lerpColor(COLOR_POOR, COLOR_VERY_POOR, t, clampedAlpha)
            }
            dbm >= -115 -> applyAlpha(COLOR_VERY_POOR, clampedAlpha)
            else -> {
                val t = ((-115f - dbm.coerceAtLeast(-120)) / 5f).coerceIn(0f, 1f)
                lerpColor(COLOR_VERY_POOR, COLOR_NO_SIGNAL, t, clampedAlpha)
            }
        }
    }

    fun toHexString(dbm: Int, interpolated: Boolean = false): String {
        val c = if (interpolated) getInterpolatedColor(dbm, 255) else getDiscreteColor(dbm, 255)
        return toHexStringFromColor(c)
    }

    fun toHexStringFromColor(color: Int): String {
        return String.format(Locale.US, "#%02X%02X%02X", red(color), green(color), blue(color))
    }

    private fun lerpColor(startColor: Int, endColor: Int, fraction: Float, alpha: Int): Int {
        val f = fraction.coerceIn(0f, 1f)
        val r = (red(startColor) + (red(endColor) - red(startColor)) * f).toInt()
        val g = (green(startColor) + (green(endColor) - green(startColor)) * f).toInt()
        val b = (blue(startColor) + (blue(endColor) - blue(startColor)) * f).toInt()
        return argb(alpha, r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
    }

    private fun applyAlpha(color: Int, alpha: Int): Int {
        return argb(alpha, red(color), green(color), blue(color))
    }

    private fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int {
        return ((alpha and 0xFF) shl 24) or
            ((red and 0xFF) shl 16) or
            ((green and 0xFF) shl 8) or
            (blue and 0xFF)
    }

    private fun red(color: Int): Int = (color ushr 16) and 0xFF
    private fun green(color: Int): Int = (color ushr 8) and 0xFF
    private fun blue(color: Int): Int = color and 0xFF
}
