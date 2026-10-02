package de.project.lukas.model

import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanResult
import android.content.Context
import android.util.Log
import de.project.lukas.model.PortHub.PortType
import de.project.lukas.utils.HexUtils
import de.project.lukas.utils.LegoProtocol

/**
 * A LEGO Powered Up train hub (88009) with the ports A and B.
 *
 * Ports, motors, lights and the coupling of A+B are handled by [PortHub]; this class adds the
 * colour sensor (88007), which stops the train at a blue mark, and shows the speed as message.
 * A+B start coupled in the same direction, so two motors drive together like a normal train.
 */
class TrainHub(context: Context, device: BluetoothDevice) :
    PortHub(device, PORT_COUNT, Coupling.Same) {

    private var lastColorTime = 0L // colour sensor must not trigger more than once per second

    val couplingAB get() = couplings[0]

    init {
        connect(context)
    }

    fun setCouplingAB(coupling: Coupling) = setCoupling(0, coupling)

    override fun onPortChanged(port: Int, type: PortType) {
        if (type == PortType.ColorSensor) {
            // value[1] = port, value[2] = colour, value[3] = distance, value[5] = nearfield
            send(LegoProtocol.activatePortMode(port.toByte()))
        }
    }

    override fun onPortValue(port: Int, value: ByteArray) {
        if (port < PORT_COUNT && ports.value[port].type == PortType.ColorSensor) parseColor(value)
    }

    /** "Speed: 40", or "A: 40   B: 20" for two separately controlled motors. */
    override fun onSpeedChanged() {
        val state = ports.value
        val motors = (0 until PORT_COUNT).filter {
            state[it].type == PortType.Motor && !isFollower(it)
        }
        setMessage(
            when (motors.size) {
                0 -> ""
                1 -> "Speed: ${state[motors[0]].speed}"
                else -> motors.joinToString("   ") {
                    "${PortHub.portLetter(it)}: ${state[it].speed}"
                }
            }
        )
    }

    private fun parseColor(value: ByteArray) {
        if (value.size < 3) return
        // Throttle: one colour bar generates several events.
        if (System.currentTimeMillis() < lastColorTime + 1000) return

        when (value[2].toInt() and 0xFF) {
            0x00 -> setMessage("") // Black
            0x03 -> {
                setMessage("Blue (${value[2]})")
                lastColorTime = System.currentTimeMillis()
            }
            0x05 -> {
                setMessage("Green (${value[2]})")
                lastColorTime = System.currentTimeMillis()
            }
            0x07 -> {
                setMessage("Yellow (${value[2]})")
                lastColorTime = System.currentTimeMillis()
            }
            0x09 -> {
                setMessage("Red (${value[2]})")
                lastColorTime = System.currentTimeMillis()
            }
            0x0A -> {
                setMessage("White (${value[2]})")
                lastColorTime = System.currentTimeMillis()
            }
            0xFF -> setMessage("") // sensor reports FF when no colour detected
        }

        Log.i("TrainHub", "ColorSensor=\t${HexUtils.byteToHexString(value)}")

        // Blue = stop the train automatically.
        if ((value[2].toInt() and 0xFF) == 0x03) {
            motorStop()
        }
    }

    companion object {
        /** System type id of the Train Hub in the advertising data (010 00001). */
        private const val SYSTEM_TYPE_TRAIN_HUB = 0x41

        const val PORT_COUNT = 2

        fun canConnect(scanResult: ScanResult): Boolean =
            PortHub.isHub(scanResult, SYSTEM_TYPE_TRAIN_HUB)
    }
}
