package com.harringa.mytime.ui

import android.os.SystemClock
import android.view.ViewConfiguration
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.harringa.mytime.Preferences
import com.harringa.mytime.R
import com.harringa.mytime.repository.TimeList
import com.harringa.mytime.view.inWords
import java.time.Duration

/** Why a list was not saved, or not deleted. */
enum class ListProblem(@param:StringRes val text: Int) {
    NAME_TAKEN(R.string.listNameTaken),
    TOO_MANY(R.string.tooManyLists),
    NOT_SAVED(R.string.listNotSaved),
    NOT_DELETED(R.string.listNotDeleted),
}

/**
 * What a list is called and what its days are measured by: of a new one, or of one that there is.
 *
 * @param list the one to change, or null for a new one
 * @param target what its days are measured by now, or null for nothing
 * @param namesTheFirst whether the only list so far has no name. It gets one here too: with two, the user has to be able
 * to tell them apart.
 * @param canBeDeleted not the only one
 * @param problem why what the user has last asked for did not happen, or null
 * @param onSave called with the name, the target and the name of the first list, or null if that is not asked for
 * @param toDelete how many check-ins would go with it, while the user is asked whether to delete it, or null
 * @param onAskToDelete called when they want to, and [onDelete] once they are sure
 */
@Composable
fun ListScreen(
    list: TimeList?,
    target: Duration?,
    namesTheFirst: Boolean,
    canBeDeleted: Boolean,
    problem: ListProblem?,
    onSave: (name: String, target: Duration?, nameOfTheFirst: String?) -> Unit,
    toDelete: Int?,
    onAskToDelete: () -> Unit,
    onKeep: () -> Unit,
    onDelete: (count: Int) -> Unit,
    onUp: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(list?.name.orEmpty()) }
    val usual = stringResource(R.string.usualFirstList)
    var first by rememberSaveable { mutableStateOf(usual) }
    var hasATarget by rememberSaveable { mutableStateOf(target != null) }
    var minutes by rememberSaveable { mutableLongStateOf((target ?: Preferences.DEFAULT_DAILY_TARGET).toMinutes()) }
    var settingTheTarget by rememberSaveable { mutableStateOf(false) }
    // Whether the user has asked to save, and what is missing for that is to be said
    var isAsked by rememberSaveable { mutableStateOf(false) }
    // As in Settings
    var inViewSince by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    val saved = TimeList.nameOf(name)
    val savedFirst = TimeList.nameOf(first)
    val areTheSame = namesTheFirst && saved != null && savedFirst != null && TimeList.isSameName(saved, savedFirst)
    TextScreen(
        title = stringResource(if (list == null) R.string.newListTitle else R.string.editListTitle),
        onUp = onUp,
        contentTag = TestTags.LIST_CONTENT,
        canTakeTheFocus = true,
        margins = PaddingValues(),
        isTypedIn = true,
    ) {
        Column(Modifier.ignoringTouchesThatBeginWhile { it - inViewSince < ViewConfiguration.getDoubleTapTimeout() }) {
            val side = Modifier.padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin))
            Spacer(Modifier.height(8.dp))
            NameField(
                R.string.listName,
                name,
                onName = { name = it },
                error = when {
                    isAsked && saved == null -> R.string.listNameMissing
                    isAsked && areTheSame -> R.string.listNameTaken
                    else -> null
                },
                side.testTag(TestTags.LIST_NAME),
            )
            Spacer(Modifier.height(8.dp))
            SwitchedSetting(
                title = stringResource(R.string.dailyTargetTitle),
                explanation = stringResource(R.string.listTargetExplanation),
                on = hasATarget,
                onSwitch = { hasATarget = it },
                modifier = Modifier.testTag(TestTags.HAS_A_TARGET),
            )
            if (hasATarget) {
                Setting(
                    title = stringResource(R.string.targetTitle),
                    value = Duration.ofMinutes(minutes).inWords(LocalResources.current),
                    explanation = stringResource(R.string.targetExplanation),
                    onChange = { settingTheTarget = true },
                    modifier = Modifier.testTag(TestTags.DAILY_TARGET),
                )
            }
            if (namesTheFirst) {
                HorizontalDivider(side.padding(vertical = 12.dp))
                Text(
                    stringResource(R.string.firstListTitle),
                    side.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.firstListExplanation),
                    side.padding(top = 4.dp, bottom = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                NameField(
                    R.string.listName,
                    first,
                    onName = { first = it },
                    error = if (isAsked && savedFirst == null) R.string.listNameMissing else null,
                    side.testTag(TestTags.FIRST_LIST_NAME),
                )
            }
            Spacer(Modifier.height(24.dp))
            if (problem != null) {
                Text(
                    stringResource(problem.text, TimeList.MOST),
                    side.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Button(
                onClick = {
                    isAsked = true
                    if (saved != null && (!namesTheFirst || savedFirst != null) && !areTheSame) {
                        onSave(saved, Duration.ofMinutes(minutes).takeIf { hasATarget }, savedFirst.takeIf { namesTheFirst })
                    }
                },
                side.fillMaxWidth().heightIn(min = 56.dp).testTag(TestTags.SAVE_LIST),
            ) {
                Text(
                    stringResource(if (list == null) R.string.createListButton else R.string.saveButton),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (canBeDeleted) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = onAskToDelete,
                    side.fillMaxWidth().heightIn(min = 48.dp).testTag(TestTags.DELETE_LIST),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(painterResource(R.drawable.ic_delete), contentDescription = null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.deleteListButton))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    val close = { inViewSince = SystemClock.uptimeMillis() }
    if (settingTheTarget) {
        DailyTargetDialog(
            Duration.ofMinutes(minutes),
            onSet = {
                minutes = it.toMinutes()
                settingTheTarget = false
                close()
            },
            onClose = {
                settingTheTarget = false
                close()
            },
        )
    }
    if (toDelete != null && list != null) {
        DeleteDialog(
            list.name.orEmpty(),
            toDelete,
            onDelete = { onDelete(toDelete) },
            onKeep = {
                onKeep()
                close()
            },
        )
    }
}

@Composable
private fun NameField(@StringRes label: Int, name: String, onName: (String) -> Unit, @StringRes error: Int?, modifier: Modifier) {
    OutlinedTextField(
        name,
        onValueChange = { onName(TimeList.cut(it)) },
        modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        supportingText = error?.let { { Text(stringResource(it)) } },
        isError = error != null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
    )
}

// There is no Undo for this, so it says how much goes, on the button as well
@Composable
private fun DeleteDialog(name: String, count: Int, onDelete: () -> Unit, onKeep: () -> Unit) {
    val openedAt = remember { SystemClock.uptimeMillis() }
    AlertDialog(
        onDismissRequest = onKeep,
        modifier = Modifier
            // It opens under the finger that tapped Delete
            .ignoringTouchesThatBeginWhile { it - openedAt < ViewConfiguration.getDoubleTapTimeout() }
            .ignoringClickKeysHeldFromBefore(),
        title = { Text(stringResource(R.string.deleteListTitle, name)) },
        text = {
            Text(
                if (count == 0) {
                    stringResource(R.string.deleteEmptyList)
                } else {
                    pluralStringResource(R.plurals.deleteListQuestion, count, count)
                },
                Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onDelete, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(
                    if (count == 0) {
                        stringResource(R.string.deleteListButton)
                    } else {
                        pluralStringResource(R.plurals.deleteCheckInsButton, count, count)
                    },
                )
            }
        },
        dismissButton = { TextButton(onKeep) { Text(stringResource(android.R.string.cancel)) } },
    )
}
