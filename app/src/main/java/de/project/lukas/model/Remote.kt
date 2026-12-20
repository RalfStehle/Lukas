package de.project.lukas.model

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.le.ScanResult
import android.content.Context
import android.os.Handler
import android.os.Looper
import de.project.lukas.utils.LegoHelper
import de.project.lukas.utils.LegoProtocol
import de.project.lukas.utils.LegoWriterQueue
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** A LEGO Powered Up remote. Its two sides (A/B) can each drive any connected device. */
@SuppressLint("MissingPermission")
class Remote(context: Context, private val device: BluetoothDevice) : Device() {

    override val address: String get() = device.address

    private val _controllerA = MutableStateFlow(RemoteController.Noop)
    private val _controllerB = MutableStateFlow(RemoteController.Noop)

    /** What the left (A) and right (B) side drive; observed by the remote card. */
    val controllerAFlow: StateFlow<RemoteController> = _controllerA.asStateFlow()
    val controllerBFlow: StateFlow<RemoteController> = _controllerB.asStateFlow()

    var controllerA: RemoteController
        get() = _controllerA.value
        set(value) {
            _controllerA.value = value
            syncLed()
        }
    var controllerB: RemoteController
        get() = _controllerB.value
        set(value) {
            _controllerB.value = value
            syncLed()
        }

    // Keeps the remote's LED in the colour of the hub it drives (see syncLed).
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var ledJob: Job? = null

    private var gatt: BluetoothGatt? = null
    private var writerQueue: LegoWriterQueue? = null

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                // The scope stays alive: with auto-connect the link comes back by itself and the
                // LED sync must keep working. It is only cancelled in disconnect()/switchOff().
                BluetoothGatt.STATE_DISCONNECTED -> setConnected(false)
                BluetoothGatt.STATE_CONNECTED -> {
                    setConnected(true)
                    syncLed()
                    Handler(
                        Looper.getMainLooper()
                    ).postDelayed({ this@Remote.gatt?.discoverServices() }, 500)
                    initializeService()
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = initializeService()

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            writerQueue?.confirmWrite()
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleNotification(LegoHelper.envelopeToData(value))
        }

        @Deprecated("Deprecated in API 33, still delivered on older devices")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            @Suppress("DEPRECATION")
            handleNotification(LegoHelper.envelopeToData(characteristic.value))
        }
    }

    init {
        setName(device.name ?: "")
        gatt = device.connectGatt(context, true, callback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun handleNotification(value: ByteArray) {
        when (value[0].toInt() and 0xFF) {
            0x01 -> parseDeviceInfo(value)
            0x45 -> parseButtons(value)
        }
    }

    private fun parseButtons(value: ByteArray) {
        // 0: 0x45, 1: Button Side (0 A / 1 B), 2: Button Mode (-1 Down, 1 Up, 127 Red)
        val side = value[1].toInt()
        val mode = value[2].toInt()
        val controller = if (side == 0) controllerA else controllerB

        when (mode) {
            1 -> controller.up(this)
            -1 -> controller.down(this)
            127 -> controller.middle(this)
        }
    }

    private fun parseDeviceInfo(value: ByteArray) {
        if (value.size < 4) return
        when (value[1].toInt()) {
            0x06 -> setBattery(value[3].toInt())
            // Green button: 0x01 0x02 0x06 <1 = pressed, 0 = released>. A short press only;
            // holding it switches the remote off as usual.
            0x02 -> if (value[2].toInt() == 0x06 && value[3].toInt() == 1) {
                controllerA.green(this)
                if (controllerB !== controllerA) controllerB.green(this)
            }
        }
    }

    fun rename(name: String) {
        setName(name)
        send(LegoHelper.createRenameRequest(name))
    }

    /**
     * Mirrors the status-light colour of the hub this remote drives: side A's hub if it has one,
     * otherwise side B's. Follows every later colour change until another device is selected.
     */
    private fun syncLed() {
        ledJob?.cancel()
        val color = controllerA.ledColor ?: controllerB.ledColor ?: return
        ledJob = scope.launch {
            color.filterNotNull().collect { setLedColorRemote(it) }
        }
    }

    fun setLedColorRemote(color: Int) {
        send(byteArrayOf(0x81.toByte(), 0x34, 0x11, 0x51, 0x00, color.toByte()))
    }

    override fun disconnect() {
        scope.cancel()
        send(LegoProtocol.disconnectHub)
        gatt?.close()
    }

    override fun switchOff() {
        scope.cancel()
        send(LegoProtocol.switchOffHub)
        gatt?.close()
    }

    private fun send(data: ByteArray) {
        initializeService()
        writerQueue?.write(LegoHelper.dataToEnvelope(data))
    }

    private fun initializeService() {
        if (writerQueue != null) return
        val gatt = gatt ?: return
        val service = gatt.getService(SERVICE_UUID) ?: return
        val characteristic = service.getCharacteristic(CHARACTERISTIC_UUID) ?: return

        writerQueue = LegoWriterQueue(gatt, characteristic)
        LegoHelper.enableNotifications(gatt, characteristic)

        Handler(Looper.getMainLooper()).postDelayed({
            // Activate button reports for both sides.
            send(LegoProtocol.activatePortMode(0x00))
            send(LegoProtocol.activatePortMode(0x01))
            send(LegoProtocol.activateBatteryReports)
            send(LegoProtocol.activateButtonReports)
        }, 2000)
    }

    companion object {
        private val SERVICE_UUID = UUID.fromString("00001623-1212-efde-1623-785feabcd123")
        private val CHARACTERISTIC_UUID = UUID.fromString("00001624-1212-efde-1623-785feabcd123")

        fun canConnect(scanResult: ScanResult): Boolean {
            val record = scanResult.scanRecord ?: return false
            val uuids = record.serviceUuids ?: return false
            if (uuids.none { it.uuid == SERVICE_UUID }) return false
            val data = record.getManufacturerSpecificData(0x397) ?: return false
            return data.size > 1 && data[1].toInt() == 66 // 010 00010
        }
    }
}
