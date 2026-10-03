package de.project.lukas.model

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.project.lukas.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Owns the BLE scan and the set of connected devices. As an [AndroidViewModel] it survives
 * configuration changes but is bound to the Activity's lifecycle (no static singleton), and it
 * cleans up its per-device collectors instead of leaking [kotlinx.coroutines.flow.StateFlow]
 * observers.
 */
@SuppressLint("MissingPermission")
class DevicesManager(application: Application) : AndroidViewModel(application) {

    private val bluetoothAdapter =
        application.getSystemService(BluetoothManager::class.java)?.adapter
    private var scanner: BluetoothLeScanner? = null

    private val _devices = MutableStateFlow<List<Device>>(emptyList())
    val devices: StateFlow<List<Device>> = _devices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val deviceJobs = mutableMapOf<Device, Job>()

    // Display order as Bluetooth addresses, saved so every device keeps its place after a new scan.
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val order: MutableList<String> =
        prefs.getString(KEY_ORDER, null)?.split(',')?.filter { it.isNotEmpty() }?.toMutableList()
            ?: mutableListOf()

    init {
        // IR senders cannot be found by a scan, so the added ones are restored at start.
        loadIrSenders()
    }

    val isBluetoothEnabled: Boolean
        get() = bluetoothAdapter?.isEnabled == true

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val bluetoothDevice = result.device
            bluetoothDevice.name ?: return
            if (hasDevice(bluetoothDevice.address)) return

