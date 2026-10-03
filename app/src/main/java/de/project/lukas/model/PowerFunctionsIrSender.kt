package de.project.lukas.model

import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * One LEGO Power Functions IR channel (1–4), driven like the remote 8879: the red and the blue
 * output each have a level from -7 to +7 (motor: direction and speed, light: brightness), which
 * the IR receiver 8884 keeps until the next command.
 *
 * The app does not send IR itself: every change goes by Bluetooth to the ESP32 with the IR diode
 * ([IrBridge]), always with both outputs, so both sides of a tracked vehicle start at the same
 * time and an unchanged output simply keeps its level.
 *
 * [Mode] decides what the two rows of the card (and the two remote controllers) do:
 * - [Mode.Separate]: top row = red output, bottom row = blue output
 * - [Mode.Synchronized]: one row drives both outputs together (e.g. both tracks)
 * - [Mode.Navigation]: top row = speed, bottom row = steering, for tracked vehicles. While driving,
 *   the outer track keeps the set speed and every steering step makes the inner track one step
 *   slower (down to running backwards at full lock). Standing still, steering turns on the spot.
 *   Positive steering slows the blue side, negative steering the red side.
 * The values of the rows are kept in [Levels] (red = top row, blue = bottom row).
 *
 * IR receivers cannot be found by a Bluetooth scan, so these devices are added from the app menu
 * and stored by [DevicesManager]. [address] is a stable id, independent of the channel.
 */
