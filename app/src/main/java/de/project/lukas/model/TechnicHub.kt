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
import android.util.Log
import de.project.lukas.utils.HexUtils
import de.project.lukas.utils.LegoHelper
import de.project.lukas.utils.LegoProtocol
import de.project.lukas.utils.LegoWriterQueue
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * A LEGO Technic Hub (88012) with four external ports A–D and a built-in IMU.
 *
 * Each port detects on its own whether a motor, an LED light (88005) or a colour & distance
 * sensor (88007) is plugged in. The pairs A+B and C+D can be coupled so that one control drives
 * both ports – either in the same direction or mirrored (one motor forwards, one backwards).
 */
@SuppressLint("MissingPermission")
class TechnicHub(context: Context, private val device: BluetoothDevice) : Device() {

    enum class PortType { None, Motor, Light, ColorSensor, Unknown }

    /** State of one external port. [deviceId] is the raw LEGO type id (for unknown devices). */
    data class PortState(
        val type: PortType = PortType.None,
        val deviceId: Int = 0,
        val speed: Int = 0,
        val brightness: Int = 0
    )

    /** Values of the built-in tilt sensor (degrees) and accelerometer (g). */
    data class Imu(
        val tiltX: Int = 0,
        val tiltY: Int = 0,
        val tiltZ: Int = 0,
        val accX: Float = 0f,
        val accY: Float = 0f,
        val accZ: Float = 0f
    )

    override val address: String get() = device.address

    /** Colour index (0..10, see [HubLed.COLORS]) of the hub's status light; null until chosen. */
    private val _hubLedColor = MutableStateFlow<Int?>(null)
    val hubLedColor: StateFlow<Int?> = _hubLedColor.asStateFlow()

    private val _ports = MutableStateFlow(List(PORT_COUNT) { PortState() })
    val ports: StateFlow<List<PortState>> = _ports.asStateFlow()

    private val _couplingAB = MutableStateFlow(Coupling.Off)
    val couplingAB: StateFlow<Coupling> = _couplingAB.asStateFlow()

    private val _couplingCD = MutableStateFlow(Coupling.Off)
    val couplingCD: StateFlow<Coupling> = _couplingCD.asStateFlow()

    private val _imu = MutableStateFlow<Imu?>(null)
    val imu: StateFlow<Imu?> = _imu.asStateFlow()

    /** One remote controller per port, so a remote can drive any of A–D. */
    val portControllers: List<RemoteController> =
        List(PORT_COUNT) { TechnicPortController(this, it) }

    private var gatt: BluetoothGatt? = null
    private var writerQueue: LegoWriterQueue? = null

