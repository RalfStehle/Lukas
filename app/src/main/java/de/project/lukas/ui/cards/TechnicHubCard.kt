package de.project.lukas.ui.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.project.lukas.R
import de.project.lukas.model.Coupling
import de.project.lukas.model.DevicesManager
import de.project.lukas.model.HubLed
import de.project.lukas.model.TechnicHub
import de.project.lukas.model.TechnicHub.PortState
import de.project.lukas.model.TechnicHub.PortType
import de.project.lukas.ui.RenameDialog
import de.project.lukas.ui.theme.LedOrange
import de.project.lukas.ui.theme.LightOrange
import de.project.lukas.ui.theme.LukasTheme
import de.project.lukas.ui.theme.MotorBlue
import de.project.lukas.ui.theme.MotorBlueDark
import java.util.Locale

@Composable
fun TechnicHubCard(device: TechnicHub, viewModel: DevicesManager) {
    val name by device.name.collectAsStateWithLifecycle()
    val battery by device.battery.collectAsStateWithLifecycle()
    val message by device.message.collectAsStateWithLifecycle()
    val imu by device.imu.collectAsStateWithLifecycle()
    val ports by device.ports.collectAsStateWithLifecycle()
    val couplingAB by device.couplingAB.collectAsStateWithLifecycle()
    val couplingCD by device.couplingCD.collectAsStateWithLifecycle()
    val hubLedColor by device.hubLedColor.collectAsStateWithLifecycle()
    var showRename by remember { mutableStateOf(false) }

    TechnicHubCardContent(
        name = name,
        battery = battery,
        message = message,
        imu = imu,
        ports = ports,
        couplingAB = couplingAB,
        couplingCD = couplingCD,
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
        onSetCouplingAB = device::setCouplingAB,
        onSetCouplingCD = device::setCouplingCD,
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
fun TechnicHubCardContent(
    name: String,
    battery: Int,
    message: String,
    imu: TechnicHub.Imu?,
    ports: List<PortState>,
    couplingAB: Coupling,
    couplingCD: Coupling,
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
    onSetCouplingAB: (Coupling) -> Unit,
    onSetCouplingCD: (Coupling) -> Unit,
    onSetHubLedColor: (Int) -> Unit
) {
    DeviceCardFrame(
        typeLabel = stringResource(R.string.label_technic),
        name = name,
        battery = battery,
        message = message,
        menu = { dismiss ->
            TechnicHubMenu(
                couplingAB = couplingAB,
                couplingCD = couplingCD,
                hubLedColor = hubLedColor,
                dismiss = dismiss,
                onDisconnect = onDisconnect,
                onSwitchOff = onSwitchOff,
                onRename = onRename,
                onSetCouplingAB = onSetCouplingAB,
                onSetCouplingCD = onSetCouplingCD,
                onSetHubLedColor = onSetHubLedColor
            )
        },
        info = {
            InfoRow(
                label = stringResource(R.string.label_tilt),
                value = imu?.let { "X ${it.tiltX}°   Y ${it.tiltY}°   Z ${it.tiltZ}°" } ?: "–"
            )
            Spacer(Modifier.height(2.dp))
            InfoRow(
                label = stringResource(R.string.label_accel),
                value = imu?.let { "X ${g(it.accX)}   Y ${g(it.accY)}   Z ${g(it.accZ)} g" } ?: "–"
            )
        }
    ) {
        val rows = portRows(ports, couplingAB, couplingCD)
        rows.forEachIndexed { index, row ->
            if (index > 0) Spacer(Modifier.height(6.dp))
            PortRow(
                row = row,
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

// Port row proportions: a narrower label column leaves room for wide -/+ buttons, while the
// middle button keeps about the width of the TrainHub's middle button.
private const val LABEL_WEIGHT = 1f
private const val BUTTONS_WEIGHT = 5f
private const val SIDE_BUTTON_WEIGHT = 1.7f
private const val MIDDLE_BUTTON_WEIGHT = 1f

/** One visible control row: a single port, or a coupled pair (controlled via its first port). */
private data class PortRowSpec(val port: Int, val label: String, val state: PortState)

private fun portRows(ports: List<PortState>, couplingAB: Coupling, couplingCD: Coupling) =
    buildList {
        for ((first, coupling) in listOf(
            TechnicHub.PORT_A to couplingAB,
            TechnicHub.PORT_C to couplingCD
        )) {
            val second = first + 1
            val letters = "${TechnicHub.portLetter(first)}+${TechnicHub.portLetter(second)}"
            // A light next to a motor is never coupled (see TechnicHub.canCouple).
            val active = if (TechnicHub.canCouple(
                    ports[first],
                    ports[second]
                )
            ) {
                coupling
            } else {
                Coupling.Off
            }
            when (active) {
                Coupling.Off -> {
                    add(PortRowSpec(first, TechnicHub.portLetter(first).toString(), ports[first]))
                    add(
                        PortRowSpec(second, TechnicHub.portLetter(second).toString(), ports[second])
                    )
                }
                else -> {
                    // Show the leader's state; if only the second port is used, take its type.
                    val state = if (ports[first].type == PortType.None) {
                        ports[first].copy(
                            type = ports[second].type,
                            deviceId = ports[second].deviceId
                        )
                    } else {
                        ports[first]
                    }
                    val label = if (active == Coupling.Mirrored) "$letters ⇄" else letters
                    add(PortRowSpec(first, label, state))
                }
            }
        }
    }

@Composable
private fun PortRow(
    row: PortRowSpec,
    onSlower: () -> Unit,
    onStop: () -> Unit,
    onFaster: () -> Unit,
    onDarker: () -> Unit,
    onLightToggle: () -> Unit,
    onBrighter: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(LABEL_WEIGHT)) {
            Text(row.label, fontWeight = FontWeight.Medium)
            Text(
                text = portDescription(row.state),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = Color(0xFF616161)
            )
        }
        Row(
            modifier = Modifier.weight(BUTTONS_WEIGHT),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (row.state.type) {
                PortType.Motor -> {
                    CardButton(onSlower, MotorBlue, weight = SIDE_BUTTON_WEIGHT) {
                        CardIcon(
                            R.drawable.ic_baseline_arrow_back_24,
                            stringResource(R.string.button_slower)
                        )
                    }
                    CardButton(onStop, MotorBlueDark, weight = MIDDLE_BUTTON_WEIGHT) {
                        CardIcon(
                            R.drawable.ic_outline_stop_24,
                            stringResource(R.string.button_stop)
                        )
                    }
                    CardButton(onFaster, MotorBlue, weight = SIDE_BUTTON_WEIGHT) {
                        CardIcon(
                            R.drawable.ic_baseline_arrow_forward_24,
                            stringResource(R.string.button_faster)
                        )
                    }
                }
                PortType.Light -> {
                    CardButton(onDarker, LightOrange, weight = SIDE_BUTTON_WEIGHT) {
                        CardIcon(
                            R.drawable.ic_baseline_remove_24,
                            stringResource(R.string.button_darker)
                        )
                    }
                    CardButton(onLightToggle, LedOrange, weight = MIDDLE_BUTTON_WEIGHT) {
                        CardIcon(
                            R.drawable.ic_outline_lightbulb_24,
                            stringResource(R.string.button_light_toggle)
                        )
                    }
                    CardButton(onBrighter, LightOrange, weight = SIDE_BUTTON_WEIGHT) {
                        CardIcon(
                            R.drawable.ic_baseline_add_24,
                            stringResource(R.string.button_brighter)
                        )
                    }
                }
                else -> Unit // sensors show their values in the message field; empty ports have no controls
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row {
        Text(label, modifier = Modifier.weight(1f))
        Text(value, modifier = Modifier.weight(2f), style = MaterialTheme.typography.bodyMedium)
    }
}

// ---- Options menu ------------------------------------------------------------------------------

/** Pages of the options menu; the sub pages replace the main list inside the same menu. */
private enum class MenuPage { Main, CouplingAB, CouplingCD, HubLight }

@Composable
private fun TechnicHubMenu(
    couplingAB: Coupling,
    couplingCD: Coupling,
    hubLedColor: Int?,
    dismiss: () -> Unit,
    onDisconnect: () -> Unit,
    onSwitchOff: () -> Unit,
    onRename: () -> Unit,
    onSetCouplingAB: (Coupling) -> Unit,
    onSetCouplingCD: (Coupling) -> Unit,
    onSetHubLedColor: (Int) -> Unit
) {
    // Lives only while the menu is open, so it always reopens on the main page.
    var page by remember { mutableStateOf(MenuPage.Main) }
    val back = { page = MenuPage.Main }

    when (page) {
        MenuPage.Main -> {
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
                onClick = { page = MenuPage.CouplingAB }
            )
            SubmenuItem(
                label = stringResource(R.string.menu_couple_cd),
                value = couplingLabel(couplingCD),
                onClick = { page = MenuPage.CouplingCD }
            )
            SubmenuItem(
                label = stringResource(R.string.menu_hub_light),
                value = hubLedColor?.let { HubLed.COLORS[it] } ?: "",
                leadingColor = hubLedColor,
                onClick = { page = MenuPage.HubLight }
            )
        }

        MenuPage.CouplingAB, MenuPage.CouplingCD -> {
            val isAB = page == MenuPage.CouplingAB
            val current = if (isAB) couplingAB else couplingCD
            SubmenuHeader(
                stringResource(if (isAB) R.string.menu_couple_ab else R.string.menu_couple_cd),
                back
            )
            Coupling.entries.forEach { option ->
                OptionItem(couplingLabel(option), selected = option == current) {
                    dismiss()
                    if (isAB) onSetCouplingAB(option) else onSetCouplingCD(option)
                }
            }
        }

        MenuPage.HubLight -> {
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

private fun portDescription(state: PortState): String = when (state.type) {
    PortType.None -> "–"
    PortType.Motor -> if (state.speed == 0) "Motor" else "Motor ${state.speed}"
    PortType.Light -> if (state.brightness == 0) "Light off" else "Light ${state.brightness}%"
    PortType.ColorSensor -> "Sensor"
    PortType.Unknown -> String.format(Locale.ROOT, "Device 0x%02X", state.deviceId)
}

private fun g(value: Float): String = String.format(Locale.ROOT, "%.2f", value)

// ---- Previews ----------------------------------------------------------------------------------

private val samplePorts = listOf(
    PortState(type = PortType.Motor, deviceId = 0x2E, speed = 40),
    PortState(type = PortType.Light, deviceId = 0x08, brightness = 75),
    PortState(type = PortType.ColorSensor, deviceId = 0x25),
    PortState()
)

@Composable
private fun PreviewCard(couplingAB: Coupling, couplingCD: Coupling, ports: List<PortState>) {
    TechnicHubCardContent(
        name = "Technic Hub",
        battery = 92,
        message = "C: Blue · 4 cm",
        imu = TechnicHub.Imu(
            tiltX = 3,
            tiltY = -12,
            tiltZ = 87,
            accX = 0.01f,
            accY = -0.2f,
            accZ = 0.98f
        ),
        ports = ports,
        couplingAB = couplingAB,
        couplingCD = couplingCD,
        hubLedColor = 3,
        onSlower = {}, onStop = {}, onFaster = {},
        onDarker = {}, onLightToggle = {}, onBrighter = {},
        onDisconnect = {}, onSwitchOff = {}, onRename = {},
        onSetCouplingAB = {}, onSetCouplingCD = {}, onSetHubLedColor = {}
    )
}

@Preview(showBackground = true, widthDp = 380)
@Composable
private fun TechnicHubCardPreview() {
    LukasTheme {
        PreviewCard(Coupling.Off, Coupling.Off, samplePorts)
    }
}

@Preview(showBackground = true, widthDp = 380)
@Composable
private fun TechnicHubCardPreviewJustConnected() {
    LukasTheme {
        TechnicHubCardContent(
            name = "Technic Hub",
            battery = 100,
            message = "",
            imu = null,
            ports = List(TechnicHub.PORT_COUNT) { PortState() },
            couplingAB = Coupling.Off,
            couplingCD = Coupling.Off,
            hubLedColor = null,
            onSlower = {}, onStop = {}, onFaster = {},
            onDarker = {}, onLightToggle = {}, onBrighter = {},
            onDisconnect = {}, onSwitchOff = {}, onRename = {},
            onSetCouplingAB = {}, onSetCouplingCD = {}, onSetHubLedColor = {}
        )
    }
}

@Preview(showBackground = true, widthDp = 380)
@Composable
private fun TechnicHubCardCoupledPreview() {
    LukasTheme {
        PreviewCard(
            couplingAB = Coupling.Mirrored,
            couplingCD = Coupling.Off,
            ports = listOf(
                PortState(type = PortType.Motor, deviceId = 0x2E, speed = 60),
                PortState(type = PortType.Motor, deviceId = 0x2E, speed = -60),
                PortState(type = PortType.ColorSensor, deviceId = 0x25),
                PortState(type = PortType.Light, deviceId = 0x08)
            )
        )
    }
}
