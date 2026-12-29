package com.harringa.mytime.ui

import android.os.SystemClock
import android.view.ViewConfiguration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerSelectionMode
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.isInputValid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.harringa.mytime.Preferences
import com.harringa.mytime.R
import com.harringa.mytime.Reminder
import com.harringa.mytime.view.inWords
import java.time.Duration

/**
 * What the user can set. Few things on purpose: only what somebody does want to change.
 *
 * @param dailyTarget the total at which a day has reached its target, or null for none
 * @param onDailyTarget called when the user has set another one
 * @param reminder the one before that target, or null as long as it is not known whether there are more lists
 * @param onReminder called when the user has switched it on or off, or set how long before it comes
 * @param list what the list is called that it is of, or null while there is only one
 * @param onEditList called when the user wants to change the target or the reminder of [list], which are with the rest of that
 * @param leftHanded whether the minute buttons, Undo and Save are near the left thumb
 * @param onLeftHanded called when the user has switched it on or off
 * @param onUp called for the arrow in the top bar
 */
@Composable
fun SettingsScreen(
    dailyTarget: Duration?,
    onDailyTarget: (Duration) -> Unit,
    reminder: Reminder?,
    onReminder: (Reminder) -> Unit,
    list: String?,
    onEditList: () -> Unit,
    leftHanded: Boolean,
    onLeftHanded: (Boolean) -> Unit,
    onUp: () -> Unit,
) {
    var settingTheTarget by rememberSaveable { mutableStateOf(false) }
    var settingTheReminder by rememberSaveable { mutableStateOf(false) }
    // The second tap of a double tap lands on what has come into its place: this screen, where the
    // menu of the main screen was, and what was under the dialog, where its button was
    var inViewSince by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    val close = {
        settingTheTarget = false
        settingTheReminder = false
        inViewSince = SystemClock.uptimeMillis()
    }
    // The reminder comes a moment after the rest, or when only one list is left, and moves what is under it
    val hasTheReminder = list == null && dailyTarget != null && reminder != null
    var inPlaceSince by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    LaunchedEffect(hasTheReminder) { inPlaceSince = SystemClock.uptimeMillis() }
    TextScreen(
        title = stringResource(R.string.settingsTitle),
        onUp = onUp,
        contentTag = TestTags.SETTINGS_CONTENT,
        canTakeTheFocus = true,
        // Each setting is a row from edge to edge, to tap anywhere
        margins = PaddingValues(),
    ) {
        Column(
            Modifier.ignoringTouchesThatBeginWhile { it - inViewSince < ViewConfiguration.getDoubleTapTimeout() },
        ) {
            Setting(
                title = stringResource(R.string.dailyTargetTitle),
                value = (dailyTarget?.inWords(LocalResources.current) ?: stringResource(R.string.noTarget)).let {
                    if (list == null) it else stringResource(R.string.targetOfList, list, it)
                },
                explanation = stringResource(if (list == null) R.string.dailyTargetExplanation else R.string.targetOfListExplanation),
                onChange = { if (list == null) settingTheTarget = true else onEditList() },
                modifier = Modifier.testTag(TestTags.DAILY_TARGET),
            )
            Column(Modifier.ignoringTouchesThatBeginWhile { it - inPlaceSince < ViewConfiguration.getDoubleTapTimeout() }) {
                if (hasTheReminder) {
                    ReminderSetting(
                        reminder,
                        dailyTarget,
                        onSwitch = { onReminder(reminder.copy(isOn = it)) },
                        onSetBefore = { settingTheReminder = true },
                    )
                }
                SwitchedSetting(
                    title = stringResource(R.string.leftHandedTitle),
                    explanation = stringResource(R.string.leftHandedExplanation),
                    on = leftHanded,
                    onSwitch = onLeftHanded,
                    modifier = Modifier.testTag(TestTags.LEFT_HANDED),
                )
            }
        }
    }
    if (settingTheTarget) {
        LengthDialog(
            stringResource(R.string.dailyTargetTitle),
            dailyTarget ?: Preferences.DEFAULT_DAILY_TARGET,
            onSet = {
                onDailyTarget(it)
                close()
            },
            onClose = close,
        )
    }
    if (settingTheReminder && reminder != null) {
        LengthDialog(
            stringResource(R.string.reminderBeforeTitle),
            reminder.before,
            onSet = {
                onReminder(reminder.copy(before = it))
                close()
            },
            onClose = close,
        )
    }
}