            val context = getApplication<Application>()
            when {
                TechnicHub.canConnect(result) -> addDevice(TechnicHub(context, bluetoothDevice))
                TrainHub.canConnect(result) -> addDevice(TrainHub(context, bluetoothDevice))
                TrainBase.canConnect(result) -> addDevice(TrainBase(context, bluetoothDevice))
                Remote.canConnect(result) -> addDevice(Remote(context, bluetoothDevice))
                Switch.canConnect(result) -> addDevice(Switch(context, bluetoothDevice))
                IrBridge.canConnect(result) -> addDevice(IrBridge(context, bluetoothDevice))
            }
        }
    }

    fun startScanning() {
        if (_isScanning.value) return
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) return
        val leScanner = adapter.bluetoothLeScanner ?: return

        scanner = leScanner
        _isScanning.value = true
        leScanner.startScan(scanCallback)

        // Stop scanning automatically after 20 seconds.
        viewModelScope.launch {
            delay(SCAN_DURATION_MS)
            stopScanning()
        }
    }

    fun stopScanning() {
        if (!_isScanning.value) return
        _isScanning.value = false
        scanner?.stopScan(scanCallback)
    }

    fun removeDevice(device: Device) {
        device.disconnect()
        detach(device)
        if (device is PowerFunctionsIrSender) {
            order.remove(device.address)
            saveOrder()
            saveIrSenders()
        }
    }

    // ---- LEGO Power Functions IR senders ------------------------------------------------------

    private fun irSenders() = _devices.value.filterIsInstance<PowerFunctionsIrSender>()

    /** Channels not used by another IR sender; [except] keeps its own channel selectable. */
    fun freeIrChannels(except: PowerFunctionsIrSender? = null): List<Int> {
        val used = irSenders().filter { it != except }.map { it.channel.value }
        return (1..PowerFunctionsIrSender.CHANNEL_COUNT).filter { it !in used }
    }

    /** Adds an IR sender on the next free channel (at most one per channel, i.e. four). */
    fun addIrSender() {
        val channel = freeIrChannels().firstOrNull() ?: return
        addDevice(
            createIrSender(
                "ir-${System.currentTimeMillis()}", channel, false, false,
                PowerFunctionsIrSender.Mode.Separate
            )
        )
        saveIrSenders()
    }

    fun setIrChannel(sender: PowerFunctionsIrSender, channel: Int) {
        if (channel !in freeIrChannels(except = sender)) return
        sender.setChannel(channel)
        saveIrSenders()
    }

    fun setIrMode(sender: PowerFunctionsIrSender, mode: PowerFunctionsIrSender.Mode) {
        sender.setMode(mode)
        saveIrSenders()
    }

    fun toggleIrReversed(sender: PowerFunctionsIrSender, output: PowerFunctionsIrSender.Output) {
        sender.toggleReversed(output)
        saveIrSenders()
    }

    private fun createIrSender(
        id: String,
        channel: Int,
        reversedRed: Boolean,
        reversedBlue: Boolean,
        mode: PowerFunctionsIrSender.Mode
    ) = PowerFunctionsIrSender(
        address = id,
        channel = channel,
        reversedRed = reversedRed,
        reversedBlue = reversedBlue,
        mode = mode,
        transport = { channel, red, blue ->
            _devices.value.filterIsInstance<IrBridge>().firstOrNull()
                ?.send(channel, red, blue) ?: false
        },
        nameFor = { getApplication<Application>().getString(R.string.ir_channel_name, it) },
        scope = viewModelScope
    )

    /** Stored as "id,channel,reversedRed,reversedBlue,mode" entries separated by ';'. */
    private fun loadIrSenders() {
        prefs.getString(KEY_IR_SENDERS, null)
            ?.split(';')
            ?.mapNotNull { entry ->
                val parts = entry.split(',')
                val channel = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
                createIrSender(
                    id = parts[0],
                    channel = channel,
                    reversedRed = parts.getOrNull(2) == "1",
                    reversedBlue = parts.getOrNull(3) == "1",
                    mode = PowerFunctionsIrSender.Mode.entries
                        .firstOrNull { it.name == parts.getOrNull(4) }
                        ?: PowerFunctionsIrSender.Mode.Separate
                )
            }
            ?.forEach { addDevice(it) }
    }

    private fun saveIrSenders() {
        val value = irSenders().joinToString(";") {
            val red = if (it.reversedRed.value) 1 else 0
            val blue = if (it.reversedBlue.value) 1 else 0
            "${it.address},${it.channel.value},$red,$blue,${it.mode.value.name}"
        }
        prefs.edit().putString(KEY_IR_SENDERS, value).apply()
    }

    fun switchOffDevice(device: Device) {
        device.switchOff()
        detach(device)
    }

    /**
     * Moves [device] one place up ([delta] = -1) or down (+1) within its tab: remotes and the
     * other devices are ordered separately.
     */
    fun moveDevice(device: Device, delta: Int) {
        val group = _devices.value.filter { (it is Remote) == (device is Remote) }
        val index = group.indexOf(device)
        val target = index + delta
        if (index < 0 || target !in group.indices) return

        val from = order.indexOf(device.address)
        val to = order.indexOf(group[target].address)
        if (from < 0 || to < 0) return
        order[from] = order[to].also { order[to] = order[from] }
        saveOrder()
        _devices.update { it.sortedForDisplay() }
    }

    fun stopAllTrains() {
        _devices.value.forEach { device ->
            when (device) {
                is PortHub -> device.motorStop() // Train Hub and Technic Hub
                is TrainBase -> device.motorStop()
                is PowerFunctionsIrSender -> device.stopAll()
            }
        }
    }

    private fun addDevice(device: Device) {
        // Devices seen for the first time are added at the end.
        if (device.address !in order) {
            order += device.address
            saveOrder()
        }
        _devices.update { (it + device).sortedForDisplay() }

        deviceJobs[device] = viewModelScope.launch {
            // Drop the device automatically once it disconnects.
            device.isConnected.collect { connected ->
                if (!connected) detach(device)
            }
        }
    }

    private fun detach(device: Device) {
        deviceJobs.remove(device)?.cancel()
        _devices.update { it - device }
    }

    private fun hasDevice(address: String) = _devices.value.any { it.address == address }

    private fun List<Device>.sortedForDisplay(): List<Device> =
        sortedBy { order.indexOf(it.address).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE }

    private fun saveOrder() {
        prefs.edit().putString(KEY_ORDER, order.joinToString(",")).apply()
    }

    override fun onCleared() {
        super.onCleared()
        _devices.value.forEach { it.disconnect() }
    }

    companion object {
        private const val SCAN_DURATION_MS = 20_000L
        private const val PREFS_NAME = "lukas"
        private const val KEY_ORDER = "device_order"
        private const val KEY_IR_SENDERS = "ir_senders"
    }
}
