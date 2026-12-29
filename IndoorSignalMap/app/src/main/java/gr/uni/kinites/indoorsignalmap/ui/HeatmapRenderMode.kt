package gr.uni.kinites.indoorsignalmap.ui

enum class HeatmapRenderMode {
    IDW,
    RADIAL,
    MARKERS;

    fun next(): HeatmapRenderMode = when (this) {
        IDW -> RADIAL
        RADIAL -> MARKERS
        MARKERS -> IDW
    }
}