// The whole row is the switch: to tap, and for TalkBack, which says whether it is on
@Composable
internal fun SwitchedSetting(
    title: String,
    explanation: String,
    on: Boolean,
    onSwitch: (Boolean) -> Unit,
    modifier: Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(on, role = Role.Switch, onValueChange = onSwitch)
            .padding(
                horizontal = dimensionResource(R.dimen.activity_horizontal_margin),
                vertical = 12.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                explanation,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

// TalkBack reads the three texts as one, and that a double tap changes it
@Composable
internal fun Setting(title: String, value: String, explanation: String, onChange: () -> Unit, modifier: Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = stringResource(R.string.changeSettingAction),
                role = Role.Button,
                onClick = onChange,
            )
            .padding(
                horizontal = dimensionResource(R.dimen.activity_horizontal_margin),
                vertical = 12.dp,
            ),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            value,
            Modifier.testTag(TestTags.SETTING_VALUE),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            explanation,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private fun lengthOf(hours: Int, minutes: Int) =
    TimePickerState(initialHour = hours, initialMinute = minutes, is24Hour = true)

// Not rememberTimePickerState(), which forgets what is typed if that is no length ("75"). The fields
// bring their text back by themselves, and OK must know as well that it cannot be set.
private val LengthSaver = listSaver<TimePickerState, Int>(
    save = {
        val setsMinutes = if (it.selection == TimePickerSelectionMode.Minute) 1 else 0
        listOf(it.hour, it.minute, it.hourInput, it.minuteInput, setsMinutes)
    },
    restore = { (hours, minutes, typedHours, typedMinutes, setsMinutes) ->
        lengthOf(hours, minutes).apply {
            hourInput = typedHours
            minuteInput = typedMinutes
            // The field that the user is in
            selection = if (setsMinutes == 1) TimePickerSelectionMode.Minute else TimePickerSelectionMode.Hour
        }
    },
)

// Hours and minutes, which many a working day has: 7 hours 36 minutes. The two fields that a time is
// typed in with Time, without the dial: this is a length of time, and a dial would show a time of day.
@Composable
internal fun LengthDialog(title: String, length: Duration, onSet: (Duration) -> Unit, onClose: () -> Unit) {
    val state = rememberSaveable(saver = LengthSaver) {
        lengthOf(length.toHours().toInt(), (length.toMinutes() % 60).toInt())
    }
    val openedAt = remember { SystemClock.uptimeMillis() }
    val buttonsBesideTheFields = roomForADialog().isLowButWide()
    val cancel = @Composable {
        TextButton(onClick = onClose) { Text(stringResource(android.R.string.cancel)) }
    }
    val ok = @Composable {
        TextButton(
            onClick = { onSet(Duration.ofMinutes(state.hour * 60L + state.minute)) },
            // As in the time picker: while "75" is typed, the time is still the last one there was
            enabled = state.isInputValid,
        ) {
            Text(stringResource(android.R.string.ok))
        }
    }
    TimePickerDialog(
        onDismissRequest = onClose,
        modifier = Modifier
            // It opens under the finger that tapped the setting
            .ignoringTouchesThatBeginWhile { it - openedAt < ViewConfiguration.getDoubleTapTimeout() }
            .ignoringClickKeysHeldFromBefore()
            .inTheRoomAboveTheKeyboard(scrolls = true),
        properties = FullScreenWindow,
        title = {
            Text(
                title,
                Modifier.padding(bottom = 20.dp),
                style = MaterialTheme.typography.labelMedium,
            )
        },
        dismissButton = if (buttonsBesideTheFields) null else cancel,
        confirmButton = if (buttonsBesideTheFields) ({}) else ok,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TimeInput(state)
            if (buttonsBesideTheFields) {
                Column(horizontalAlignment = Alignment.End) {
                    ok()
                    cancel()
                }
            }
        }
    }
}
