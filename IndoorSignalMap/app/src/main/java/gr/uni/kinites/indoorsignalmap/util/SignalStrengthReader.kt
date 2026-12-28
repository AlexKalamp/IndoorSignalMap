package gr.uni.kinites.indoorsignalmap.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.CellInfo
import android.telephony.CellInfoCdma
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoTdscdma
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrength
import android.telephony.CellSignalStrengthCdma
import android.telephony.CellSignalStrengthGsm
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.CellSignalStrengthTdscdma
import android.telephony.CellSignalStrengthWcdma
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class SignalReading(
    val dbm: Int,
    val networkType: String,
    val isLiveHardwareReading: Boolean
)

/**
 * Reads cellular signal strength (2G/3G/4G/5G) in dBm via TelephonyManager.
 * - Uses TelephonyCallback on Android 12+ (API 31+) and PhoneStateListener on API 26-30.
 * - Uses requestCellInfoUpdate() on Android 10+ (API 29+) for fresh per-tap readings.
 * - Holds applicationContext to avoid leaking Activity instances.
 */
class SignalStrengthReader(context: Context) {

    private val appContext: Context = context.applicationContext

    private val telephonyManager: TelephonyManager? =
        appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    @Volatile
    private var latestCallbackDbm: Int? = null

    @Volatile
    private var latestCallbackNetType: String? = null

    private var telephonyCallback: Any? = null

    @Suppress("DEPRECATION")
    private var legacyPhoneStateListener: PhoneStateListener? = null

    var onLiveSignalChanged: ((SignalReading) -> Unit)? = null

    fun hasFineLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasLocationPermission(): Boolean {
        val coarseLoc = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return hasFineLocationPermission() || coarseLoc
    }

    fun hasPhoneStatePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasPermissions(): Boolean = hasLocationPermission()

