package de.project.lukas.ui.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.project.lukas.R
import de.project.lukas.model.DevicesManager
import de.project.lukas.model.PowerFunctionsIrSender
import de.project.lukas.model.PowerFunctionsIrSender.Mode
import de.project.lukas.model.PowerFunctionsIrSender.Output
import de.project.lukas.ui.theme.IrBlue
import de.project.lukas.ui.theme.IrBlueDark
import de.project.lukas.ui.theme.IrChannelColors
import de.project.lukas.ui.theme.IrRed
import de.project.lukas.ui.theme.IrRedDark
import de.project.lukas.ui.theme.LukasTheme

@Composable
fun PowerFunctionsIrSenderCard(
    device: PowerFunctionsIrSender,
    bridgeConnected: Boolean,
    viewModel: DevicesManager
) {
    val name by device.name.collectAsStateWithLifecycle()
    val channel by device.channel.collectAsStateWithLifecycle()
    val levels by device.levels.collectAsStateWithLifecycle()
    val mode by device.mode.collectAsStateWithLifecycle()
    val reversedRed by device.reversedRed.collectAsStateWithLifecycle()
    val reversedBlue by device.reversedBlue.collectAsStateWithLifecycle()
    val sendFailed by device.sendFailed.collectAsStateWithLifecycle()

    PowerFunctionsIrSenderCardContent(
        name = name,
        channel = channel,
        levels = levels,
        mode = mode,
        reversedRed = reversedRed,
        reversedBlue = reversedBlue,
        bridgeConnected = bridgeConnected,
        sendFailed = sendFailed,
        // Read when the menu opens, so it always reflects the other cards' channels.
        freeChannels = { viewModel.freeIrChannels(except = device) },
        onSlower = device::slower,
        onStop = device::stop,
        onFaster = device::faster,
        onSetChannel = { viewModel.setIrChannel(device, it) },
        onSetMode = { viewModel.setIrMode(device, it) },
        onToggleReversed = { viewModel.toggleIrReversed(device, it) },
        onRemove = { viewModel.removeDevice(device) },
        onMoveUp = { viewModel.moveDevice(device, -1) },
        onMoveDown = { viewModel.moveDevice(device, 1) }
    )
}

@Composable
fun PowerFunctionsIrSenderCardContent(
    name: String,
    channel: Int,
    levels: PowerFunctionsIrSender.Levels,
    mode: Mode,
    reversedRed: Boolean,
    reversedBlue: Boolean,
    bridgeConnected: Boolean,
    sendFailed: Boolean,
    freeChannels: () -> List<Int>,
    onSlower: (Output) -> Unit,
    onStop: (Output) -> Unit,
    onFaster: (Output) -> Unit,
    onSetChannel: (Int) -> Unit,
    onSetMode: (Mode) -> Unit,
    onToggleReversed: (Output) -> Unit,
    onRemove: () -> Unit,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {}
) {
    val problemMessage = when {
        !bridgeConnected -> stringResource(R.string.ir_no_bridge)
        sendFailed -> stringResource(R.string.ir_send_failed)
        else -> null
    }

    DeviceCardFrame(
        typeLabel = stringResource(R.string.label_ir),
        typeLeading = { ChannelDot(channel, size = 18) },
        badge = stringResource(
            when (mode) {
                Mode.Separate -> R.string.ir_mode_short_normal
                Mode.Synchronized -> R.string.ir_mode_short_sync
                Mode.Navigation -> R.string.ir_mode_short_nav
            }
        ),
        name = name,
        battery = null, // IR has no feedback, so there is no battery value
        message = null,
        info = if (problemMessage != null) {
            {
                Text(
                    text = problemMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFB71C1C)
                )
            }
        } else {
            null
        },
        menu = { dismiss ->
            IrSenderMenu(
                channel = channel,
                mode = mode,
                reversedRed = reversedRed,
                reversedBlue = reversedBlue,
                freeChannels = freeChannels,
                dismiss = dismiss,
                onSetChannel = onSetChannel,
                onSetMode = onSetMode,
                onToggleReversed = onToggleReversed,
                onRemove = onRemove,
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown
            )
        }
    ) {
        // Separate: red row + blue row. Synchronize motors: one row for both outputs.
        // Navigation: speed row + steering row (left / straight on / right).
        val rows = if (mode == Mode.Synchronized) listOf(Output.Red) else Output.entries
        rows.forEachIndexed { index, output ->
            if (index > 0) Spacer(Modifier.height(6.dp))
            val (light, dark) = if (output == Output.Red) IrRed to IrRedDark else IrBlue to IrBlueDark
            val steering = mode == Mode.Navigation && output == Output.Blue
            CardButtonRow {
                Text(
                    text = if (steering) steeringLabel(levels[output]) else levelLabel(levels[output]),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(36.dp)
                )
                if (steering) {
                    CardButton({ onSlower(output) }, light, weight = 2f) {
                        CardIcon(R.drawable.ic_baseline_arrow_back_24, stringResource(R.string.button_left))
                    }
                    CardButton({ onStop(output) }, dark, weight = 1f) {
                        CardIcon(R.drawable.ic_baseline_arrow_upward_24, stringResource(R.string.button_straight))
                    }
                    CardButton({ onFaster(output) }, light, weight = 2f) {
                        CardIcon(R.drawable.ic_baseline_arrow_forward_24, stringResource(R.string.button_right))
                    }
                } else {
                    CardButton({ onSlower(output) }, light, weight = 2f) {
                        CardIcon(R.drawable.ic_baseline_remove_24, stringResource(R.string.button_slower))
                    }
                    CardButton({ onStop(output) }, dark, weight = 1f) {
                        CardIcon(R.drawable.ic_outline_stop_24, stringResource(R.string.button_stop))
                    }
                    CardButton({ onFaster(output) }, light, weight = 2f) {
                        CardIcon(R.drawable.ic_baseline_add_24, stringResource(R.string.button_faster))
                    }
                }
            }
        }
    }
}

