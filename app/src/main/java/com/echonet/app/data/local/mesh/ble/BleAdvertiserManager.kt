package com.echonet.app.data.local.mesh.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages real Android Bluetooth LE advertising for node discovery and capability beaconing.
 *
 * Enforces:
 * - Primary advertisement frame under 31 bytes (17 bytes total) by excluding device name
 * - Scan response contains device name
 * - Multi-mode AdvertiseSettings with battery throttle (<15% -> low power)
 * - Research event logging and error recovery
 */
@Singleton
class BleAdvertiserManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val researchLogDao: ResearchLogDao
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val _isAdvertising = MutableStateFlow(false)
    val isAdvertising: StateFlow<Boolean> = _isAdvertising.asStateFlow()

    private val _advertisingError = MutableStateFlow<String?>(null)
    val advertisingError: StateFlow<String?> = _advertisingError.asStateFlow()

    private var advertiseCallback: AdvertiseCallback? = null

    val isSupported: Boolean
        get() = bluetoothAdapter != null &&
                bluetoothAdapter.isEnabled &&
                bluetoothAdapter.isMultipleAdvertisementSupported

    fun hasAdvertisePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.BLUETOOTH_ADVERTISE
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.BLUETOOTH_ADMIN
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    @SuppressLint("MissingPermission")
    fun startAdvertising(
        shortId: String,
        nodeName: String,
        capabilities: BleCapabilities,
        isCrisisMode: Boolean = false,
        batteryPercent: Int? = null
    ): Boolean {
        if (!hasAdvertisePermission()) {
            _advertisingError.value = "PERMISSION_DENIED"
            return false
        }
        if (!isSupported) {
            _advertisingError.value = "ADVERTISING_UNSUPPORTED"
            return false
        }

        stopAdvertising()

        val advertiser = bluetoothAdapter?.bluetoothLeAdvertiser
        if (advertiser == null) {
            _advertisingError.value = "ADVERTISER_NULL"
            return false
        }

        val isBatteryThrottled = (batteryPercent != null && batteryPercent < 15) || capabilities.batterySaver
        val effectiveCapabilities = if (isBatteryThrottled && !capabilities.batterySaver) {
            capabilities.copy(batterySaver = true)
        } else {
            capabilities
        }

        val payload = BleBeaconPayload(
            shortId = shortId,
            capabilities = effectiveCapabilities
        )

        val settings = buildAdvertiseSettings(isCrisisMode, isBatteryThrottled)
        val advertiseData = buildAdvertiseData(payload)
        val scanResponse = buildScanResponse(nodeName)

        val callback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                _isAdvertising.value = true
                _advertisingError.value = null
                scope.launch {
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "BLE_ADVERTISING_STARTED",
                            details = "BLE beacon advertising active for shortId=$shortId crisis=$isCrisisMode throttled=$isBatteryThrottled"
                        )
                    )
                }
            }

            override fun onStartFailure(errorCode: Int) {
                _isAdvertising.value = false
                val errorMsg = mapAdvertiseError(errorCode)
                _advertisingError.value = errorMsg
                scope.launch {
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "BLE_ADVERTISING_FAILED",
                            details = "startAdvertising failed with error=$errorMsg ($errorCode)"
                        )
                    )
                }
            }
        }

        advertiseCallback = callback
        try {
            advertiser.startAdvertising(settings, advertiseData, scanResponse, callback)
            return true
        } catch (e: Exception) {
            _isAdvertising.value = false
            _advertisingError.value = e.message ?: "START_ADVERTISING_EXCEPTION"
            return false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopAdvertising() {
        if (advertiseCallback != null && hasAdvertisePermission()) {
            try {
                bluetoothAdapter?.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback)
            } catch (_: Exception) {
            }
            advertiseCallback = null
        }
        _isAdvertising.value = false
    }

    companion object {
        fun buildAdvertiseSettings(isCrisisMode: Boolean, isBatterySaver: Boolean): AdvertiseSettings {
            val mode = when {
                isBatterySaver -> AdvertiseSettings.ADVERTISE_MODE_LOW_POWER
                isCrisisMode -> AdvertiseSettings.ADVERTISE_MODE_BALANCED
                else -> AdvertiseSettings.ADVERTISE_MODE_LOW_POWER
            }
            val txPower = if (isCrisisMode && !isBatterySaver) {
                AdvertiseSettings.ADVERTISE_TX_POWER_HIGH
            } else {
                AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM
            }

            return AdvertiseSettings.Builder()
                .setAdvertiseMode(mode)
                .setTxPowerLevel(txPower)
                .setConnectable(false)
                .setTimeout(0)
                .build()
        }

        fun buildAdvertiseData(payload: BleBeaconPayload): AdvertiseData {
            return AdvertiseData.Builder()
                .setIncludeDeviceName(false) // Placed in Scan Response to prevent 31-byte overflow
                .setIncludeTxPowerLevel(false)
                .addServiceUuid(BleBeaconPayload.ECHO_NET_PARCEL_UUID)
                .addServiceData(BleBeaconPayload.ECHO_NET_PARCEL_UUID, payload.toByteArray())
                .build()
        }

        fun buildScanResponse(nodeName: String): AdvertiseData {
            return AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .addManufacturerData(
                    BleBeaconPayload.ECHO_NET_MANUFACTURER_ID,
                    BleBeaconPayload.encodeScanResponseName(nodeName)
                )
                .build()
        }

        fun mapAdvertiseError(errorCode: Int): String {
            return when (errorCode) {
                AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED -> "ALREADY_STARTED"
                AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE -> "DATA_TOO_LARGE"
                AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "FEATURE_UNSUPPORTED"
                AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR -> "INTERNAL_ERROR"
                AdvertiseCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "TOO_MANY_ADVERTISERS"
                else -> "UNKNOWN_ERROR_$errorCode"
            }
        }
    }
}