    /**
     * Starts real-time signal observation (TelephonyCallback on API 31+, PhoneStateListener on API 26-30).
     */
    @SuppressLint("MissingPermission")
    fun startListening() {
        if (!hasLocationPermission()) return
        val tm = telephonyManager ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (telephonyCallback == null) {
                try {
                    val callback = ModernSignalCallback()
                    tm.registerTelephonyCallback(ContextCompat.getMainExecutor(appContext), callback)
                    telephonyCallback = callback
                } catch (_: SecurityException) {
                } catch (_: Exception) {
                }
            }
        } else {
            @Suppress("DEPRECATION")
            if (legacyPhoneStateListener == null) {
                try {
                    val listener = object : PhoneStateListener() {
                        @Deprecated("Deprecated in Java")
                        override fun onSignalStrengthsChanged(signalStrength: SignalStrength?) {
                            if (signalStrength != null) {
                                handleSignalStrengthCallback(signalStrength)
                            }
                        }
                    }
                    tm.listen(listener, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS)
                    legacyPhoneStateListener = listener
                } catch (_: SecurityException) {
                } catch (_: Exception) {
                }
            }
        }
    }

    fun stopListening() {
        val tm = telephonyManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = telephonyCallback as? TelephonyCallback
            if (cb != null) {
                try {
                    tm.unregisterTelephonyCallback(cb)
                } catch (_: Exception) {
                }
            }
            telephonyCallback = null
        } else {
            @Suppress("DEPRECATION")
            val listener = legacyPhoneStateListener
            if (listener != null) {
                try {
                    tm.listen(listener, PhoneStateListener.LISTEN_NONE)
                } catch (_: Exception) {
                }
            }
            legacyPhoneStateListener = null
        }
    }

    private fun handleSignalStrengthCallback(signalStrength: SignalStrength) {
        val extracted = extractFromSignalStrength(signalStrength)
        if (extracted != null) {
            latestCallbackDbm = extracted.first
            latestCallbackNetType = extracted.second
            onLiveSignalChanged?.invoke(
                SignalReading(
                    dbm = extracted.first,
                    networkType = extracted.second,
                    isLiveHardwareReading = true
                )
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private inner class ModernSignalCallback : TelephonyCallback(),
        TelephonyCallback.SignalStrengthsListener {
        override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
            handleSignalStrengthCallback(signalStrength)
        }
    }

    /**
     * Requests a fresh modem cell-info update (API 29+) with a short timeout so measurements
     * do not repeat stale cached readings when moving between rooms.
     */
    @SuppressLint("MissingPermission")
    suspend fun readFreshSignal(timeoutMs: Long = 600L): SignalReading? {
        val tm = telephonyManager ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && hasFineLocationPermission()) {
            val fresh = withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine<SignalReading?> { cont ->
                    try {
                        tm.requestCellInfoUpdate(
                            ContextCompat.getMainExecutor(appContext),
                            object : TelephonyManager.CellInfoCallback() {
                                override fun onCellInfo(cellInfo: MutableList<CellInfo>) {
                                    val reading = extractBestFromCellInfos(cellInfo)
                                    if (reading != null) {
                                        latestCallbackDbm = reading.dbm
                                        latestCallbackNetType = reading.networkType
                                    }
                                    if (cont.isActive) cont.resume(reading)
                                }

                                override fun onError(errorCode: Int, detail: Throwable?) {
                                    if (cont.isActive) cont.resume(null)
                                }
                            }
                        )
                    } catch (_: SecurityException) {
                        if (cont.isActive) cont.resume(null)
                    } catch (_: Exception) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
            if (fresh != null) return fresh
        }
        return readCurrentSignal()
    }

    /**
     * Synchronously reads the best currently available cellular signal reading:
     * 1. telephonyManager.allCellInfo (requires ACCESS_FINE_LOCATION)
     * 2. telephonyManager.signalStrength (API 28+)
     * 3. Latest live callback value
     */
    @SuppressLint("MissingPermission")
    fun readCurrentSignal(): SignalReading? {
        val tm = telephonyManager ?: return null

        if (hasFineLocationPermission()) {
            try {
                val cellInfos: List<CellInfo>? = tm.allCellInfo
                if (!cellInfos.isNullOrEmpty()) {
                    val reading = extractBestFromCellInfos(cellInfos)
                    if (reading != null) return reading
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val ss = tm.signalStrength
                if (ss != null) {
                    val parsed = extractFromSignalStrength(ss)
                    if (parsed != null && isValidDbm(parsed.first)) {
                        return SignalReading(
                            dbm = parsed.first,
                            networkType = parsed.second,
                            isLiveHardwareReading = true
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }

        val cbDbm = latestCallbackDbm
        val cbNet = latestCallbackNetType
        if (cbDbm != null && cbNet != null && isValidDbm(cbDbm)) {
            return SignalReading(
                dbm = cbDbm,
                networkType = cbNet,
                isLiveHardwareReading = true
            )
        }

        return null
    }

    private fun extractBestFromCellInfos(cellInfos: List<CellInfo>): SignalReading? {
        val registered = cellInfos.filter { it.isRegistered }
        val candidates = if (registered.isNotEmpty()) registered else cellInfos
        for (cell in candidates) {
            val parsed = extractFromCellInfo(cell)
            if (parsed != null && isValidDbm(parsed.first)) {
                return SignalReading(
                    dbm = parsed.first,
                    networkType = parsed.second,
                    isLiveHardwareReading = true
                )
            }
        }
        return null
    }

    private fun extractFromCellInfo(cellInfo: CellInfo): Pair<Int, String>? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && cellInfo is CellInfoNr) {
            val dbm = cellInfo.cellSignalStrength.dbm
            if (isValidDbm(dbm)) return dbm to "5G NR"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && cellInfo is CellInfoTdscdma) {
            val dbm = cellInfo.cellSignalStrength.dbm
            if (isValidDbm(dbm)) return dbm to "3G TD-SCDMA"
        }
        return when (cellInfo) {
            is CellInfoLte -> {
                val dbm = cellInfo.cellSignalStrength.dbm
                if (isValidDbm(dbm)) dbm to "4G LTE" else null
            }
            is CellInfoWcdma -> {
                val dbm = cellInfo.cellSignalStrength.dbm
                if (isValidDbm(dbm)) dbm to "3G WCDMA" else null
            }
            is CellInfoGsm -> {
                val dbm = cellInfo.cellSignalStrength.dbm
                if (isValidDbm(dbm)) dbm to "2G GSM" else null
            }
            is CellInfoCdma -> {
                val dbm = cellInfo.cellSignalStrength.dbm
                if (isValidDbm(dbm)) dbm to "2G/3G CDMA" else null
            }
            else -> null
        }
    }

    private fun extractFromSignalStrength(signalStrength: SignalStrength): Pair<Int, String>? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val strengths: List<CellSignalStrength> = signalStrength.cellSignalStrengths
            for (css in strengths) {
                val dbm = css.dbm
                if (isValidDbm(dbm)) {
                    val type = when {
                        css is CellSignalStrengthNr -> "5G NR"
                        css is CellSignalStrengthLte -> "4G LTE"
                        css is CellSignalStrengthWcdma -> "3G UMTS"
                        css is CellSignalStrengthTdscdma -> "3G TD-SCDMA"
                        css is CellSignalStrengthGsm -> "2G GSM"
                        css is CellSignalStrengthCdma -> "2G/3G CDMA"
                        else -> resolveNetworkTypeLabel()
                    }
                    return dbm to type
                }
            }
        }
        @Suppress("DEPRECATION")
        val gsmAsu = signalStrength.gsmSignalStrength
        if (gsmAsu in 0..31) {
            val dbm = -113 + 2 * gsmAsu
            return dbm to resolveNetworkTypeLabel()
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun resolveNetworkTypeLabel(): String {
        val tm = telephonyManager ?: return "Cellular"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !hasPhoneStatePermission()) {
            return "4G/5G"
        }
        return try {
            val type = tm.dataNetworkType
            when (type) {
                TelephonyManager.NETWORK_TYPE_NR -> "5G NR"
                TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
                TelephonyManager.NETWORK_TYPE_HSPAP,
                TelephonyManager.NETWORK_TYPE_HSPA,
                TelephonyManager.NETWORK_TYPE_HSDPA,
                TelephonyManager.NETWORK_TYPE_HSUPA,
                TelephonyManager.NETWORK_TYPE_UMTS -> "3G UMTS"
                TelephonyManager.NETWORK_TYPE_EDGE,
                TelephonyManager.NETWORK_TYPE_GPRS,
                TelephonyManager.NETWORK_TYPE_GSM -> "2G GSM"
                else -> "4G/5G"
            }
        } catch (_: Exception) {
            "4G/5G"
        }
    }

    private fun isValidDbm(dbm: Int): Boolean {
        return dbm != CellInfo.UNAVAILABLE && dbm in -140..-30
    }
}
