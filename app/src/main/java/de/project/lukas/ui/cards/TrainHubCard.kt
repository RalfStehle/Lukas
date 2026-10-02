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
import de.project.lukas.model.PortHub.PortState
import de.project.lukas.model.PortHub.PortType
import de.project.lukas.model.TrainHub
import de.project.lukas.ui.RenameDialog
import de.project.lukas.ui.theme.LukasTheme

@Composable
fun TrainHubCard(device: TrainHub, viewModel: DevicesManager) {
    val name by device.name.collectAsStateWithLifecycle()
    val battery by device.battery.collectAsStateWithLifecycle()
    val message by device.message.collectAsStateWithLifecycle()
    val ports by device.ports.collectAsStateWithLifecycle()
    val maxSpeed by device.maxSpeed.collectAsStateWithLifecycle()
    val couplingAB by device.couplingAB.collectAsStateWithLifecycle()
    val hubLedColor by device.hubLedColor.collectAsStateWithLifecycle()
    var showRename by remember { mutableStateOf(false) }

    TrainHubCardContent(
        name = name,
        battery = battery,
        message = message,
        ports = ports,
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
        onMoveUp = { viewModel.moveDevice(device, -1) },
        onMoveDown = { viewModel.moveDevice(device, 1) },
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
    ports: List<PortState>,
    maxSpeed: Int,
    couplingAB: Coupling,
    hubLedColor: Int?,
    onSlower: (port: Int) -> Unit,
    onStop: (port: Int) -> Unit,
    onFaster: (port: Int) -> Unit,
    onDarker: (port: Int) -> Unit,
    onLightToggle: (port: Int) -> Unit,
    onBrighter: (port: Int) -> Unit,
    onDisconnect: () -> Unit,
    onSwitchOff: () -> Unit,
    onRename: () -> Unit,
    onSetSpeedLimit: (Int) -> Unit,
    onSetCouplingAB: (Coupling) -> Unit,
    onSetHubLedColor: (Int) -> Unit,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {}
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
                onSetHubLedColor = onSetHubLedColor,
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown
            )
        }
    ) {
        // One row per port (or one for a coupled pair), same button widths as before and
        // without labels: blue rows are motors, orange rows are lights, top row is port A.
        val rows = portRows(ports, listOf(couplingAB)).filter {
            it.state.type == PortType.Motor || it.state.type == PortType.Light
        }
        if (rows.isEmpty()) NoPortsWarning()
        rows.forEachIndexed { index, row ->
            if (index > 0) Spacer(Modifier.height(6.dp))
            CardButtonRow {
                PortButtons(
                    type = row.state.type,
                    sideWeight = 2f,
                    middleWeight = 1f,
                    onSlower = { onSlower(row.port) },
                    onStop = { onStop(row.port) },
                    onFaster = { onFaster(row.port) },
                    onDarker = { onDarker(row.port) },
                    onLightToggle = { onLightToggle(row.port) },
                    onBrighter = { onBrighter(row.port) }
                )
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
    onSetHubLedColor: (Int) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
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
            MoveMenuItems(onMoveUp, onMoveDown)
        }

        TrainMenuPage.CouplingAB -> {
            SubmenuHeader(stringResource(R.string.menu_couple_ab), back)
            Coupling.entries.forEach { option ->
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
            message = "A: 40   B: 0",
            ports = listOf(
                PortState(type = PortType.Motor, deviceId = 0x02, speed = 40),
                PortState(type = PortType.Light, deviceId = 0x08, brightness = 100)
            ),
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
private fun TrainHubCardCoupledPreview() {
    LukasTheme {
        TrainHubCardContent(
            name = "Train Hub #1",
            battery = 87,
            message = "Speed: 60",
            ports = listOf(
                PortState(type = PortType.Motor, deviceId = 0x02, speed = 60),
                PortState(type = PortType.Motor, deviceId = 0x02, speed = -60)
            ),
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

@Preview(showBackground = true, widthDp = 380)
@Composable
private fun TrainHubCardNoPortsPreview() {
    LukasTheme {
        TrainHubCardContent(
            name = "Train Hub #1",
            battery = 100,
            message = "",
            ports = List(TrainHub.PORT_COUNT) { PortState() },
            maxSpeed = 100,
            couplingAB = Coupling.Same,
            hubLedColor = null,
            onSlower = {}, onStop = {}, onFaster = {},
            onDarker = {}, onLightToggle = {}, onBrighter = {},
            onDisconnect = {}, onSwitchOff = {}, onRename = {},
            onSetSpeedLimit = {}, onSetCouplingAB = {}, onSetHubLedColor = {}
        )
    }
}
