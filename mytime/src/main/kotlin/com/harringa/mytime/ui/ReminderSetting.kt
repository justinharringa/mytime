package com.harringa.mytime.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.harringa.mytime.R
import com.harringa.mytime.Reminder
import com.harringa.mytime.reminder.ReminderNotifications
import com.harringa.mytime.reminder.Reminders
import com.harringa.mytime.view.inWords
import com.harringa.mytime.withoutMessages
import java.time.Duration

private const val TAG = "ReminderSetting"

/**
 * The switch for the reminder before a daily target, and under it how long before that it comes.
 *
 * It can only be switched on if Android lets the app show a notification. Android asks the user as they do, from Android 13
 * on, and never at another moment. If they say no, or have said so in its settings, the switch stays off, and a line under it
 * says why, and leads there. If they say so later, it stays on with that line, for them to switch off or to allow it again.
 *
 * @param target what the reminder comes before
 * @param onSwitch called when the user has switched it on, and Android lets it, or off
 * @param onSetBefore called when they want to set how long before
 */
@Composable
internal fun ReminderSetting(reminder: Reminder, target: Duration, onSwitch: (Boolean) -> Unit, onSetBefore: () -> Unit) {
    val context = LocalContext.current
    val notifications = remember(context) { ReminderNotifications(context) }
    var areAllowed by remember { mutableStateOf(notifications.areAllowed()) }
    // Whether they have wanted one here, and Android did not let it
    var wasRefused by rememberSaveable { mutableStateOf(false) }
    // The line goes with it, and the focus of a keyboard is to go somewhere
    val switch = remember { FocusRequester() }
    var isOnTheLine by remember { mutableStateOf(false) }
    // Whether they are in Android's settings to allow it, also if Android stops the app in the meantime
    var isInTheSettings by rememberSaveable { mutableStateOf(false) }

    val switchOn = {
        // First, as it may come back as the one that the user has said no to
        if (notifications.areAllowed()) {
            Reminders.createChannel(context)
        }
        areAllowed = notifications.areAllowed()
        wasRefused = !areAllowed
        if (areAllowed) {
            onSwitch(true)
        }
    }
    // Whether they are being asked. Android answers a second question at once, with no.
    var isAsked by remember { mutableStateOf(false) }
    // Whatever the answer: what counts is what Android lets the app do now
    val question = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        isAsked = false
        switchOn()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        isAsked = false
        if (isInTheSettings) {
            isInTheSettings = false
            val wasOnTheLine = isOnTheLine
            switchOn()
            if (areAllowed && wasOnTheLine) {
                switch.requestFocus()
            }
        } else {
            areAllowed = notifications.areAllowed()
        }
        // What was on is on again, or not any more
        Reminders.lookSoon(context)
    }
    val openTheSettings: () -> Unit = {
        // Not once more for a second tap
        if (!isInTheSettings) {
            if (notifications.areAllowedForTheApp()) {
                Reminders.createChannel(context)
            }
            try {
                context.startActivity(notifications.settings())
                isInTheSettings = true
            } catch (e: ActivityNotFoundException) {
                // A device without that screen. The line says what there is to do.
                Log.w(TAG, "No settings for notifications", e.withoutMessages())
            }
        }
    }
    val isNotAllowed = !areAllowed && (reminder.isOn || wasRefused)

    SwitchedSetting(
        title = stringResource(R.string.reminderTitle),
        explanation = stringResource(R.string.reminderExplanation),
        on = reminder.isOn,
        onSwitch = { on ->
            when {
                !on -> {
                    wasRefused = false
                    onSwitch(false)
                }
                // They have just been asked, and Android may not do so a third time
                isNotAllowed -> openTheSettings()
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                    if (!isAsked) {
                        isAsked = true
                        question.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                else -> switchOn()
            }
        },
        modifier = Modifier.focusRequester(switch).testTag(TestTags.REMINDER),
    )
    if (isNotAllowed) {
        NotAllowed(isNews = wasRefused, onClick = openTheSettings, Modifier.onFocusChanged { isOnTheLine = it.isFocused })
    }
    if (reminder.isOn) {
        Setting(
            title = stringResource(R.string.reminderBeforeTitle),
            value = reminder.before.inWords(LocalResources.current),
            explanation = stringResource(
                if (reminder.before < target) R.string.reminderBeforeExplanation else R.string.reminderTooLongBefore,
            ),
            onChange = onSetBefore,
            modifier = Modifier.testTag(TestTags.REMINDER_BEFORE),
        )
    }
}

/** @param isNews whether the user has just tapped the switch for it, and is to see why that stays off */
@Composable
private fun NotAllowed(isNews: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val title = stringResource(R.string.notificationsNotAllowed)
    val explanation = stringResource(R.string.notificationsNotAllowedExplanation)
    val place = remember { BringIntoViewRequester() }
    LaunchedEffect(isNews) {
        if (isNews) {
            place.bringIntoView()
        }
    }
    Row(
        modifier
            .fillMaxWidth()
            .bringIntoViewRequester(place)
            .clickable(role = Role.Button, onClick = onClick)
            // TalkBack is on the switch, which stays off. It reads the title of what appears, but not a live region that was
            // not there before.
            .semantics { paneTitle = "$title. $explanation" }
            .testTag(TestTags.NOT_ALLOWED)
            .padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin), vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(R.drawable.ic_warning), contentDescription = null, tint = MaterialTheme.colorScheme.error)
        Column {
            Text(
                title,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                explanation,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
