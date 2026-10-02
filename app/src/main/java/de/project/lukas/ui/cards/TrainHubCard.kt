package de.project.lukas.ui.cards

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.project.lukas.R
import de.project.lukas.model.Coupling
import de.project.lukas.model.DevicesManager
import de.project.lukas.model.HubLed
import de.project.lukas.model.TrainHub
import de.project.lukas.ui.RenameDialog
import de.project.lukas.ui.theme.LedOrange
import de.project.lukas.ui.theme.LightOrange
import de.project.lukas.ui.theme.LukasTheme
import de.project.lukas.ui.theme.MotorBlue
import de.project.lukas.ui.theme.MotorBlueDark

@Composable
fun TrainHubCard(device: TrainHub, viewModel: DevicesManager) {
    val name by device.name.collectAsStateWithLifecycle()
    val battery by device.battery.collectAsStateWithLifecycle()
    val message by device.message.collectAsStateWithLifecycle()
    val maxSpeed by device.maxSpeed.collectAsStateWithLifecycle()
    val couplingAB by device.couplingAB.collectAsStateWithLifecycle()
    val hubLedColor by device.hubLedColor.collectAsStateWithLifecycle()
    var showRename by remember { mutableStateOf(false) }

    TrainHubCardContent(
        name = name,
        battery = battery,
        message = message,
        maxSpeed = maxSpeed,
        couplingAB = couplingAB,
        hubLedColor = hubLedColor,
        onSlower = device::motorSlower,
        onStop = device::motorStop,
        onFaster = device::motorFaster,
        onDarker = device::lightDarker,
        onLightToggle = device::lightToggle,
        onBrighter = device::lightBrighter,
        onDisconnect = { viewModel.removeDevice(device) },
        onSwitchOff = { viewModel.switchOffDevice(device) },
        onRename = { showRename = true },
        onSetSpeedLimit = device::setSpeedLimit,
        onSetCouplingAB = device::setCouplingAB,
        onSetHubLedColor = device::setHubLedColor
    )

    if (showRename) {
        RenameDialog(
            current = name,
            onDismiss = { showRename = false },
            onConfirm = {
                device.rename(it)
                showRename = false
            }
        )
    }
}

