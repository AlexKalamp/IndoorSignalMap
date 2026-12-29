package gr.uni.kinites.indoorsignalmap

import android.Manifest
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import gr.uni.kinites.indoorsignalmap.data.SignalPointEntity
import gr.uni.kinites.indoorsignalmap.databinding.ActivityMainBinding
import gr.uni.kinites.indoorsignalmap.ui.HeatmapRenderMode
import gr.uni.kinites.indoorsignalmap.util.ExportResult
import gr.uni.kinites.indoorsignalmap.util.FloorAnalyticsSummary
import gr.uni.kinites.indoorsignalmap.util.SignalAverager
import gr.uni.kinites.indoorsignalmap.util.SignalColorMapper
import gr.uni.kinites.indoorsignalmap.util.SignalDataExporter
import gr.uni.kinites.indoorsignalmap.util.SignalReading
import gr.uni.kinites.indoorsignalmap.util.SignalStrengthReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()
    private lateinit var signalReader: SignalStrengthReader

    private var averagedSamplingJob: Job? = null
    private var samplingDialog: AlertDialog? = null

    private val pointTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

    private val indicatorDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setStroke(3, 0xFFFFFFFF.toInt())
    }

    private val analyticsDotDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
    }

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            signalReader.startListening()
            refreshSignalBanner()
        } else {
            Toast.makeText(
                this,
                getString(R.string.toast_permission_denied),
                Toast.LENGTH_LONG
            ).show()
            viewModel.setManualMode(true)
            refreshSignalBanner()
        }
    }

    private val pickFloorImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importCustomFloorPlan(uri) { result ->
                result.onSuccess {
                    Toast.makeText(
                        this,
                        getString(R.string.toast_floor_loaded),
                        Toast.LENGTH_SHORT
                    ).show()
                }.onFailure { err ->
                    Toast.makeText(
                        this,
                        getString(R.string.toast_floor_load_error, err.localizedMessage ?: "Unknown"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.viewSignalIndicator.background = indicatorDrawable
        binding.viewAnalyticsDot.background = analyticsDotDrawable

        signalReader = SignalStrengthReader(this)
        signalReader.onLiveSignalChanged = { reading ->
            if (!viewModel.isManualMode.value) {
                updateSignalBannerUI(reading)
            }
        }

        setupFloorSpinner()
        setupSimulatorControls()
        setupStyleControls()
        setupActionButtons()
        setupHeatmapInteractions()
        observeViewModel()

        requestCellularPermissionsIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        signalReader.startListening()
        refreshSignalBanner()
    }

    override fun onPause() {
        super.onPause()
        cancelAveragedSampling(showToast = false)
        signalReader.stopListening()
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.pointsForCurrentFloor.collect { points ->
                        binding.heatmapView.setPoints(points)
                        binding.tvFloorPointsCount.text =
                            getString(R.string.floor_points_count_format, points.size)
                    }
                }
                launch {
                    viewModel.floorAnalytics.collect { summary ->
                        updateFloorAnalyticsUI(summary)
                    }
                }
                launch {
                    viewModel.floorPlanBitmap.collect { bitmap ->
                        if (bitmap != null) {
                            binding.heatmapView.setFloorPlanBitmap(bitmap)
                        }
                    }
                }
                launch {
                    viewModel.renderMode.collect { mode ->
                        binding.heatmapView.renderMode = mode
                        binding.btnToggleMode.text = getString(
                            when (mode) {
                                HeatmapRenderMode.IDW -> R.string.btn_mode_idw
                                HeatmapRenderMode.RADIAL -> R.string.btn_mode_radial
                                HeatmapRenderMode.MARKERS -> R.string.btn_mode_markers
                            }
                        )
                        val heatmapEnabled = mode != HeatmapRenderMode.MARKERS
                        binding.seekBarRadius.isEnabled = heatmapEnabled
                        binding.seekBarOpacity.isEnabled = heatmapEnabled
                        binding.layoutStyleControls.alpha = if (heatmapEnabled) 1.0f else 0.45f
                    }
                }
                launch {
                    viewModel.radiusScale.collect { scale ->
                        binding.heatmapView.radiusScale = scale
                        val percent = (scale * 100f).roundToInt()
                        val targetProgress = (percent - 40).coerceIn(0, 180)
                        if (binding.seekBarRadius.progress != targetProgress) {
                            binding.seekBarRadius.progress = targetProgress
                        }
                        binding.tvRadiusValue.text = getString(R.string.percent_format, percent)
                    }
                }
                launch {
                    viewModel.opacityPercent.collect { percent ->
                        val alpha = ((percent / 100f) * 255f).roundToInt()
                        binding.heatmapView.heatmapAlpha = alpha
                        val targetProgress =
                            (percent - MainViewModel.MIN_OPACITY_PERCENT).coerceIn(0, 80)
                        if (binding.seekBarOpacity.progress != targetProgress) {
                            binding.seekBarOpacity.progress = targetProgress
                        }
                        binding.tvOpacityValue.text = getString(R.string.percent_format, percent)
                    }
                }
                launch {
                    viewModel.stylePanelExpanded.collect { expanded ->
                        binding.layoutStyleControls.visibility =
                            if (expanded) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    viewModel.isManualMode.collect { manual ->
                        if (binding.cbManualSignal.isChecked != manual) {
                            binding.cbManualSignal.isChecked = manual
                        }
                        refreshSignalBanner()
                    }
                }
                launch {
                    viewModel.simulatedProgress.collect { progress ->
                        if (binding.seekBarSimulatedDbm.progress != progress) {
                            binding.seekBarSimulatedDbm.progress = progress
                        }
                        binding.tvSimValue.text =
                            getString(R.string.sim_dbm_format, viewModel.getSimulatedDbm())
                        if (viewModel.isManualMode.value) {
                            refreshSignalBanner()
                        }
                    }
                }
            }
        }
    }

    private fun setupFloorSpinner() {
        val floors = listOf(
            getString(R.string.floor_ground),
            getString(R.string.floor_first),
            getString(R.string.floor_second)
        )
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, floors)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerFloor.adapter = adapter
        binding.spinnerFloor.setSelection(viewModel.currentFloorId.value, false)

        binding.spinnerFloor.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                viewModel.selectFloor(position)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun setupSimulatorControls() {
        binding.tvSimValue.text = getString(R.string.sim_dbm_format, viewModel.getSimulatedDbm())

        binding.seekBarSimulatedDbm.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                viewModel.setSimulatedProgress(progress)
                if (fromUser && !viewModel.isManualMode.value) {
                    viewModel.setManualMode(true)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        binding.cbManualSignal.setOnCheckedChangeListener { _, isChecked ->
            viewModel.setManualMode(isChecked)
        }
    }

    private fun setupStyleControls() {
        binding.btnStyleControls.setOnClickListener {
            viewModel.toggleStylePanel()
        }

        // Radius progress 0..180 maps to 40%..220% (0.4x .. 2.2x)
        binding.seekBarRadius.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    viewModel.setRadiusScale((40 + progress) / 100f)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // Opacity progress 0..80 maps to 15%..95%
        binding.seekBarOpacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    viewModel.setOpacityPercent(MainViewModel.MIN_OPACITY_PERCENT + progress)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun setupHeatmapInteractions() {
        binding.heatmapView.onFloorTapListener = { normX, normY ->
            recordMeasurementAt(normX, normY)
        }

        binding.heatmapView.onPointSelectedListener = { point ->
            showPointInspectionDialog(point)
        }

        binding.heatmapView.onFloorLongPressListener = { normX, normY ->
            startAveragedSamplingAt(normX, normY)
        }

        binding.heatmapView.onZoomChangedListener = { zoom ->
            binding.tvZoomBadge.text = getString(R.string.zoom_badge_format, zoom)
        }
    }

    private fun setupActionButtons() {
        binding.btnResetZoom.setOnClickListener {
            binding.heatmapView.resetZoomAndPan()
        }

        binding.btnPickFloorImage.setOnClickListener {
            showFloorImageOptionsDialog()
        }

        binding.btnDemoFill.setOnClickListener {
            viewModel.insertDemoPoints {
                Toast.makeText(
                    this,
                    getString(R.string.toast_demo_added),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        binding.btnUndo.setOnClickListener {
            viewModel.undoLastPoint()
        }

        binding.btnClearFloor.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.dialog_clear_title)
                .setMessage(R.string.dialog_clear_message)
                .setPositiveButton(R.string.dialog_clear_current) { _, _ ->
                    viewModel.clearCurrentFloor()
                }
                .setNeutralButton(R.string.dialog_clear_all) { _, _ ->
                    viewModel.clearAllFloors()
                }
                .setNegativeButton(R.string.dialog_cancel, null)
                .show()
        }

        binding.btnToggleMode.setOnClickListener {
            viewModel.cycleRenderMode()
        }

        binding.btnExport.setOnClickListener {
            showExportDialog()
        }

        binding.cardFloorAnalytics.setOnClickListener {
            val summary = viewModel.floorAnalytics.value
            if (!summary.isEmpty) {
                showFloorAnalyticsDialog(summary)
            }
        }
    }

    private fun updateFloorAnalyticsUI(summary: FloorAnalyticsSummary) {
        if (summary.isEmpty) {
            analyticsDotDrawable.setColor(0xFF94A3B8.toInt())
            binding.viewAnalyticsDot.invalidate()
            binding.tvAnalyticsSummary.text = getString(R.string.analytics_empty)
            binding.tvAnalyticsScore.visibility = View.GONE
            binding.layoutCoverageBar.visibility = View.GONE
            binding.tvAnalyticsBreakdown.visibility = View.GONE
            return
        }

        val avg = summary.avgDbm ?: return
        val max = summary.maxDbm ?: return
        val min = summary.minDbm ?: return

        analyticsDotDrawable.setColor(SignalColorMapper.getInterpolatedColor(avg, 255))
        binding.viewAnalyticsDot.invalidate()

        binding.tvAnalyticsSummary.text =
            getString(R.string.analytics_summary_format, avg, max, min)
        binding.tvAnalyticsScore.text =
            getString(R.string.analytics_score_format, summary.coverageScore)
        binding.tvAnalyticsScore.visibility = View.VISIBLE

        setBarWeight(binding.barStrong, summary.strongCount.toFloat())
        setBarWeight(binding.barFair, summary.fairCount.toFloat())
        setBarWeight(binding.barWeak, summary.weakCount.toFloat())
        setBarWeight(binding.barDead, summary.deadCount.toFloat())
        binding.layoutCoverageBar.visibility = View.VISIBLE

        binding.tvAnalyticsBreakdown.text = getString(
            R.string.analytics_breakdown_format,
            summary.strongPercent,
            summary.fairPercent,
            summary.weakPercent,
            summary.deadPercent
        )
        binding.tvAnalyticsBreakdown.visibility = View.VISIBLE
    }

    private fun setBarWeight(view: View, weight: Float) {
        val params = view.layoutParams as? LinearLayout.LayoutParams ?: return
        if (params.weight != weight) {
            params.weight = weight
            view.layoutParams = params
        }
    }

    private fun showFloorAnalyticsDialog(summary: FloorAnalyticsSummary) {
        val avg = summary.avgDbm ?: return
        val max = summary.maxDbm ?: return
        val min = summary.minDbm ?: return
        val avgQuality = SignalColorMapper.getQualityLabel(avg)

        val body = getString(
            R.string.dialog_analytics_body,
            summary.sampleCount,
            avg,
            avgQuality,
            max,
            min,
            summary.coverageScore,
            summary.strongCount,
            summary.strongPercent,
            summary.fairCount,
            summary.fairPercent,
            summary.weakCount,
            summary.weakPercent,
            summary.deadCount,
            summary.deadPercent
        )

        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_analytics_title)
            .setMessage(body)
            .setPositiveButton(R.string.dialog_ok, null)
            .show()
    }

    private fun recordMeasurementAt(normX: Float, normY: Float) {
        lifecycleScope.launch {
            val reading = resolveActiveSignalReading(requestFreshHardware = true)
            updateSignalBannerUI(reading)
            viewModel.recordMeasurement(normX, normY, reading.dbm, reading.networkType)
        }
    }

    private fun showPointInspectionDialog(point: SignalPointEntity) {
        val quality = SignalColorMapper.getQualityLabel(point.dbm)
        val xPct = (point.normalizedX * 100f).roundToInt()
        val yPct = (point.normalizedY * 100f).roundToInt()
        val formattedTime = pointTimeFormatter
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(point.timestamp))

        val details = getString(
            R.string.dialog_point_details,
            point.dbm,
            quality,
            point.networkType,
            xPct,
            yPct,
            formattedTime
        )

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_point_title, point.id))
            .setMessage(details)
            .setPositiveButton(R.string.dialog_point_remeasure) { _, _ ->
                lifecycleScope.launch {
                    val reading = resolveActiveSignalReading(requestFreshHardware = true)
                    updateSignalBannerUI(reading)
                    viewModel.updatePointReading(point.id, reading.dbm, reading.networkType)
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.toast_point_updated, reading.dbm),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(R.string.dialog_point_delete) { _, _ ->
                viewModel.deletePoint(point.id)
                Toast.makeText(
                    this,
                    getString(R.string.toast_point_deleted),
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNeutralButton(R.string.dialog_point_close, null)
            .setOnDismissListener {
                binding.heatmapView.selectedPointId = null
            }
            .show()
    }

    private fun startAveragedSamplingAt(normX: Float, normY: Float) {
        cancelAveragedSampling(showToast = false)
        binding.heatmapView.setSamplingTarget(normX, normY)

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.dialog_sampling_title)
            .setMessage(R.string.dialog_sampling_starting)
            .setCancelable(false)
            .setNegativeButton(R.string.dialog_cancel) { _, _ ->
                cancelAveragedSampling(showToast = true)
            }
            .create()
        samplingDialog = dialog
        dialog.show()

        averagedSamplingJob = lifecycleScope.launch {
            try {
                val samples = mutableListOf<SignalReading>()
                for (i in 1..AVERAGE_SAMPLE_COUNT) {
                    val reading = resolveActiveSignalReading(requestFreshHardware = true)
                    samples.add(reading)
                    updateSignalBannerUI(reading)
                    dialog.setMessage(
                        getString(
                            R.string.dialog_sampling_progress,
                            i,
                            AVERAGE_SAMPLE_COUNT,
                            reading.dbm,
                            reading.networkType
                        )
                    )
                    if (i < AVERAGE_SAMPLE_COUNT) {
                        delay(AVERAGE_SAMPLE_INTERVAL_MS)
                    }
                }

                val summary = SignalAverager.aggregate(samples)
                if (summary != null) {
                    updateSignalBannerUI(
                        SignalReading(
                            dbm = summary.averageDbm,
                            networkType = summary.networkType,
                            isLiveHardwareReading = summary.isLiveHardwareReading
                        )
                    )
                    viewModel.recordMeasurement(
                        normX = normX,
                        normY = normY,
                        dbm = summary.averageDbm,
                        networkType = summary.networkType
                    )
                    Toast.makeText(
                        this@MainActivity,
                        getString(
                            R.string.toast_sampling_complete,
                            summary.sampleCount,
                            summary.averageDbm,
                            summary.minDbm,
                            summary.maxDbm
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (_: CancellationException) {
                // Cancelled cleanly by user or lifecycle pause.
            } finally {
                binding.heatmapView.setSamplingTarget(null, null)
                samplingDialog?.dismiss()
                samplingDialog = null
                averagedSamplingJob = null
            }
        }
    }

    private fun cancelAveragedSampling(showToast: Boolean) {
        val wasActive = averagedSamplingJob?.isActive == true
        averagedSamplingJob?.cancel()
        averagedSamplingJob = null
        samplingDialog?.dismiss()
        samplingDialog = null
        binding.heatmapView.setSamplingTarget(null, null)
        if (showToast && wasActive) {
            Toast.makeText(this, getString(R.string.toast_sampling_cancelled), Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun resolveActiveSignalReading(requestFreshHardware: Boolean): SignalReading {
        if (viewModel.isManualMode.value) {
            return SignalReading(
                dbm = viewModel.getSimulatedDbm(),
                networkType = getString(R.string.signal_net_test),
                isLiveHardwareReading = false
            )
        }
        val hardwareReading = if (requestFreshHardware) {
            signalReader.readFreshSignal()
        } else {
            signalReader.readCurrentSignal()
        }
        if (hardwareReading != null) {
            return hardwareReading
        }
        return SignalReading(
            dbm = viewModel.getSimulatedDbm(),
            networkType = getString(R.string.signal_net_fallback),
            isLiveHardwareReading = false
        )
    }

    private fun refreshSignalBanner() {
        val reading = if (viewModel.isManualMode.value) {
            SignalReading(
                dbm = viewModel.getSimulatedDbm(),
                networkType = getString(R.string.signal_net_test),
                isLiveHardwareReading = false
            )
        } else {
            signalReader.readCurrentSignal() ?: SignalReading(
                dbm = viewModel.getSimulatedDbm(),
                networkType = getString(R.string.signal_net_fallback),
                isLiveHardwareReading = false
            )
        }
        updateSignalBannerUI(reading)
    }

    private fun updateSignalBannerUI(reading: SignalReading) {
        val quality = SignalColorMapper.getQualityLabel(reading.dbm)
        val indicatorColor = SignalColorMapper.getInterpolatedColor(reading.dbm, 255)
        val hex = SignalColorMapper.toHexStringFromColor(indicatorColor)

        indicatorDrawable.setColor(indicatorColor)
        binding.viewSignalIndicator.invalidate()

        binding.tvSignalDbm.text =
            getString(R.string.signal_dbm_format, reading.dbm, reading.networkType)
        val sourceText = getString(
            if (reading.isLiveHardwareReading) R.string.signal_source_live
            else R.string.signal_source_simulator
        )
        binding.tvSignalQuality.text =
            getString(R.string.signal_quality_format, quality, hex, sourceText)
    }

    private fun showFloorImageOptionsDialog() {
        val options = arrayOf(
            getString(R.string.dialog_floor_pick_gallery),
            getString(R.string.dialog_floor_reset_default)
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_floor_image_title)
            .setItems(options) { _, which ->
                if (which == 0) {
                    pickFloorImageLauncher.launch("image/*")
                } else {
                    viewModel.resetCurrentFloorPlanToDefault()
                }
            }
            .show()
    }

    private fun showExportDialog() {
        val options = arrayOf(
            getString(R.string.dialog_export_png),
            getString(R.string.dialog_export_csv),
            getString(R.string.dialog_export_json)
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_export_title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> performPngExport()
                    1 -> performDataExport(asCsv = true)
                    else -> performDataExport(asCsv = false)
                }
            }
            .show()
    }

    private fun performPngExport() {
        val overlaySnapshot = binding.heatmapView.captureOverlaySnapshot()
        val floorTitle = currentFloorTitle()
        viewModel.exportHeatmapPng(
            overlaySnapshot = overlaySnapshot,
            floorTitle = floorTitle,
            onError = { err ->
                Toast.makeText(
                    this,
                    getString(R.string.toast_export_error, err.localizedMessage ?: "Unknown"),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onSuccess = { result ->
                showExportSuccessDialog(formatLabel = "PNG", result = result)
            }
        )
    }

    private fun performDataExport(asCsv: Boolean) {
        viewModel.exportAllMeasurements(
            asCsv = asCsv,
            onEmpty = {
                Toast.makeText(
                    this,
                    getString(R.string.toast_no_points_export),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onSuccess = { result ->
                showExportSuccessDialog(
                    formatLabel = if (asCsv) "CSV" else "JSON",
                    result = result
                )
            }
        )
    }

    private fun showExportSuccessDialog(formatLabel: String, result: ExportResult) {
        val msg = buildString {
            if (result.mimeType == SignalDataExporter.MIME_PNG) {
                appendLine(getString(R.string.dialog_export_png_success_desc, result.recordCount))
            } else {
                appendLine(getString(R.string.dialog_export_success_count, result.recordCount))
            }
            appendLine()
            appendLine(getString(R.string.dialog_export_internal_label))
            appendLine(result.internalFilePath)
            if (result.downloadsFileName != null) {
                appendLine()
                appendLine(getString(R.string.dialog_export_public_label))
                appendLine(result.downloadsFileName)
            }
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_export_success_title, formatLabel))
            .setMessage(msg)
            .setPositiveButton(R.string.dialog_export_share) { _, _ ->
                shareExportResult(result)
            }
            .setNegativeButton(R.string.dialog_ok, null)
            .show()
    }

    private fun shareExportResult(result: ExportResult) {
        try {
            val intent = SignalDataExporter.createShareIntent(
                context = this,
                result = result,
                chooserTitle = getString(R.string.share_chooser_title)
            )
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(
                this,
                getString(R.string.toast_share_error, e.localizedMessage ?: "Unknown"),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun currentFloorTitle(): String = when (viewModel.currentFloorId.value) {
        0 -> getString(R.string.floor_ground)
        1 -> getString(R.string.floor_first)
        2 -> getString(R.string.floor_second)
        else -> getString(R.string.floor_ground)
    }

    private fun requestCellularPermissionsIfNeeded() {
        if (signalReader.hasPermissions()) {
            signalReader.startListening()
            refreshSignalBanner()
            return
        }
        permissionsLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.READ_PHONE_STATE
            )
        )
    }

    companion object {
        private const val AVERAGE_SAMPLE_COUNT = 6
        private const val AVERAGE_SAMPLE_INTERVAL_MS = 500L
    }
}
