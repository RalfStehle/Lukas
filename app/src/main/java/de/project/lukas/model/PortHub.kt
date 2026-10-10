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
 * Base for LEGO hubs with external ports: the Train Hub 88009 (ports A, B) and the Technic Hub
 * 88012 (ports A–D).
 *
 * Handles the Bluetooth connection, detects what is plugged into each port and drives motors and
 * lights port by port. Neighbouring ports (A+B, C+D) can be coupled so that one control drives
 * both – in the same direction or mirrored (one motor forwards, one backwards).
 */
@SuppressLint("MissingPermission")
abstract class PortHub(
    private val device: BluetoothDevice,
    val portCount: Int,
    defaultCoupling: Coupling
) : Device() {

    enum class PortType { None, Motor, Light, ColorSensor, Unknown }

    /** State of one external port. [deviceId] is the raw LEGO type id (for unknown devices). */
    data class PortState(
        val type: PortType = PortType.None,
        val deviceId: Int = 0,
        val speed: Int = 0,
        val brightness: Int = 0
    )

    override val address: String get() = device.address

    private val _ports = MutableStateFlow(List(portCount) { PortState() })
    val ports: StateFlow<List<PortState>> = _ports.asStateFlow()

    private val _couplings = List(portCount / 2) { MutableStateFlow(defaultCoupling) }

    /** Coupling chosen for the pairs A+B (index 0) and C+D (index 1). */
    val couplings: List<StateFlow<Coupling>> = _couplings.map { it.asStateFlow() }

    private val _maxSpeed = MutableStateFlow(MAX_SPEED)
    val maxSpeed: StateFlow<Int> = _maxSpeed.asStateFlow()

    /** Colour index (0..10, see [HubLed.COLORS]) of the hub's status light; null until chosen. */
    private val _hubLedColor = MutableStateFlow<Int?>(null)
    val hubLedColor: StateFlow<Int?> = _hubLedColor.asStateFlow()

    /** One remote controller per port, so a remote can drive any port. */
    val portControllers: List<RemoteController> = List(portCount) { PortController(this, it) }

    private var gatt: BluetoothGatt? = null
    private var writerQueue: LegoWriterQueue? = null

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothGatt.STATE_DISCONNECTED -> setConnected(false)
                BluetoothGatt.STATE_CONNECTED -> {
                    setConnected(true)
                    // It is more stable to wait a little before service discovery.
                    Handler(
                        Looper.getMainLooper()
                    ).postDelayed({ this@PortHub.gatt?.discoverServices() }, 500)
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

    /**
     * Opens the Bluetooth connection. Called at the end of the subclass' init block, so all of
     * its fields are ready before the first message arrives.
     */
    protected fun connect(context: Context) {
        setName(device.name ?: "")
        gatt = device.connectGatt(context, true, callback, BluetoothDevice.TRANSPORT_LE)
    }

    // ---- Hooks for the hub types --------------------------------------------------------------

    /** Something was plugged into or out of [port]. */
    protected open fun onPortChanged(port: Int, type: PortType) {}

    /** A sensor value arrived; [port] may also be an internal port (e.g. the IMU). */
    protected open fun onPortValue(port: Int, value: ByteArray) {}

    /** Motor speeds changed (e.g. to show them in the message field). */
    protected open fun onSpeedChanged() {}

    /** The connection is ready; subscribe to additional reports here. */
    protected open fun onServiceReady() {}

    // ---- Incoming messages --------------------------------------------------------------------

    private fun handleNotification(value: ByteArray) {
        if (value.size < 2) return
        when (value[0].toInt() and 0xFF) {
            0x01 -> parseDeviceInfo(value)
            0x04 -> parsePortInfo(value)
            0x45 -> onPortValue(value[1].toInt() and 0xFF, value)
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
        if (port >= portCount) return // internal ports (LED, IMU, ...) are always there

        val attached = value[2].toInt() != 0 && value.size > 3
        val deviceId = if (attached) value[3].toInt() and 0xFF else 0
        val type = if (attached) typeOf(deviceId) else PortType.None

        updatePort(port) { PortState(type = type, deviceId = deviceId) }
        onPortChanged(port, type)
        onSpeedChanged()
    }

    // ---- Motor & light control ----------------------------------------------------------------

    fun motorFaster(port: Int) =
        changeSpeed(port) { (it + SPEED_STEP).coerceAtMost(_maxSpeed.value) }

    fun motorSlower(port: Int) =
        changeSpeed(port) { (it - SPEED_STEP).coerceAtLeast(-_maxSpeed.value) }

    fun motorStop(port: Int) = changeSpeed(port) { 0 }

    /** Stops every motor on the hub (used by the "stop all trains" button). */
    fun motorStop() {
        for (port in 0 until portCount) {
            if (_ports.value[port].type == PortType.Motor) setSpeed(port, 0)
        }
        onSpeedChanged()
    }

    fun lightBrighter(port: Int) = changeBrightness(port) { (it + LIGHT_STEP).coerceAtMost(100) }

    fun lightDarker(port: Int) = changeBrightness(port) { (it - LIGHT_STEP).coerceAtLeast(0) }

    /** Switches the light fully on, or off if it is already lit. */
    fun lightToggle(port: Int) = changeBrightness(port) { if (it > 0) 0 else 100 }

    fun lightOff(port: Int) = changeBrightness(port) { 0 }

    /** Limits the motor speed to [limit] percent (100, 80 or 60 in the options menu). */
    fun setSpeedLimit(limit: Int) {
        _maxSpeed.value = limit
        for (port in 0 until portCount) {
            val speed = _ports.value[port].speed
            if (speed !in -limit..limit) setSpeed(port, speed.coerceIn(-limit, limit))
        }
        onSpeedChanged()
    }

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
        onSpeedChanged()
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

    /** Sets the coupling of pair [pair] (0 = A+B, 1 = C+D). */
    fun setCoupling(pair: Int, coupling: Coupling) {
        val state = _couplings[pair]
        if (state.value == coupling) return
        // For safety both ports stop whenever the coupling changes (no sudden reversing).
        for (port in listOf(2 * pair, 2 * pair + 1)) {
            setSpeed(port, 0)
            setBrightness(port, 0)
        }
        state.value = coupling
        onSpeedChanged()
    }

    /** The pair's coupling, or Off unless both ports carry two motors or two lights. */
    fun activeCoupling(pair: Int): Coupling {
        val ports = _ports.value
        return if (canCouple(ports[2 * pair], ports[2 * pair + 1])) {
            _couplings[pair].value
        } else {
            Coupling.Off
        }
    }

    /** True for the second port of an active pair (B or D); it follows the first port. */
    fun isFollower(port: Int): Boolean = port % 2 == 1 && activeCoupling(port / 2) != Coupling.Off

    /** "A", or "A+B" while the pair is coupled (used by the remote's selection). */
    fun portLabel(port: Int): String {
        val first = port - port % 2
        return if (activeCoupling(port / 2) != Coupling.Off) {
            "${portLetter(first)}+${portLetter(first + 1)}"
        } else {
            portLetter(port).toString()
        }
    }

    private fun leaderOf(port: Int): Int = if (isFollower(port)) port - 1 else port

    /** The coupled follower of [leader] together with its direction (+1 or -1), if any. */
    private fun followerOf(leader: Int): Pair<Int, Int>? {
        if (leader % 2 == 1) return null
        return when (activeCoupling(leader / 2)) {
            Coupling.Off -> null
            Coupling.Same -> leader + 1 to 1
            Coupling.Mirrored -> leader + 1 to -1
        }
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

    protected fun send(data: ByteArray) {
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
            // The hub cannot report its light colour, so the app sends the one it assigned.
            _hubLedColor.value?.let { send(LegoProtocol.setColor(PORT_LED, it.toByte())) }
            onServiceReady()
        }, 2000)
    }

    companion object {
        private const val TAG = "PortHub"

        private val SERVICE_UUID = UUID.fromString("00001623-1212-efde-1623-785feabcd123")
        private val CHARACTERISTIC_UUID = UUID.fromString("00001624-1212-efde-1623-785feabcd123")

        private const val PORT_LED: Byte = 0x32
        private const val SPEED_STEP = 20
        private const val MAX_SPEED = 100
        private const val LIGHT_STEP = 25

        fun portLetter(port: Int): Char = 'A' + port

        /**
         * Two ports act coupled only if both carry motors or both carry lights. Otherwise (e.g. a
         * light next to a motor, or one port empty) each port stays separately controllable.
         */
        fun canCouple(first: PortState, second: PortState): Boolean = first.type == second.type &&
            (first.type == PortType.Motor || first.type == PortType.Light)

        /** True if [scanResult] is a LEGO hub whose advertised system type is [systemType]. */
        fun isHub(scanResult: ScanResult, systemType: Int): Boolean {
            val record = scanResult.scanRecord ?: return false
            val uuids = record.serviceUuids ?: return false
            if (uuids.none { it.uuid == SERVICE_UUID }) return false
            val data = record.getManufacturerSpecificData(0x397) ?: return false
            return data.size > 1 && (data[1].toInt() and 0xFF) == systemType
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
    }
}

// ---- Settings of the port hubs (options menus) -------------------------------------------

/**
 * How the two ports of a pair (A+B, C+D) work together: not coupled, same direction, or
 * mirrored (the second motor turns the other way, e.g. for motors mounted back to back).
 */
enum class Coupling { Off, Same, Mirrored }

/** Colours of a hub's status light, indexed by the LEGO colour number (0 = off). */
object HubLed {
    val COLORS = listOf(
        "Off",
        "Pink",
        "Purple",
        "Blue",
        "Light blue",
        "Cyan",
        "Green",
        "Yellow",
        "Orange",
        "Red",
        "White"
    )

    /**
     * Colours handed out automatically to newly connected hubs, in this order: clearly
     * distinguishable ones first, no "Off" and no "White".
     */
    val AUTO_COLORS = listOf(3, 6, 7, 9, 2, 5, 8, 1, 4) // Blue, Green, Yellow, Red, Purple, ...
}
