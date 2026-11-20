package com.echonet.app.data.local.mesh.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.echonet.app.data.local.db.dao.MeshNodeDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.MeshNodeEntity
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import com.echonet.app.data.model.NodeRole
import com.echonet.app.data.model.NodeState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages real Android Bluetooth LE peer discovery.
 *
 * Enforces:
 * - Hardware ScanFilter matching ECHO-NET Service UUID 0xEC00
 * - Duty-cycling (10s on / 20s off) to avoid Android OS scan throttling (max 5 starts / 30s)
 * - Continuous scan in crisis mode
 * - Scan failure self-healing and backoff
 * - Dynamic BluetoothAdapter state receiver
 * - Truthful telemetry ingestion: real RSSI (dBm), distance = 0.0 (unmeasured), hopCount = 1
 */
@Singleton
class BleDiscoveryManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val meshNodeDao: MeshNodeDao,
    private val researchLogDao: ResearchLogDao
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scanError = MutableStateFlow<String?>(null)
    val scanError: StateFlow<String?> = _scanError.asStateFlow()

    private var scanCallback: ScanCallback? = null
    private var dutyCycleJob: Job? = null
    private var isReceiverRegistered = false
    private var lastScanStartTime = 0L

    val isSupported: Boolean
        get() = context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) &&
                bluetoothAdapter != null

    fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            val hasLocation = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val hasBt = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.BLUETOOTH
            ) == PackageManager.PERMISSION_GRANTED
            hasLocation && hasBt
        }
    }

    fun isLocationServiceEnabled(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return true
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        return lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
                lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
    }

    @SuppressLint("MissingPermission")
    fun startScanning(isCrisisMode: Boolean = false): Boolean {
        if (!isSupported) {
            _scanError.value = "BLUETOOTH_UNSUPPORTED"
            return false
        }
        if (bluetoothAdapter?.isEnabled != true) {
            _scanError.value = "BLUETOOTH_DISABLED"
            return false
        }
        if (!hasScanPermission()) {
            _scanError.value = "PERMISSION_DENIED"
            return false
        }
        if (!isLocationServiceEnabled()) {
            _scanError.value = "LOCATION_SERVICES_DISABLED"
            return false
        }

        registerAdapterStateReceiver()

        if (isCrisisMode) {
            dutyCycleJob?.cancel()
            dutyCycleJob = null
            return executeStartScan(ScanSettings.SCAN_MODE_LOW_LATENCY)
        } else {
            startDutyCycleScanning()
            return true
        }
    }

    private fun startDutyCycleScanning() {
        dutyCycleJob?.cancel()
        dutyCycleJob = scope.launch {
            while (isActive) {
                executeStartScan(ScanSettings.SCAN_MODE_LOW_POWER)
                delay(10_000) // Scan for 10s
                executeStopScan()
                delay(20_000) // Idle for 20s (1 cycle per 30s strictly under Android limit)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun executeStartScan(scanMode: Int): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastScanStartTime < 6_000) {
            // Guard against violating Android OS 5-scans-in-30s limit
            return false
        }
        lastScanStartTime = now

        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: return false
        val filters = listOf(
            ScanFilter.Builder()
                .setServiceUuid(BleBeaconPayload.ECHO_NET_PARCEL_UUID)
                .build()
        )
        val settings = ScanSettings.Builder()
            .setScanMode(scanMode)
            .setReportDelay(0L)
            .build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult?) {
                if (result == null) return
                scope.launch {
                    handleScanResult(result)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                _isScanning.value = false
                val errorMsg = mapScanError(errorCode)
                _scanError.value = errorMsg
                if (errorCode == SCAN_FAILED_APPLICATION_REGISTRATION_FAILED) {
                    // Retry once after backoff
                    scope.launch {
                        delay(1000)
                        if (isActive) executeStartScan(scanMode)
                    }
                }
            }
        }

        scanCallback = callback
        try {
            scanner.startScan(filters, settings, callback)
            _isScanning.value = true
            _scanError.value = null
            return true
        } catch (e: Exception) {
            _isScanning.value = false
            _scanError.value = e.message ?: "START_SCAN_EXCEPTION"
            return false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScanning() {
        dutyCycleJob?.cancel()
        dutyCycleJob = null
        executeStopScan()
        unregisterAdapterStateReceiver()
    }

    @SuppressLint("MissingPermission")
    private fun executeStopScan() {
        if (scanCallback != null && hasScanPermission()) {
            try {
                bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
            } catch (_: Exception) {}
            scanCallback = null
        }
        _isScanning.value = false
    }

    suspend fun handleScanResult(result: ScanResult) {
        val serviceData = result.scanRecord?.getServiceData(BleBeaconPayload.ECHO_NET_PARCEL_UUID)
        val parsedPayload = BleBeaconPayload.parse(serviceData) ?: return

        val deviceAddress = result.device.address ?: return
        val rawRssi = result.rssi
        val now = System.currentTimeMillis()

        val shortId = parsedPayload.shortId
        val capabilities = parsedPayload.capabilities
        val mfgData = result.scanRecord?.getManufacturerSpecificData(BleBeaconPayload.ECHO_NET_MANUFACTURER_ID)
        val advertisedName = BleBeaconPayload.parseScanResponseName(mfgData)

        val existing = meshNodeDao.getById(shortId) ?: meshNodeDao.getById(deviceAddress)
        val updated = buildOrUpdateBleNode(
            existing = existing,
            shortId = shortId,
            deviceAddress = deviceAddress,
            rssi = rawRssi,
            capabilities = capabilities,
            timestamp = now,
            advertisedName = advertisedName
        )

        meshNodeDao.upsert(updated)
        if (existing != null && existing.id == deviceAddress && shortId != deviceAddress) {
            meshNodeDao.deleteById(deviceAddress)
        }

        researchLogDao.insert(
            ResearchLogEntity(
                eventType = "BLE_DISCOVERED",
                timestamp = now,
                nodeId = updated.id,
                details = "BLE beacon discovered: id=${updated.id} name=${updated.name} rssi=$rawRssi capabilities=$capabilities"
            )
        )
    }

    private fun registerAdapterStateReceiver() {
        if (isReceiverRegistered) return
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        try {
            ContextCompat.registerReceiver(
                context,
                adapterReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isReceiverRegistered = true
        } catch (_: Exception) {}
    }

    private fun unregisterAdapterStateReceiver() {
        if (!isReceiverRegistered) return
        try {
            context.unregisterReceiver(adapterReceiver)
        } catch (_: Exception) {}
        isReceiverRegistered = false
    }

    private val adapterReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                when (state) {
                    BluetoothAdapter.STATE_OFF, BluetoothAdapter.STATE_TURNING_OFF -> {
                        executeStopScan()
                        _scanError.value = "BLUETOOTH_DISABLED"
                    }
                    BluetoothAdapter.STATE_ON -> {
                        _scanError.value = null
                    }
                }
            }
        }
    }

    companion object {
        fun isPlaceholderName(name: String?): Boolean {
            if (name.isNullOrBlank()) return true
            return name.startsWith("Node-") || name.startsWith("ECHO-") || name.startsWith("Peer-")
        }

        fun buildOrUpdateBleNode(
            existing: MeshNodeEntity?,
            shortId: String,
            deviceAddress: String,
            rssi: Int,
            capabilities: BleCapabilities?,
            timestamp: Long = System.currentTimeMillis(),
            advertisedName: String? = null
        ): MeshNodeEntity {
            val resolvedId = shortId
            val resolvedName = advertisedName?.takeIf { it.isNotBlank() }
                ?: existing?.name?.takeIf { !isPlaceholderName(it) }
                ?: existing?.name
                ?: "ECHO-$shortId"
            val role = when {
                capabilities?.gateway == true -> NodeRole.GATEWAY
                capabilities?.relay == true -> NodeRole.RELAY
                else -> existing?.role ?: NodeRole.ENDPOINT
            }
            val isGateway = capabilities?.gateway ?: (existing?.isGateway ?: false)

            val capList = mutableListOf<String>()
            if (capabilities?.wifiDirect == true) capList.add("WIFI_DIRECT")
            if (capabilities?.relay == true) capList.add("RELAY")
            if (capabilities?.batterySaver == true) capList.add("BATTERY_SAVER")
            if (capabilities?.crisisMode == true) capList.add("CRISIS_MODE")
            if (capabilities?.gateway == true) capList.add("GATEWAY")
            if (capabilities?.rescueTeam == true) capList.add("RESCUE_TEAM")

            return if (existing != null) {
                existing.copy(
                    id = resolvedId,
                    name = resolvedName,
                    signalStrength = rssi,
                    distance = 0.0,
                    lastSeen = timestamp,
                    role = role,
                    isGateway = isGateway,
                    capabilities = (existing.capabilities + capList).distinct(),
                    state = if (existing.state == NodeState.CONNECTED) NodeState.CONNECTED else NodeState.DISCOVERED
                )
            } else {
                MeshNodeEntity(
                    id = resolvedId,
                    name = resolvedName,
                    distance = 0.0,
                    signalStrength = rssi,
                    battery = 0,
                    hopCount = 1,
                    role = role,
                    lastSeen = timestamp,
                    isGateway = isGateway,
                    capabilities = capList,
                    state = NodeState.DISCOVERED
                )
            }
        }

        fun mapScanError(errorCode: Int): String {
            return when (errorCode) {
                ScanCallback.SCAN_FAILED_ALREADY_STARTED -> "ALREADY_STARTED"
                ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "APPLICATION_REGISTRATION_FAILED"
                ScanCallback.SCAN_FAILED_INTERNAL_ERROR -> "INTERNAL_ERROR"
                ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED -> "FEATURE_UNSUPPORTED"
                else -> "UNKNOWN_ERROR_$errorCode"
            }
        }
    }
}
