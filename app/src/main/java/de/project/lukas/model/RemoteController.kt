package de.project.lukas.model

import kotlinx.coroutines.flow.StateFlow

/**
 * Strategy that maps a physical remote's three buttons (up / down / middle) onto an action on a
 * target device. This is what makes the app a mediator: a remote can drive any connected device.
 */
interface RemoteController {
    fun up(remote: Remote)
    fun down(remote: Remote)
    fun middle(remote: Remote)

    /** Green button in the middle of the remote; acts on both sides' devices. */
    fun green(remote: Remote) {}

    /**
     * Colour of the target hub's status light, if it has one. The remote mirrors it on its own
     * LED, so you can see at a glance which hub it drives.
     */
    val ledColor: StateFlow<Int?>? get() = null

    /** Snapshot label for the selection dropdowns. */
    val displayName: String

    companion object {
        val Noop: RemoteController = NoopController
    }
}

/** Does nothing; used when a remote button is unbound. */
object NoopController : RemoteController {
    override fun up(remote: Remote) {}
    override fun down(remote: Remote) {}
    override fun middle(remote: Remote) {}
    override val displayName: String get() = "None"
}

class BaseMotorController(private val device: TrainBase) : RemoteController {
    override fun up(remote: Remote) = device.motorFaster()
    override fun down(remote: Remote) = device.motorSlower()
    override fun middle(remote: Remote) = device.motorStop()
    override val displayName: String get() = "Motor ${device.name.value}"
}

class BaseLightController(private val device: TrainBase) : RemoteController {
    override fun up(remote: Remote) {}
    override fun down(remote: Remote) {}
    override fun middle(remote: Remote) = device.setLedColorHub()
    override val displayName: String get() = "Light ${device.name.value}"
}

/**
 * Drives one port of a Train or Technic hub: motor speed or light brightness, whatever is
 * plugged in. For a coupled pair the remote drives both ports together.
 */
class PortController(val device: PortHub, val port: Int) : RemoteController {
    private val type get() = device.ports.value[port].type

    override val ledColor: StateFlow<Int?> get() = device.hubLedColor

    override fun up(remote: Remote) = when (type) {
        PortHub.PortType.Light -> device.lightBrighter(port)
        else -> device.motorFaster(port)
    }

    override fun down(remote: Remote) = when (type) {
        PortHub.PortType.Light -> device.lightDarker(port)
        else -> device.motorSlower(port)
    }

    override fun middle(remote: Remote) = when (type) {
        PortHub.PortType.Light -> device.lightOff(port)
        else -> device.motorStop(port)
    }

    /** e.g. "Motor Kran A", "Motor Zug A+B" or "Light Kran C"; "Port" while nothing is plugged in. */
    override val displayName: String
        get() {
            val kind = when (type) {
                PortHub.PortType.Motor -> "Motor"
                PortHub.PortType.Light -> "Light"
                else -> "Port"
            }
            return "$kind ${device.name.value} ${device.portLabel(port)}"
        }
}

/** Drives one row of a LEGO Power Functions IR channel card: an output, speed or steering. */
class IrOutputController(
    private val device: PowerFunctionsIrSender,
    private val output: PowerFunctionsIrSender.Output
) : RemoteController {
    override fun up(remote: Remote) = device.faster(output)
    override fun down(remote: Remote) = device.slower(output)
    override fun middle(remote: Remote) = device.remoteStop(output)

    /** Navigation mode: straight on (steering back to 0), speed stays. */
    override fun green(remote: Remote) = device.straightOn()

    /** Short, so it fits the remote card: e.g. "IR 1 red", "IR 1 both", "IR 1 speed" */
    override val displayName: String
        get() {
            val top = output == PowerFunctionsIrSender.Output.Red
            val role = when (device.mode.value) {
                PowerFunctionsIrSender.Mode.Separate -> if (top) "red" else "blue"
                PowerFunctionsIrSender.Mode.Synchronized -> "both"
                PowerFunctionsIrSender.Mode.Navigation -> if (top) "speed" else "steering"
            }
            return "IR ${device.channel.value} $role"
        }
}

class SwitchController(private val device: Switch) : RemoteController {
    override fun up(remote: Remote) = device.toggle1()
    override fun down(remote: Remote) = device.toggle2()
    override fun middle(remote: Remote) {}
    override val displayName: String get() = "Switch ${device.name.value}"
}
