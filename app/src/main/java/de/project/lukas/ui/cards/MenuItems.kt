package de.project.lukas.ui.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.project.lukas.R
import de.project.lukas.model.Coupling
import de.project.lukas.model.HubLed

/*
 * Building blocks for the card option menus with sub pages (used by the Train and Technic hub).
 * A sub page replaces the main list inside the same DropdownMenu.
 */

/** Main-page entry that opens a sub page; shows the current value and a "›" arrow. */
@Composable
internal fun SubmenuItem(
    label: String,
    value: String,
    onClick: () -> Unit,
    leadingColor: Int? = null
) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = leadingColor?.let { color -> @Composable { ColorDot(color) } },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(value, style = MaterialTheme.typography.bodySmall, color = Color(0xFF616161))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
        },
        onClick = onClick
    )
}

/** First line of a sub page: "‹ Title", tapping it goes back to the main page. */
@Composable
internal fun SubmenuHeader(title: String, onBack: () -> Unit) {
    DropdownMenuItem(
        text = { Text(title, fontWeight = FontWeight.Medium) },
        leadingIcon = {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null)
        },
        onClick = onBack
    )
    HorizontalDivider()
}

@Composable
internal fun OptionItem(
    label: String,
    selected: Boolean,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = leading,
        trailingIcon = { if (selected) Icon(Icons.Filled.Check, contentDescription = null) },
        onClick = onClick
    )
}

/** Small round swatch showing a hub LED colour (index into [HubLed.COLORS]). */
@Composable
internal fun ColorDot(color: Int) {
    Box(
        Modifier
            .size(16.dp)
            .clip(CircleShape)
            .background(LED_SWATCHES.getOrElse(color) { Color.Transparent })
            .border(1.dp, Color(0xFF9E9E9E), CircleShape)
    )
}

private val LED_SWATCHES = listOf(
    Color.Transparent, // Off
    Color(0xFFFF69B4), // Pink
    Color(0xFF8E24AA), // Purple
    Color(0xFF1E5BFF), // Blue
    Color(0xFF64B5F6), // Light blue
    Color(0xFF00BCD4), // Cyan
    Color(0xFF43A047), // Green
    Color(0xFFFFEB3B), // Yellow
    Color(0xFFFF9800), // Orange
    Color(0xFFE53935), // Red
    Color.White // White
)

@Composable
internal fun couplingLabel(coupling: Coupling): String = stringResource(
    when (coupling) {
        Coupling.Off -> R.string.coupling_off
        Coupling.Same -> R.string.coupling_same
        Coupling.Mirrored -> R.string.coupling_mirrored
    }
)

/**
 * "Move up" / "Move down" for the card order. The menu stays open, so a card can be moved
 * several places in a row.
 */
@Composable
internal fun MoveMenuItems(onMoveUp: () -> Unit, onMoveDown: () -> Unit) {
    HorizontalDivider()
    DropdownMenuItem(
        text = { Text(stringResource(R.string.menu_move_up)) },
        leadingIcon = { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null) },
        onClick = onMoveUp
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.menu_move_down)) },
        leadingIcon = { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null) },
        onClick = onMoveDown
    )
}