class PowerFunctionsIrSender(
    override val address: String,
    channel: Int,
    reversedRed: Boolean,
    reversedBlue: Boolean,
    mode: Mode,
    /** Sends one command through the connected [IrBridge]; false if none is ready. */
    private val transport: suspend (channel: Int, red: Int, blue: Int) -> Boolean,
    private val nameFor: (channel: Int) -> String,
    scope: CoroutineScope
) : Device() {

    /** The two rows of the card: red = top row, blue = bottom row (see [Mode]). */
    enum class Output { Red, Blue }

    enum class Mode { Separate, Synchronized, Navigation }

    data class Levels(val red: Int = 0, val blue: Int = 0) {
        operator fun get(output: Output) = if (output == Output.Red) red else blue

        fun with(output: Output, level: Int) =
            if (output == Output.Red) copy(red = level) else copy(blue = level)
    }

    private val _channel = MutableStateFlow(channel)
    val channel: StateFlow<Int> = _channel.asStateFlow()

    private val _levels = MutableStateFlow(Levels())
    val levels: StateFlow<Levels> = _levels.asStateFlow()

    private val _mode = MutableStateFlow(mode)
    val mode: StateFlow<Mode> = _mode.asStateFlow()

    private val _reversedRed = MutableStateFlow(reversedRed)
    val reversedRed: StateFlow<Boolean> = _reversedRed.asStateFlow()

    private val _reversedBlue = MutableStateFlow(reversedBlue)
    val reversedBlue: StateFlow<Boolean> = _reversedBlue.asStateFlow()

    /** True if the last command could not be sent (e.g. no IR sender connected). */
    private val _sendFailed = MutableStateFlow(false)
    val sendFailed: StateFlow<Boolean> = _sendFailed.asStateFlow()

    /** One remote controller per row, so a LEGO remote can drive it (see [Mode]). */
    val controllers: List<RemoteController> =
        Output.entries.map { IrOutputController(this, it) }

    private data class Command(val channel: Int, val red: Int, val blue: Int)

    private val commands = Channel<Command>(Channel.UNLIMITED)

    init {
        setName(nameFor(channel))
        scope.launch {
            for (first in commands) {
                // Several presses while a call is still running: only the newest one per channel
                // has to be sent, the receiver only cares about the latest levels.
                var command = first
                while (true) {
                    val next = commands.tryReceive().getOrNull() ?: break
                    if (next.channel != command.channel) transmit(command)
                    command = next
                }
                transmit(command)
            }
        }
    }

    /** + of a row: faster, brighter or (navigation, bottom row) steer more to the "+" side. */
    fun faster(output: Output) = change(output) { (it + 1).coerceAtMost(MAX_LEVEL) }

    fun slower(output: Output) = change(output) { (it - 1).coerceAtLeast(-MAX_LEVEL) }

    /**
     * Middle button of a card row: stop, or (navigation, bottom row) drive straight on.
     * In navigation mode the stop of the speed row stops the whole vehicle (steering too).
     * Always sends, even at 0: pressing it again repeats the command if IR was missed.
     */
    fun stop(output: Output) {
        if (_mode.value == Mode.Navigation && output == Output.Red) stopAll() else change(output) { 0 }
    }

    /**
     * Red button of a LEGO remote: in "synchronize" and "navigation" mode it always stops both
     * motors at once, whichever side of the remote it is pressed on.
     */
    fun remoteStop(output: Output) {
        if (_mode.value == Mode.Separate) stop(output) else stopAll()
    }

    /** Navigation mode: steering back to 0, the speed stays. */
    fun straightOn() {
        if (_mode.value == Mode.Navigation) change(Output.Blue) { 0 }
    }

    /** Switching the mode stops the vehicle, so nothing suddenly drives off. */
    fun setMode(newMode: Mode) {
        if (newMode == _mode.value) return
        _mode.value = newMode
        stopAll()
    }

    fun stopAll() {
        _levels.value = Levels()
        queue()
    }

    fun isReversed(output: Output): Boolean =
        if (output == Output.Red) _reversedRed.value else _reversedBlue.value

    /** "Reverse direction": + is always "faster forwards", even for a motor built in backwards. */
    fun toggleReversed(output: Output) {
        if (output == Output.Red) _reversedRed.update { !it } else _reversedBlue.update { !it }
        queue()
    }

    /** Moves to another channel: the old one is stopped first, the new one starts at 0. */
    fun setChannel(newChannel: Int) {
        val old = _channel.value
        if (newChannel == old) return
        commands.trySend(Command(old, 0, 0))
        _levels.value = Levels()
        _channel.value = newChannel
        setName(nameFor(newChannel))
        queue()
    }

    private fun change(output: Output, newLevel: (Int) -> Int) {
        // Synchronized: there is only one row, both remote sides drive it.
        val row = if (_mode.value == Mode.Synchronized) Output.Red else output
        _levels.update { it.with(row, newLevel(it[row])) }
        queue()
    }

    private fun queue() {
        val rows = _levels.value
        var red: Int
        var blue: Int
        when (_mode.value) {
            Mode.Separate -> {
                red = rows.red
                blue = rows.blue
            }
            Mode.Synchronized -> {
                red = rows.red
                blue = rows.red
            }
            Mode.Navigation -> {
                val speed = rows.red
                val steering = rows.blue
                if (speed == 0) {
                    // Standing still: turn on the spot, both tracks in opposite directions.
                    red = steering
                    blue = -steering
                } else {
                    // Driving: the outer track keeps the speed, the inner one gets one step
                    // slower per steering step, at most down to the speed backwards.
                    val slower = minOf(abs(steering), 2 * abs(speed))
                    val inner = speed - speed.sign * slower
                    if (steering >= 0) {
                        red = speed
                        blue = inner
                    } else {
                        red = inner
                        blue = speed
                    }
                }
            }
        }
        if (_reversedRed.value) red = -red
        if (_reversedBlue.value) blue = -blue
        commands.trySend(Command(_channel.value, red, blue))
    }

    private suspend fun transmit(command: Command) {
        _sendFailed.value = !transport(command.channel, command.red, command.blue)
    }

    /** Removing the card stops both outputs; queued commands are still sent. */
    override fun disconnect() {
        stopAll()
        commands.close()
    }

    override fun switchOff() = disconnect()

    companion object {
        const val MAX_LEVEL = 7
        const val CHANNEL_COUNT = 4
    }
}
