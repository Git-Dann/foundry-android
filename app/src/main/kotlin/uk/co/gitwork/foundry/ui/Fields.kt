package uk.co.gitwork.foundry.ui

import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import uk.co.gitwork.foundry.core.text.Dates

@Composable
fun TextFieldRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supporting: String? = null,
    isError: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    enabled: Boolean = true,
    prefix: String? = null,
    keyboard: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    OutlinedTextField(
        value, onValueChange,
        modifier.padding(horizontal = PageMargin, vertical = 6.dp).fillMaxWidth(),
        enabled = enabled,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        prefix = prefix?.let { { Text(it) } },
        supportingText = supporting?.let { { Text(it) } },
        isError = isError,
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = keyboard,
        visualTransformation = visualTransformation,
    )
}

@Composable
fun SwitchRow(title: String, checked: Boolean, position: RowPosition = RowPosition.Only, supporting: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    GroupRow(
        title, Modifier.semantics { toggleableState = ToggleableState(checked); role = Role.Switch }, position, supporting, enabled = enabled,
        trailing = { Switch(checked, null, enabled = enabled) },
    ) { onChange(!checked) }
}

/** A choice from a short list: the row shows what's chosen and opens a menu. */
@Composable
fun <T> ChoiceRow(
    title: String,
    selected: T,
    options: List<T>,
    label: (T) -> String,
    position: RowPosition = RowPosition.Only,
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        GroupRow(title, position = position, supporting = label(selected), enabled = enabled) { open = true }
        ChoiceMenu(open, { open = false }, selected, options, label, onSelect)
    }
}

@Composable
fun <T> ChoiceMenu(open: Boolean, onDismiss: () -> Unit, selected: T?, options: List<T>, label: (T) -> String, onSelect: (T) -> Unit) {
    DropdownMenuPopup(open, onDismiss) {
        DropdownMenuGroup(MenuDefaults.groupShapes()) {
            options.forEachIndexed { index, option ->
                SelectableDropdownMenuItem(
                    selected = option == selected,
                    onClick = { onDismiss(); onSelect(option) },
                    text = { Text(label(option)) },
                    shapes = MenuDefaults.itemShape(index, options.size),
                    selectedLeadingIcon = { Icon(Icons.Rounded.Check, null) },
                    // Material's own is the tertiary colour, which beside Foundry's blue is a loud orange.
                    colors = MenuDefaults.selectableItemColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                )
            }
        }
    }
}

/** One thing a menu can do. [group] splits a long menu into Material's separate blocks. */
class MenuAction(val label: String, val icon: ImageVector? = null, val destructive: Boolean = false, val enabled: Boolean = true, val group: Int = 0, val run: () -> Unit)

@Composable
fun ActionMenu(open: Boolean, onDismiss: () -> Unit, actions: List<MenuAction>) {
    DropdownMenuPopup(open, onDismiss) {
        val groups = actions.groupBy { it.group }.values.toList()
        groups.forEachIndexed { index, group ->
            DropdownMenuGroup(MenuDefaults.groupShape(index, groups.size), Modifier.padding(top = if (index > 0) MenuDefaults.GroupSpacing else 0.dp)) {
                group.forEachIndexed { row, action ->
                    val colour = if (action.destructive) MaterialTheme.colorScheme.error else null
                    DropdownMenuItem(
                        onClick = { onDismiss(); action.run() },
                        text = { Text(action.label, color = colour ?: MaterialTheme.colorScheme.onSurface) },
                        shape = MenuDefaults.itemShape(row, group.size).shape,
                        leadingIcon = action.icon?.let { { Icon(it, null, tint = colour ?: MaterialTheme.colorScheme.onSurfaceVariant) } },
                        enabled = action.enabled,
                    )
                }
            }
        }
    }
}

/** The three dots at the end of a bar or a row. Nothing at all when there's nothing to do. */
@Composable
fun OverflowMenu(actions: List<MenuAction>, modifier: Modifier = Modifier, description: String = "More") {
    if (actions.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton({ open = true }) { Icon(Icons.Rounded.MoreVert, description) }
        ActionMenu(open, { open = false }, actions)
    }
}

/** A day, picked on Google's calendar. With [onClear], it can be taken away again. */
@Composable
fun DateRow(
    title: String,
    date: LocalDate?,
    position: RowPosition = RowPosition.Only,
    placeholder: String = "None",
    allowed: ClosedRange<LocalDate>? = null,
    onClear: (() -> Unit)? = null,
    onPick: (LocalDate) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    GroupRow(
        title, position = position, supporting = date?.let(Dates::weekdayDay) ?: placeholder,
        trailing = if (date != null && onClear != null) { { IconButton(onClear) { Icon(Icons.Rounded.Close, "Clear $title") } } } else null,
    ) { open = true }
    if (open) DayPicker(date ?: LocalDate.now(), allowed, { open = false }) { open = false; onPick(it) }
}

@Composable
fun DayPicker(initial: LocalDate, allowed: ClosedRange<LocalDate>? = null, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.toMillis(),
        selectableDates = remember(allowed) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = allowed == null || utcTimeMillis.toDay() in allowed
            }
        },
    )
    DatePickerDialog(
        onDismiss,
        confirmButton = { TextButton({ state.selectedDateMillis?.let { onPick(it.toDay()) } }, enabled = state.selectedDateMillis != null) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    ) { DatePicker(state) }
}

internal fun LocalDate.toMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
internal fun Long.toDay(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

@Composable
fun TimeRow(
    title: String, time: LocalTime?, position: RowPosition = RowPosition.Only, placeholder: String = "None",
    onClear: (() -> Unit)? = null, onPick: (LocalTime) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    GroupRow(
        title, position = position, supporting = time?.let(Dates::time) ?: placeholder,
        trailing = if (time != null && onClear != null) { { IconButton(onClear) { Icon(Icons.Rounded.Close, "Clear $title") } } } else null,
    ) { open = true }
    if (open) {
        val state = rememberTimePickerState(time?.hour ?: 9, time?.minute ?: 0, is24Hour = Dates.is24Hour)
        TimePickerDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            confirmButton = { TextButton({ open = false; onPick(LocalTime.of(state.hour, state.minute)) }) { Text("OK") } },
            dismissButton = { TextButton({ open = false }) { Text("Cancel") } },
        ) { TimePicker(state) }
    }
}

/** Two ways to see or do something, side by side. */
@Composable
fun EitherButtons(first: String, second: String, isSecond: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin), Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        listOf(first, second).forEachIndexed { index, label ->
            ToggleButton(
                isSecond == (index == 1), { onChange(index == 1) }, Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes = if (index == 0) ButtonGroupDefaults.connectedLeadingButtonShapes() else ButtonGroupDefaults.connectedTrailingButtonShapes(),
                colors = ToggleButtonDefaults.colors(containerColor = FoundryTheme.card),
            ) { Text(label, maxLines = 1) }
        }
    }
