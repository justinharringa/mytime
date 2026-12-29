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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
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
 * The switch is only on if Android lets the app show a notification. It asks the user as they switch it on, from Android 13
 * on, and never at another moment. If they say no, or have said so in Android's settings, a line under the switch says why it
 * is off, and leads there.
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
    // Whatever the answer: what counts is what Android lets the app do now
    val question = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { switchOn() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (isInTheSettings) {
            isInTheSettings = false
            switchOn()
        } else {
            areAllowed = notifications.areAllowed()
        }
        // What was on is on again, or not any more
        Reminders.lookSoon(context)
    }
    val openTheSettings: () -> Unit = {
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
    val isOn = reminder.isOn && areAllowed
    val isNotAllowed = !areAllowed && (reminder.isOn || wasRefused)

    SwitchedSetting(
        title = stringResource(R.string.reminderTitle),
        explanation = stringResource(R.string.reminderExplanation),
        on = isOn,
        onSwitch = { on ->
            when {
                !on -> onSwitch(false)
                // It has asked already, and Android may not ask a third time
                isNotAllowed -> openTheSettings()
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                    question.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> switchOn()
            }
        },
        modifier = Modifier.testTag(TestTags.REMINDER),
    )
    if (isOn) {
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
    if (isNotAllowed) {
        NotAllowed(isNews = wasRefused, onClick = openTheSettings)
    }
}

/** @param isNews whether the user has just tapped the switch for it, and is to see why that stays off */
@Composable
private fun NotAllowed(isNews: Boolean, onClick: () -> Unit) {
    val place = remember { BringIntoViewRequester() }
    LaunchedEffect(isNews) {
        if (isNews) {
            place.bringIntoView()
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(place)
            .clickable(role = Role.Button, onClick = onClick)
            // TalkBack is on the switch, which stays off
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag(TestTags.NOT_ALLOWED)
            .padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin), vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(R.drawable.ic_warning), contentDescription = null, tint = MaterialTheme.colorScheme.error)
        Column {
            Text(
                stringResource(R.string.notificationsNotAllowed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                stringResource(R.string.notificationsNotAllowedExplanation),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
