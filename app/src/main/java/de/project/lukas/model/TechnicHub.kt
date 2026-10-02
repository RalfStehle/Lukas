package de.project.lukas.model

import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanResult
import android.content.Context
import de.project.lukas.model.PortHub.PortType
import de.project.lukas.utils.LegoProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * A LEGO Technic Hub (88012) with four external ports A–D and a built-in IMU.
 *
 * Ports, motors, lights and the coupling of A+B / C+D are handled by [PortHub]; this class adds
 * the colour & distance sensor (88007) values and the hub's tilt and acceleration.
 */
class TechnicHub(context: Context, device: BluetoothDevice) :
    PortHub(device, PORT_COUNT, Coupling.Off) {

    /** Values of the built-in tilt sensor (degrees) and accelerometer (g). */
    data class Imu(
        val tiltX: Int = 0,
        val tiltY: Int = 0,
        val tiltZ: Int = 0,
        val accX: Float = 0f,
        val accY: Float = 0f,
        val accZ: Float = 0f
    )

    private val _imu = MutableStateFlow<Imu?>(null)
    val imu: StateFlow<Imu?> = _imu.asStateFlow()

    val couplingAB: StateFlow<Coupling> get() = couplings[0]
    val couplingCD: StateFlow<Coupling> get() = couplings[1]

    // Latest sensor text per port, combined into the card's message field.
    private val sensorTexts = arrayOfNulls<String>(PORT_COUNT)

    init {
        connect(context)
    }

    fun setCouplingAB(coupling: Coupling) = setCoupling(0, coupling)

    fun setCouplingCD(coupling: Coupling) = setCoupling(1, coupling)

    override fun onPortChanged(port: Int, type: PortType) {
        if (type == PortType.ColorSensor) {
            // Mode 8 delivers colour and distance in one message.
            send(LegoProtocol.portInputFormatSetup(port.toByte(), COLOR_DISTANCE_MODE, 1))
        } else {
            setSensorText(port, null)
        }
    }

    override fun onPortValue(port: Int, value: ByteArray) {
        // 0: 0x45, 1: Port Index, 2..: sensor data
        when (port) {
            in 0 until PORT_COUNT -> parseColorDistance(port, value)
            PORT_TILT -> parseTilt(value)
            PORT_ACCELEROMETER -> parseAccelerometer(value)
        }
    }

    override fun onServiceReady() {
        send(LegoProtocol.portInputFormatSetup(PORT_TILT.toByte(), 0x00, TILT_DELTA))
        send(LegoProtocol.portInputFormatSetup(PORT_ACCELEROMETER.toByte(), 0x00, ACC_DELTA))
    }

    private fun parseColorDistance(port: Int, value: ByteArray) {
        if (ports.value[port].type != PortType.ColorSensor || value.size < 4) return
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
            s?.let { "${PortHub.portLetter(index)}: $it" }
        }
        setMessage(parts.joinToString("   "))
    }

    companion object {
        /** System type id of the Technic Hub in the advertising data. */
        private const val SYSTEM_TYPE_TECHNIC_HUB = 0x80

        const val PORT_COUNT = 4

        private const val PORT_ACCELEROMETER = 0x61
        private const val PORT_TILT = 0x63

        private const val COLOR_DISTANCE_MODE: Byte = 0x08
        private const val TILT_DELTA = 2 // degrees
        private const val ACC_DELTA = 200 // ≈ 0.05 g
        private const val ACC_PER_G = 4096f

        fun canConnect(scanResult: ScanResult): Boolean =
            PortHub.isHub(scanResult, SYSTEM_TYPE_TECHNIC_HUB)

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
