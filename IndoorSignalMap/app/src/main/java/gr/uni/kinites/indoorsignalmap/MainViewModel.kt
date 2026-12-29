package gr.uni.kinites.indoorsignalmap

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gr.uni.kinites.indoorsignalmap.data.AppDatabase
import gr.uni.kinites.indoorsignalmap.data.SignalPointEntity
import gr.uni.kinites.indoorsignalmap.ui.HeatmapFloorPlanView
import gr.uni.kinites.indoorsignalmap.ui.HeatmapRenderMode
import gr.uni.kinites.indoorsignalmap.util.DefaultFloorPlanGenerator
import gr.uni.kinites.indoorsignalmap.util.ExportResult
import gr.uni.kinites.indoorsignalmap.util.FloorAnalyticsSummary
import gr.uni.kinites.indoorsignalmap.util.FloorPlanBitmapLoader
import gr.uni.kinites.indoorsignalmap.util.FloorSignalAnalytics
import gr.uni.kinites.indoorsignalmap.util.HeatmapSnapshotRenderer
import gr.uni.kinites.indoorsignalmap.util.SignalDataExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val dao = AppDatabase.getInstance(application).signalPointDao()
    private val customFloorBitmaps = ConcurrentHashMap<Int, Bitmap>()
    private val defaultFloorBitmaps = ConcurrentHashMap<Int, Bitmap>()

    private val _currentFloorId = MutableStateFlow(0)
    val currentFloorId: StateFlow<Int> = _currentFloorId.asStateFlow()

    private val _floorPlanBitmap = MutableStateFlow<Bitmap?>(null)
    val floorPlanBitmap: StateFlow<Bitmap?> = _floorPlanBitmap.asStateFlow()

    private val _renderMode = MutableStateFlow(HeatmapRenderMode.IDW)
    val renderMode: StateFlow<HeatmapRenderMode> = _renderMode.asStateFlow()

    // Radius scale 0.4f..2.2f (displayed as 40%..220%, default 100%)
    private val _radiusScale = MutableStateFlow(HeatmapFloorPlanView.DEFAULT_RADIUS_SCALE)
    val radiusScale: StateFlow<Float> = _radiusScale.asStateFlow()

    // Opacity percent 15..95 (default 55% -> alpha 140)
    private val _opacityPercent = MutableStateFlow(DEFAULT_OPACITY_PERCENT)
    val opacityPercent: StateFlow<Int> = _opacityPercent.asStateFlow()

    private val _stylePanelExpanded = MutableStateFlow(false)
    val stylePanelExpanded: StateFlow<Boolean> = _stylePanelExpanded.asStateFlow()

    private val _isManualMode = MutableStateFlow(false)
    val isManualMode: StateFlow<Boolean> = _isManualMode.asStateFlow()

    // SeekBar progress 0..85 maps to -125..-40 dBm (default 50 -> -75 dBm)
    private val _simulatedProgress = MutableStateFlow(50)
    val simulatedProgress: StateFlow<Int> = _simulatedProgress.asStateFlow()

    val pointsForCurrentFloor: StateFlow<List<SignalPointEntity>> = _currentFloorId
        .flatMapLatest { floorId -> dao.getPointsForFloor(floorId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val floorAnalytics: StateFlow<FloorAnalyticsSummary> = pointsForCurrentFloor
        .map { points -> FloorSignalAnalytics.compute(points) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            FloorSignalAnalytics.compute(emptyList())
        )

    init {
        loadFloorPlan(0)
    }

    fun getSimulatedDbm(): Int = -125 + _simulatedProgress.value

    fun selectFloor(floorId: Int) {
        if (_currentFloorId.value == floorId) return
        _currentFloorId.value = floorId
        loadFloorPlan(floorId)
    }

    fun cycleRenderMode(): HeatmapRenderMode {
        val next = _renderMode.value.next()
        _renderMode.value = next
        return next
    }

    fun setRadiusScale(scale: Float) {
        _radiusScale.value = scale.coerceIn(
            HeatmapFloorPlanView.MIN_RADIUS_SCALE,
            HeatmapFloorPlanView.MAX_RADIUS_SCALE
        )
    }

    fun setOpacityPercent(percent: Int) {
        _opacityPercent.value = percent.coerceIn(MIN_OPACITY_PERCENT, MAX_OPACITY_PERCENT)
    }

    fun toggleStylePanel() {
        _stylePanelExpanded.value = !_stylePanelExpanded.value
    }

    fun resetVisualStyle() {
        _radiusScale.value = HeatmapFloorPlanView.DEFAULT_RADIUS_SCALE
        _opacityPercent.value = DEFAULT_OPACITY_PERCENT
    }

    fun setManualMode(enabled: Boolean) {
        _isManualMode.value = enabled
    }

    fun setSimulatedProgress(progress: Int) {
        _simulatedProgress.value = progress.coerceIn(0, 85)
    }

    fun recordMeasurement(normX: Float, normY: Float, dbm: Int, networkType: String) {
        val floorId = _currentFloorId.value
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertPoint(
                SignalPointEntity(
                    floorId = floorId,
                    normalizedX = normX,
                    normalizedY = normY,
                    dbm = dbm,
                    networkType = networkType
                )
            )
        }
    }

    fun undoLastPoint() {
        val floorId = _currentFloorId.value
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteLastPointForFloor(floorId)
        }
    }

    fun deletePoint(pointId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.deletePointById(pointId)
        }
    }

    fun updatePointReading(pointId: Long, dbm: Int, networkType: String) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.updatePointReading(
                pointId = pointId,
                dbm = dbm,
                networkType = networkType,
                timestamp = System.currentTimeMillis()
            )
        }
    }

    fun clearCurrentFloor() {
        val floorId = _currentFloorId.value
        viewModelScope.launch(Dispatchers.IO) {
            dao.clearFloor(floorId)
        }
    }

    fun clearAllFloors() {
        viewModelScope.launch(Dispatchers.IO) {
            dao.clearAll()
        }
    }

    fun insertDemoPoints(onComplete: () -> Unit) {
        val floorId = _currentFloorId.value
        val baseTime = System.currentTimeMillis()
        val samples = listOf(
            Triple(0.20f, 0.25f, -48),
            Triple(0.32f, 0.28f, -56),
            Triple(0.55f, 0.26f, -66),
            Triple(0.25f, 0.52f, -74),
            Triple(0.50f, 0.52f, -84),
            Triple(0.72f, 0.52f, -89),
            Triple(0.24f, 0.76f, -95),
            Triple(0.56f, 0.76f, -106),
            Triple(0.83f, 0.76f, -118)
        ).mapIndexed { index, (nx, ny, dbm) ->
            SignalPointEntity(
                floorId = floorId,
                normalizedX = nx,
                normalizedY = ny,
                dbm = dbm,
                networkType = "4G LTE / 5G",
                timestamp = baseTime + index
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            dao.insertPoints(samples)
            withContext(Dispatchers.Main) {
                onComplete()
            }
        }
    }

    fun loadFloorPlan(floorId: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val bitmap = resolveFloorPlanBitmap(floorId)
            if (_currentFloorId.value == floorId) {
                _floorPlanBitmap.value = bitmap
            }
        }
    }

    fun importCustomFloorPlan(
        uri: Uri,
        onResult: (Result<Unit>) -> Unit
    ) {
        val floorId = _currentFloorId.value
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val app = getApplication<Application>()
                val bitmap = FloorPlanBitmapLoader.decodeSampledFromUri(app, uri)
                    ?: throw IllegalStateException("Unsupported or unreadable image")
                FloorPlanBitmapLoader.saveFloorPlanBitmap(app.filesDir, floorId, bitmap)
                customFloorBitmaps[floorId] = bitmap
                if (_currentFloorId.value == floorId) {
                    _floorPlanBitmap.value = bitmap
                }
            }
            withContext(Dispatchers.Main) {
                onResult(result)
            }
        }
    }

    fun resetCurrentFloorPlanToDefault() {
        val floorId = _currentFloorId.value
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            customFloorBitmaps.remove(floorId)
            FloorPlanBitmapLoader.floorPlanFile(app.filesDir, floorId).delete()
            val defaultBmp = getOrCreateDefaultBitmap(floorId)
            if (_currentFloorId.value == floorId) {
                _floorPlanBitmap.value = defaultBmp
            }
        }
    }

    fun exportAllMeasurements(
        asCsv: Boolean,
        onEmpty: () -> Unit,
        onSuccess: (ExportResult) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val allPoints = dao.getAllPoints()
            if (allPoints.isEmpty()) {
                withContext(Dispatchers.Main) { onEmpty() }
                return@launch
            }
            val app = getApplication<Application>()
            val result = if (asCsv) {
                SignalDataExporter.exportToCsv(app, allPoints)
            } else {
                SignalDataExporter.exportToJson(app, allPoints)
            }
            withContext(Dispatchers.Main) {
                onSuccess(result)
            }
        }
    }

    fun exportHeatmapPng(
        overlaySnapshot: Bitmap?,
        floorTitle: String,
        onError: (Throwable) -> Unit,
        onSuccess: (ExportResult) -> Unit
    ) {
        val floorId = _currentFloorId.value
        val floorBmp = _floorPlanBitmap.value
        val mode = _renderMode.value
        val analytics = floorAnalytics.value

        if (floorBmp == null || floorBmp.isRecycled) {
            overlaySnapshot?.recycle()
            onError(IllegalStateException("Floor plan is not loaded yet"))
            return
        }

        viewModelScope.launch(Dispatchers.Default) {
            var reportBitmap: Bitmap? = null
            try {
                reportBitmap = HeatmapSnapshotRenderer.composeReportBitmap(
                    floorBitmap = floorBmp,
                    overlayBitmap = overlaySnapshot,
                    floorTitle = floorTitle,
                    renderMode = mode,
                    analytics = analytics
                )
                val result = withContext(Dispatchers.IO) {
                    SignalDataExporter.exportToPng(
                        context = getApplication(),
                        reportBitmap = reportBitmap,
                        floorId = floorId,
                        sampleCount = analytics.sampleCount
                    )
                }
                withContext(Dispatchers.Main) {
                    onSuccess(result)
                }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) {
                    onError(e)
                }
            } finally {
                reportBitmap?.recycle()
                overlaySnapshot?.recycle()
            }
        }
    }

    private fun resolveFloorPlanBitmap(floorId: Int): Bitmap {
        customFloorBitmaps[floorId]?.takeIf { !it.isRecycled }?.let { return it }

        val savedFile = FloorPlanBitmapLoader.floorPlanFile(
            getApplication<Application>().filesDir,
            floorId
        )
        if (savedFile.exists()) {
            val decoded = FloorPlanBitmapLoader.decodeSampledFromFile(savedFile)
            if (decoded != null) {
                customFloorBitmaps[floorId] = decoded
                return decoded
            }
        }

        return getOrCreateDefaultBitmap(floorId)
    }

    private fun getOrCreateDefaultBitmap(floorId: Int): Bitmap {
        defaultFloorBitmaps[floorId]?.takeIf { !it.isRecycled }?.let { return it }
        return DefaultFloorPlanGenerator.createFloorPlanBitmap(floorId).also {
            defaultFloorBitmaps[floorId] = it
        }
    }

    override fun onCleared() {
        super.onCleared()
        customFloorBitmaps.clear()
        defaultFloorBitmaps.clear()
    }

    companion object {
        const val MIN_OPACITY_PERCENT = 15
        const val MAX_OPACITY_PERCENT = 95
        const val DEFAULT_OPACITY_PERCENT = 55
    }
}