    // Latest sensor text per port, combined into the card's message field.
    private val sensorTexts = arrayOfNulls<String>(PORT_COUNT)

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothGatt.STATE_DISCONNECTED -> setConnected(false)
                BluetoothGatt.STATE_CONNECTED -> {
                    setConnected(true)
                    // It is more stable to wait a little before service discovery.
                    Handler(
                        Looper.getMainLooper()
                    ).postDelayed({ this@TechnicHub.gatt?.discoverServices() }, 500)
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

    // ---- Incoming messages ---------------------------------------------------------------------

    private fun handleNotification(value: ByteArray) {
        if (value.size < 2) return
        when (value[0].toInt() and 0xFF) {
            0x01 -> parseDeviceInfo(value)
            0x04 -> parsePortInfo(value)
            0x45 -> parsePortValue(value)
            else -> Log.i(TAG, "Bytes=\t${HexUtils.byteToHexString(value)}")
        }
    }

    private fun parseDeviceInfo(value: ByteArray) {
        // 0: 0x01, 1: Property Type, 2: Operation, 3: Value
        if (value[1].toInt() == 0x06 && value.size > 3) {
            setBattery(value[3].toInt())
        }
    }

    private fun parsePortInfo(value: ByteArray) {
        // 0: 0x04, 1: Port Index, 2: Event (0 = detached, 1/2 = attached), 3: Device Type (LSB)
        Log.i(TAG, "PortInfo=\t${HexUtils.byteToHexString(value)}")
        val port = value[1].toInt() and 0xFF
        if (port >= PORT_COUNT) return // internal ports (LED, IMU, ...) are always there

        val attached = value[2].toInt() != 0 && value.size > 3
        val deviceId = if (attached) value[3].toInt() and 0xFF else 0
        val type = if (attached) typeOf(deviceId) else PortType.None

        updatePort(port) { PortState(type = type, deviceId = deviceId) }

        if (type == PortType.ColorSensor) {
            // Mode 8 delivers colour and distance in one message.
            send(LegoProtocol.portInputFormatSetup(port.toByte(), COLOR_DISTANCE_MODE, 1))
        } else {
            setSensorText(port, null)
        }
    }

    private fun parsePortValue(value: ByteArray) {
        // 0: 0x45, 1: Port Index, 2..: sensor data
        when (val port = value[1].toInt() and 0xFF) {
            in 0 until PORT_COUNT -> parseColorDistance(port, value)
            PORT_TILT -> parseTilt(value)
            PORT_ACCELEROMETER -> parseAccelerometer(value)
        }
    }

    private fun parseColorDistance(port: Int, value: ByteArray) {
        if (_ports.value[port].type != PortType.ColorSensor || value.size < 4) return
        // 2: colour, 3: distance (0..10), 5: partial distance
        val color = colorName(value[2].toInt() and 0xFF)
        var distance = (value[3].toInt() and 0xFF).toFloat()
        if (value.size > 5) {
            val partial = value[5].toInt() and 0xFF
            if (partial > 0) distance += 1f / partial
        }
        val mm = (distance * 25.4f).toInt() - 20
        val text = if (mm > 0) "$color · ${(mm + 5) / 10} cm" else color
        setSensorText(port, text)
    }

    private fun parseTilt(value: ByteArray) {
        if (value.size < 8) return
        // Three signed 16-bit values in degrees: z, y, x.
        val z = -int16(value, 2)
        val y = int16(value, 4)
        val x = int16(value, 6)
        _imu.update { (it ?: Imu()).copy(tiltX = x, tiltY = y, tiltZ = z) }
    }

    private fun parseAccelerometer(value: ByteArray) {
        if (value.size < 8) return
        // Three signed 16-bit values, 4096 = 1 g.
        val x = int16(value, 2) / ACC_PER_G
        val y = int16(value, 4) / ACC_PER_G
        val z = int16(value, 6) / ACC_PER_G
        _imu.update { (it ?: Imu()).copy(accX = x, accY = y, accZ = z) }
    }

    private fun setSensorText(port: Int, text: String?) {
        sensorTexts[port] = text
        val parts = sensorTexts.mapIndexedNotNull { index, s ->
            s?.let { "${portLetter(index)}: $it" }
        }
        setMessage(parts.joinToString("   "))
    }

    // ---- Motor & light control ------------------------------------------------------------------

    fun motorFaster(port: Int) = changeSpeed(port) { (it + SPEED_STEP).coerceAtMost(MAX_SPEED) }

    fun motorSlower(port: Int) = changeSpeed(port) { (it - SPEED_STEP).coerceAtLeast(-MAX_SPEED) }

    fun motorStop(port: Int) = changeSpeed(port) { 0 }

    /** Stops every motor on the hub (used by the "stop all trains" button). */
    fun motorStop() {
        for (port in 0 until PORT_COUNT) {
            if (_ports.value[port].type == PortType.Motor) setSpeed(port, 0)
        }
    }

    fun lightBrighter(port: Int) = changeBrightness(port) { (it + LIGHT_STEP).coerceAtMost(100) }

    fun lightDarker(port: Int) = changeBrightness(port) { (it - LIGHT_STEP).coerceAtLeast(0) }

    /** Switches the light fully on, or off if it is already lit. */
    fun lightToggle(port: Int) = changeBrightness(port) { if (it > 0) 0 else 100 }

    fun lightOff(port: Int) = changeBrightness(port) { 0 }

    /** Sets the hub's status light to one of the [HubLed.COLORS] (0 = off). */
    fun setHubLedColor(color: Int) {
        _hubLedColor.value = color
        send(LegoProtocol.setColor(PORT_LED, color.toByte()))
    }

    private fun changeSpeed(port: Int, change: (Int) -> Int) {
        val leader = leaderOf(port)
        val speed = change(_ports.value[leader].speed)
        setSpeed(leader, speed)
        followerOf(leader)?.let { (follower, sign) -> setSpeed(follower, speed * sign) }
    }

    private fun changeBrightness(port: Int, change: (Int) -> Int) {
        val leader = leaderOf(port)
        val brightness = change(_ports.value[leader].brightness)
        setBrightness(leader, brightness)
        followerOf(leader)?.let { (follower, _) -> setBrightness(follower, brightness) }
    }

    private fun setSpeed(port: Int, speed: Int) {
        updatePort(port) { it.copy(speed = speed) }
        if (_ports.value[port].type == PortType.Motor) {
            send(LegoProtocol.setSpeed(port.toByte(), LegoHelper.mapSpeed(speed)))
        }
    }

    private fun setBrightness(port: Int, brightness: Int) {
        updatePort(port) { it.copy(brightness = brightness) }
        if (_ports.value[port].type == PortType.Light) {
            send(LegoProtocol.setBrightness(port.toByte(), LegoHelper.mapBrightness(brightness)))
        }
    }

    private fun updatePort(port: Int, change: (PortState) -> PortState) {
        _ports.update { list -> list.toMutableList().also { it[port] = change(it[port]) } }
    }

    // ---- Coupling A+B / C+D -------------------------------------------------------------------

    fun setCouplingAB(coupling: Coupling) = setCoupling(_couplingAB, coupling, PORT_A, PORT_B)

    fun setCouplingCD(coupling: Coupling) = setCoupling(_couplingCD, coupling, PORT_C, PORT_D)

    private fun setCoupling(
        state: MutableStateFlow<Coupling>,
        coupling: Coupling,
        first: Int,
        second: Int
    ) {
        if (state.value == coupling) return
        // For safety both ports stop whenever the coupling changes (no sudden reversing).
        for (port in listOf(first, second)) {
            setSpeed(port, 0)
            setBrightness(port, 0)
        }
        state.value = coupling
    }

    /** The pair's coupling, or Off while the two ports carry different kinds of devices. */
    private fun couplingOf(port: Int): Coupling {
        val first = if (port <= PORT_B) PORT_A else PORT_C
        val ports = _ports.value
        if (!canCouple(ports[first], ports[first + 1])) return Coupling.Off
        return if (port <= PORT_B) _couplingAB.value else _couplingCD.value
    }

    /** While a pair is coupled, the first port of the pair (A or C) leads. */
    private fun leaderOf(port: Int): Int =
        if (couplingOf(port) != Coupling.Off && port % 2 == 1) port - 1 else port

    /** The coupled follower of [leader] together with its direction (+1 or -1), if any. */
    private fun followerOf(leader: Int): Pair<Int, Int>? = when (couplingOf(leader)) {
        Coupling.Off -> null
        Coupling.Same -> leader + 1 to 1
        Coupling.Mirrored -> leader + 1 to -1
    }

    // ---- Hub actions --------------------------------------------------------------------------

    fun rename(name: String) {
        setName(name)
        send(LegoHelper.createRenameRequest(name))
    }

    override fun disconnect() {
        send(LegoProtocol.disconnectHub)
        gatt?.close()
    }

    override fun switchOff() {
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

        // The first writes usually fail, so wait a little before activating reports.
        Handler(Looper.getMainLooper()).postDelayed({
            send(LegoProtocol.activateBatteryReports)
            send(LegoProtocol.activatePortReports)
            send(LegoProtocol.portInputFormatSetup(PORT_TILT.toByte(), 0x00, TILT_DELTA))
            send(LegoProtocol.portInputFormatSetup(PORT_ACCELEROMETER.toByte(), 0x00, ACC_DELTA))
        }, 2000)
    }

    companion object {
        private const val TAG = "TechnicHub"

        private val SERVICE_UUID = UUID.fromString("00001623-1212-efde-1623-785feabcd123")
        private val CHARACTERISTIC_UUID = UUID.fromString("00001624-1212-efde-1623-785feabcd123")

        /** System type id of the Technic Hub in the advertising data. */
        private const val SYSTEM_TYPE_TECHNIC_HUB = 0x80

        const val PORT_COUNT = 4
        const val PORT_A = 0
        const val PORT_B = 1
        const val PORT_C = 2
        const val PORT_D = 3

        private const val PORT_LED: Byte = 0x32
        private const val PORT_ACCELEROMETER = 0x61
        private const val PORT_TILT = 0x63

        private const val COLOR_DISTANCE_MODE: Byte = 0x08
        private const val TILT_DELTA = 2 // degrees
        private const val ACC_DELTA = 200 // ≈ 0.05 g
        private const val ACC_PER_G = 4096f

        private const val SPEED_STEP = 20
        private const val MAX_SPEED = 100
        private const val LIGHT_STEP = 25

        /**
         * A pair only acts coupled if both ports carry the same kind of device (or one is empty).
         * A light next to a motor stays separately controllable.
         */
        fun canCouple(first: PortState, second: PortState): Boolean = first.type == second.type ||
            first.type == PortType.None ||
            second.type == PortType.None

        fun portLetter(port: Int): Char = 'A' + port

        fun canConnect(scanResult: ScanResult): Boolean {
            val record = scanResult.scanRecord ?: return false
            val uuids = record.serviceUuids ?: return false
            if (uuids.none { it.uuid == SERVICE_UUID }) return false
            val data = record.getManufacturerSpecificData(0x397) ?: return false
            return data.size > 1 && (data[1].toInt() and 0xFF) == SYSTEM_TYPE_TECHNIC_HUB
        }

        private fun typeOf(deviceId: Int): PortType = when (deviceId) {
            0x01, // Simple medium motor (WeDo 2.0)
            0x02, // Train motor 88011
            0x26, // Medium linear motor 88008
            0x2E, // Technic large motor 88013
            0x2F, // Technic XL motor 88014
            0x30, // Technic medium angular motor (SPIKE)
            0x31, // Technic large angular motor (SPIKE)
            0x41, // Technic small angular motor (SPIKE)
            0x4B, // Technic medium angular motor (grey)
            0x4C -> PortType.Motor // Technic large angular motor (grey)
            0x08 -> PortType.Light // LED light 88005
            0x25 -> PortType.ColorSensor // Colour & distance sensor 88007
            else -> PortType.Unknown
        }

        private fun colorName(code: Int): String = when (code) {
            0x00 -> "Black"
            0x01 -> "Pink"
            0x02 -> "Purple"
            0x03 -> "Blue"
            0x04 -> "Light blue"
            0x05 -> "Cyan"
            0x06 -> "Green"
            0x07 -> "Yellow"
            0x08 -> "Orange"
            0x09 -> "Red"
            0x0A -> "White"
            else -> "No colour"
        }

        private fun int16(value: ByteArray, offset: Int): Int =
            ((value[offset].toInt() and 0xFF) or (value[offset + 1].toInt() shl 8)).toShort().toInt()
    }
}
