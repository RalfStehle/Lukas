package de.project.lukas.ui.cards

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.project.lukas.R
import de.project.lukas.model.Coupling
import de.project.lukas.model.PortHub
import de.project.lukas.ui.theme.LedOrange
import de.project.lukas.ui.theme.LightOrange
import de.project.lukas.ui.theme.MotorBlue
import de.project.lukas.ui.theme.MotorBlueDark

/**
 * Shared card frame matching the original layout: a title row (type label + device name), an
 * optional battery/message row, optional extra [info] rows, and a body of controls. The context
 * menu opens on long-press, just like the original `setOnCreateContextMenuListener`.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DeviceCardFrame(
    typeLabel: String,
    name: String,
    battery: Int?,
    message: String?,
    menu: @Composable (dismiss: () -> Unit) -> Unit,
    info: (@Composable ColumnScope.() -> Unit)? = null,
    typeLeading: (@Composable () -> Unit)? = null,
    badge: String? = null,
    body: @Composable ColumnScope.() -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Card(
            modifier = Modifier
                .widthIn(max = 450.dp)
                .fillMaxWidth()
                .combinedClickable(onClick = {}, onLongClick = { menuOpen = true }),
            shape = RectangleShape,
            colors = CardDefaults.cardColors(
                containerColor = Color.White,
                contentColor = Color(0xFF1B1B1B)
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        // Optional marker in front of the type label (e.g. IR channel colour).
                        if (typeLeading != null) {
                            typeLeading()
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(text = typeLabel, fontSize = 20.sp)
                    }
                    Text(
                        text = name,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(2f)
                    )
                    // Optional short status in front of the menu (e.g. the IR channel's mode).
                    if (badge != null) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF616161)
                        )
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.menu_header)
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            menu { menuOpen = false }
                        }
                    }
                }

                if (battery != null) {
                    Spacer(Modifier.height(4.dp))
                    Row {
                        Text("Battery", modifier = Modifier.weight(1f))
                        Row(Modifier.weight(2f)) {
                            Text("$battery %")
                            Spacer(Modifier.weight(1f))
                            if (!message.isNullOrEmpty()) {
                                Text(message, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                // Optional extra status rows below the battery row (e.g. the Technic hub's IMU).
                if (info != null) {
                    Spacer(Modifier.height(4.dp))
                    info.invoke(this)
                }

                Spacer(Modifier.height(10.dp))
                body()
            }
        }
    }
}

/** A filled, coloured control button as used on the cards. */
@Composable
fun RowScope.CardButton(
    onClick: () -> Unit,
    container: Color,
    modifier: Modifier = Modifier,
    weight: Float = 2f,
    content: @Composable RowScope.() -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.weight(weight),
        shape = RoundedCornerShape(4.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = Color.White
        ),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
        content = content
    )
}

/** A control-button row with the card's standard spacing. */
@Composable
fun CardButtonRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
fun CardIcon(@DrawableRes res: Int, contentDescription: String?) {
    Icon(
        painter = painterResource(res),
        contentDescription = contentDescription,
        modifier = Modifier.size(20.dp)
    )
}

// ---- Port rows of the Train and Technic hub -----------------------------------------------------

/** One visible control row: a single port, or a coupled pair (driven via its first port). */
internal data class PortRowSpec(val port: Int, val label: String, val state: PortHub.PortState)

/** One row per port; a pair that is actually coupled (see [PortHub.canCouple]) becomes one row. */
internal fun portRows(
    ports: List<PortHub.PortState>,
    couplings: List<Coupling>
): List<PortRowSpec> = buildList {
    couplings.forEachIndexed { pair, coupling ->
        val first = 2 * pair
        val second = first + 1
        val active = if (PortHub.canCouple(
                ports[first],
                ports[second]
            )
        ) {
            coupling
        } else {
            Coupling.Off
        }
        if (active == Coupling.Off) {
            add(PortRowSpec(first, PortHub.portLetter(first).toString(), ports[first]))
            add(PortRowSpec(second, PortHub.portLetter(second).toString(), ports[second]))
        } else {
            val letters = "${PortHub.portLetter(first)}+${PortHub.portLetter(second)}"
            val label = if (active == Coupling.Mirrored) "$letters ⇄" else letters
            add(PortRowSpec(first, label, ports[first]))
        }
    }
}

/**
 * The three buttons of a port row: slower / stop / faster for a motor, darker / on-off / brighter
 * for a light. Sensors and empty ports get no buttons.
 */
@Composable
internal fun RowScope.PortButtons(
    type: PortHub.PortType,
    sideWeight: Float,
    middleWeight: Float,
    onSlower: () -> Unit,
    onStop: () -> Unit,
    onFaster: () -> Unit,
    onDarker: () -> Unit,
    onLightToggle: () -> Unit,
    onBrighter: () -> Unit
) {
    when (type) {
        PortHub.PortType.Motor -> {
            CardButton(onSlower, MotorBlue, weight = sideWeight) {
                CardIcon(
                    R.drawable.ic_baseline_arrow_back_24,
                    stringResource(R.string.button_slower)
                )
            }
            CardButton(onStop, MotorBlueDark, weight = middleWeight) {
                CardIcon(R.drawable.ic_outline_stop_24, stringResource(R.string.button_stop))
            }
            CardButton(onFaster, MotorBlue, weight = sideWeight) {
                CardIcon(
                    R.drawable.ic_baseline_arrow_forward_24,
                    stringResource(R.string.button_faster)
                )
            }
        }
        PortHub.PortType.Light -> {
            CardButton(onDarker, LightOrange, weight = sideWeight) {
                CardIcon(R.drawable.ic_baseline_remove_24, stringResource(R.string.button_darker))
            }
            CardButton(onLightToggle, LedOrange, weight = middleWeight) {
                CardIcon(
                    R.drawable.ic_outline_lightbulb_24,
                    stringResource(R.string.button_light_toggle)
                )
            }
            CardButton(onBrighter, LightOrange, weight = sideWeight) {
                CardIcon(R.drawable.ic_baseline_add_24, stringResource(R.string.button_brighter))
            }
        }
        else -> Unit
    }
}

/** Shown instead of the buttons while neither a motor nor a light is plugged in. */
@Composable
internal fun NoPortsWarning() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp) // same height as a button row, so the card does not jump
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFFFFEBEE))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.Warning,
            contentDescription = null,
            tint = Color(0xFFD32F2F),
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.label_no_ports),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = Color(0xFFB71C1C)
        )
    }
}