@Composable
fun TrainHubCardContent(
    name: String,
    battery: Int,
    message: String,
    maxSpeed: Int,
    couplingAB: Coupling,
    hubLedColor: Int?,
    onSlower: () -> Unit,
    onStop: () -> Unit,
    onFaster: () -> Unit,
    onDarker: () -> Unit,
    onLightToggle: () -> Unit,
    onBrighter: () -> Unit,
    onDisconnect: () -> Unit,
    onSwitchOff: () -> Unit,
    onRename: () -> Unit,
    onSetSpeedLimit: (Int) -> Unit,
    onSetCouplingAB: (Coupling) -> Unit,
    onSetHubLedColor: (Int) -> Unit
) {
    DeviceCardFrame(
        typeLabel = stringResource(R.string.label_train),
        name = name,
        battery = battery,
        message = message,
        menu = { dismiss ->
            TrainHubMenu(
                maxSpeed = maxSpeed,
                couplingAB = couplingAB,
                hubLedColor = hubLedColor,
                dismiss = dismiss,
                onDisconnect = onDisconnect,
                onSwitchOff = onSwitchOff,
                onRename = onRename,
                onSetSpeedLimit = onSetSpeedLimit,
                onSetCouplingAB = onSetCouplingAB,
                onSetHubLedColor = onSetHubLedColor
            )
        }
    ) {
        CardButtonRow {
            CardButton(onSlower, MotorBlue, weight = 2f) {
                CardIcon(
                    R.drawable.ic_baseline_arrow_back_24,
                    stringResource(R.string.button_slower)
                )
            }
            CardButton(onStop, MotorBlueDark, weight = 1f) {
                CardIcon(R.drawable.ic_outline_stop_24, stringResource(R.string.button_stop))
            }
            CardButton(onFaster, MotorBlue, weight = 2f) {
                CardIcon(
                    R.drawable.ic_baseline_arrow_forward_24,
                    stringResource(R.string.button_faster)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        CardButtonRow {
            CardButton(onDarker, LightOrange, weight = 2f) {
                CardIcon(R.drawable.ic_baseline_remove_24, stringResource(R.string.button_darker))
            }
            CardButton(onLightToggle, LedOrange, weight = 1f) {
                CardIcon(
                    R.drawable.ic_outline_lightbulb_24,
                    stringResource(R.string.button_light_toggle)
                )
            }
            CardButton(onBrighter, LightOrange, weight = 2f) {
                CardIcon(R.drawable.ic_baseline_add_24, stringResource(R.string.button_brighter))
            }
        }
    }
}

/** Pages of the options menu; the sub pages replace the main list inside the same menu. */
private enum class TrainMenuPage { Main, CouplingAB, SpeedLimit, HubLight }

private val SPEED_LIMITS = listOf(100, 80, 60)

@Composable
private fun TrainHubMenu(
    maxSpeed: Int,
    couplingAB: Coupling,
    hubLedColor: Int?,
    dismiss: () -> Unit,
    onDisconnect: () -> Unit,
    onSwitchOff: () -> Unit,
    onRename: () -> Unit,
    onSetSpeedLimit: (Int) -> Unit,
    onSetCouplingAB: (Coupling) -> Unit,
    onSetHubLedColor: (Int) -> Unit
) {
    // Lives only while the menu is open, so it always reopens on the main page.
    var page by remember { mutableStateOf(TrainMenuPage.Main) }
    val back = { page = TrainMenuPage.Main }

    when (page) {
        TrainMenuPage.Main -> {
            DropdownMenuItem(text = { Text(stringResource(R.string.menu_disconnect)) }, onClick = {
                dismiss()
                onDisconnect()
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.menu_switchoff)) }, onClick = {
                dismiss()
                onSwitchOff()
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.rename)) }, onClick = {
                dismiss()
                onRename()
            })
            HorizontalDivider()
            SubmenuItem(
                label = stringResource(R.string.menu_couple_ab),
                value = couplingLabel(couplingAB),
                onClick = { page = TrainMenuPage.CouplingAB }
            )
            SubmenuItem(
                label = stringResource(R.string.menu_speed_limit),
                value = "$maxSpeed%",
                onClick = { page = TrainMenuPage.SpeedLimit }
            )
            SubmenuItem(
                label = stringResource(R.string.menu_hub_light),
                value = hubLedColor?.let { HubLed.COLORS[it] } ?: "",
                leadingColor = hubLedColor,
                onClick = { page = TrainMenuPage.HubLight }
            )
        }

        TrainMenuPage.CouplingAB -> {
            SubmenuHeader(stringResource(R.string.menu_couple_ab), back)
            // Both motors always run together on the Train Hub, so there is no "Off" here.
            listOf(Coupling.Same, Coupling.Mirrored).forEach { option ->
                OptionItem(couplingLabel(option), selected = option == couplingAB) {
                    dismiss()
                    onSetCouplingAB(option)
                }
            }
        }

        TrainMenuPage.SpeedLimit -> {
            SubmenuHeader(stringResource(R.string.menu_speed_limit), back)
            SPEED_LIMITS.forEach { limit ->
                OptionItem("$limit%", selected = limit == maxSpeed) {
                    dismiss()
                    onSetSpeedLimit(limit)
                }
            }
        }

        TrainMenuPage.HubLight -> {
            SubmenuHeader(stringResource(R.string.menu_hub_light), back)
            HubLed.COLORS.forEachIndexed { index, colorName ->
                OptionItem(colorName, selected = index == hubLedColor, leading = {
                    ColorDot(index)
                }) {
                    // Menu stays open so further colours can be tried right away.
                    onSetHubLedColor(index)
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 380)
@Composable
private fun TrainHubCardPreview() {
    LukasTheme {
        TrainHubCardContent(
            name = "Train Hub #1",
            battery = 87,
            message = "Blue (3)",
            maxSpeed = 100,
            couplingAB = Coupling.Same,
            hubLedColor = 3,
            onSlower = {}, onStop = {}, onFaster = {},
            onDarker = {}, onLightToggle = {}, onBrighter = {},
            onDisconnect = {}, onSwitchOff = {}, onRename = {},
            onSetSpeedLimit = {}, onSetCouplingAB = {}, onSetHubLedColor = {}
        )
    }
}

@Preview(showBackground = true, widthDp = 380)
@Composable
private fun TrainHubCardPreviewNoMessage() {
    LukasTheme {
        TrainHubCardContent(
            name = "Train Hub #1",
            battery = 87,
            message = "",
            maxSpeed = 60,
            couplingAB = Coupling.Mirrored,
            hubLedColor = null,
            onSlower = {}, onStop = {}, onFaster = {},
            onDarker = {}, onLightToggle = {}, onBrighter = {},
            onDisconnect = {}, onSwitchOff = {}, onRename = {},
            onSetSpeedLimit = {}, onSetCouplingAB = {}, onSetHubLedColor = {}
        )
    }
}