/** "+3", "0", "−2" (with a real minus sign, same width as the plus). */
private fun levelLabel(level: Int): String = when {
    level > 0 -> "+$level"
    level < 0 -> "−${-level}"
    else -> "0"
}

/** Steering in navigation mode: "◀2", "0", "▶3". */
private fun steeringLabel(level: Int): String = when {
    level > 0 -> "\u25B6$level"
    level < 0 -> "\u25C0${-level}"
    else -> "0"
}

/** Round marker in the fixed colour of an IR channel (1-4). */
@Composable
internal fun ChannelDot(channel: Int, size: Int = 16) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(IrChannelColors.getOrElse(channel - 1) { Color.Gray })
            .border(1.dp, Color(0xFF9E9E9E), CircleShape)
    )
}

private enum class IrMenuPage { Main, Channel, Mode }

@Composable
private fun modeLabel(mode: Mode): String = stringResource(
    when (mode) {
        Mode.Separate -> R.string.ir_mode_separate
        Mode.Synchronized -> R.string.ir_mode_sync
        Mode.Navigation -> R.string.ir_mode_navigation
    }
)

@Composable
private fun IrSenderMenu(
    channel: Int,
    mode: Mode,
    reversedRed: Boolean,
    reversedBlue: Boolean,
    freeChannels: () -> List<Int>,
    dismiss: () -> Unit,
    onSetChannel: (Int) -> Unit,
    onSetMode: (Mode) -> Unit,
    onToggleReversed: (Output) -> Unit,
    onRemove: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    var page by remember { mutableStateOf(IrMenuPage.Main) }

    when (page) {
        IrMenuPage.Main -> {
            SubmenuItem(
                label = stringResource(R.string.menu_ir_channel),
                value = channel.toString(),
                onClick = { page = IrMenuPage.Channel }
            )
            SubmenuItem(
                label = stringResource(R.string.menu_ir_mode),
                value = modeLabel(mode),
                onClick = { page = IrMenuPage.Mode }
            )
            // Menu stays open, so both outputs can be switched in one go.
            OptionItem(stringResource(R.string.menu_ir_reverse_red), selected = reversedRed) {
                onToggleReversed(Output.Red)
            }
            OptionItem(stringResource(R.string.menu_ir_reverse_blue), selected = reversedBlue) {
                onToggleReversed(Output.Blue)
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text(stringResource(R.string.menu_remove)) }, onClick = {
                dismiss()
                onRemove()
            })
            MoveMenuItems(onMoveUp, onMoveDown)
        }

        IrMenuPage.Mode -> {
            SubmenuHeader(stringResource(R.string.menu_ir_mode)) { page = IrMenuPage.Main }
            Mode.entries.forEach { option ->
                OptionItem(modeLabel(option), selected = option == mode) {
                    dismiss()
                    onSetMode(option)
                }
            }
        }

        IrMenuPage.Channel -> {
            SubmenuHeader(stringResource(R.string.menu_ir_channel)) { page = IrMenuPage.Main }
            // Only channels not taken by another IR card (plus the own one).
            freeChannels().forEach { option ->
                OptionItem(
                    label = stringResource(R.string.ir_channel_name, option),
                    selected = option == channel,
                    leading = { ChannelDot(option) }
                ) {
                    dismiss()
                    onSetChannel(option)
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 380)
@Composable
private fun PowerFunctionsIrSenderCardPreview() {
    LukasTheme {
        PowerFunctionsIrSenderCardContent(
            name = "Channel 1",
            channel = 1,
            levels = PowerFunctionsIrSender.Levels(red = 3, blue = -2),
            mode = Mode.Separate,
            reversedRed = false,
            reversedBlue = true,
            bridgeConnected = true,
            sendFailed = false,
            freeChannels = { listOf(1, 2, 3, 4) },
            onSlower = {}, onStop = {}, onFaster = {},
            onSetChannel = {}, onSetMode = {}, onToggleReversed = {}, onRemove = {}
        )
    }
}

@Preview(showBackground = true, widthDp = 380)
@Composable
private fun PowerFunctionsIrSenderCardProblemPreview() {
    LukasTheme {
        PowerFunctionsIrSenderCardContent(
            name = "Channel 3",
            channel = 3,
            levels = PowerFunctionsIrSender.Levels(red = 4, blue = 2),
            mode = Mode.Navigation,
            reversedRed = false,
            reversedBlue = false,
            bridgeConnected = false,
            sendFailed = false,
            freeChannels = { listOf(3) },
            onSlower = {}, onStop = {}, onFaster = {},
            onSetChannel = {}, onSetMode = {}, onToggleReversed = {}, onRemove = {}
        )
    }
}
