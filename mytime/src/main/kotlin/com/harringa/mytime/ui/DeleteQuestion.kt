package com.harringa.mytime.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.harringa.mytime.R
import com.harringa.mytime.view.ListedCheckIn
import com.harringa.mytime.view.fullDate

/**
 * What the screen asks before a check-in is deleted. Each question asked is another object,
 * also when it asks the same again.
 */
sealed interface DeleteQuestion {

    /**
     * Which check-in of a day: the list shows a day in one row. [day] is earliest first, as
     * the row shows it, and two check-ins at the same time are two entries.
     */
    class Which(val day: List<ListedCheckIn>) : DeleteQuestion

    /**
     * Whether to delete [checkIn].
     *
     * @param tooSoonToAnswer whether the question had only just been asked when a finger went
     * down, at the time this is called with: see [ignoringTouchesThatBeginWhile]
     */
    class Whether(val checkIn: ListedCheckIn, val tooSoonToAnswer: (wentDownAt: Long) -> Boolean) :
        DeleteQuestion
}

/**
 * The dialog of [question]. Nothing is deleted before the user has seen exactly which check-in
 * and said yes. TalkBack reads a dialog's title and text when it opens.
 *
 * @param onPick called with the check-in the user picked from a day's
 * @param onDelete called when the user has said yes to deleting the check-in asked about. The
 * question is closed then, too: [onClose] follows.
 * @param onClose called when the user closes the question, whichever way: with a button, with
 * Back or with a tap beside it. Not called for a question that another takes the place of.
 */
@Composable
internal fun DeleteQuestionDialog(
    question: DeleteQuestion,
    onPick: (ListedCheckIn) -> Unit,
    onDelete: (ListedCheckIn) -> Unit,
    onClose: (DeleteQuestion) -> Unit,
) {
    // A dialog of its own for each question, not the last one with other words in it: a tap
    // on its way to the last one's buttons is not an answer to this one
    key(question) {
        when (question) {
            is DeleteQuestion.Which -> WhichToDelete(question, onPick) { onClose(question) }
            is DeleteQuestion.Whether -> WhetherToDelete(
                question,
                onDelete = {
                    onDelete(question.checkIn)
                    onClose(question)
                },
                onClose = { onClose(question) },
            )
        }
    }
}

@Composable
private fun WhichToDelete(
    question: DeleteQuestion.Which,
    onPick: (ListedCheckIn) -> Unit,
    onClose: () -> Unit,
) {
    val resources = LocalResources.current
    val clock = phoneClock()
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.ignoringClickKeysHeldFromBefore(),
        // The dialog's one button
        confirmButton = {
            TextButton(onClick = onClose) { Text(stringResource(android.R.string.cancel)) }
        },
        title = {
            Text(stringResource(R.string.deleteCheckInTitle), Modifier.testTag(TestTags.MESSAGE_TITLE))
        },
        // The day is not named: the user has just pressed it, and the question that follows
        // spells it out. A list that only makes the rows in view: a day can have thousands.
        text = {
            LazyColumn {
                // By its row in the database, which is what tells two at the same time apart
                items(question.day, key = { it.id }) { checkIn ->
                    Text(
                        clock.timeOnce(checkIn.moment),
                        Modifier
                            .fillMaxWidth()
                            .testTag(TestTags.DELETE_CHOICE)
                            .clickable(role = Role.Button) { onPick(checkIn) }
                            .heightIn(min = 48.dp)
                            .wrapContentHeight(Alignment.CenterVertically),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        },
    )
}

// A question first, rather than a delete at once with an Undo after it: to make a check-in again
// by hand takes its time and its day, which the list does not show any more, and an Undo that
// shows for a few seconds is easy to miss, with TalkBack more so.
@Composable
private fun WhetherToDelete(
    question: DeleteQuestion.Whether,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    val resources = LocalResources.current
    val clock = phoneClock()
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.ignoringClickKeysHeldFromBefore(),
        confirmButton = {
            // A tap that was on its way before the question was there is not an answer to it.
            // The question opens where the list of the day's check-ins was, and the second
            // tap of a double tap on one of them can land here.
            TextButton(
                onClick = onDelete,
                modifier = Modifier.ignoringTouchesThatBeginWhile(question.tooSoonToAnswer),
            ) {
                Text(stringResource(R.string.deleteCheckInButton))
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(stringResource(android.R.string.cancel)) }
        },
        title = {
            Text(stringResource(R.string.deleteCheckInTitle), Modifier.testTag(TestTags.MESSAGE_TITLE))
        },
        text = {
            Text(
                stringResource(
                    R.string.deleteCheckInQuestion,
                    clock.timeOnce(question.checkIn.moment),
                    question.checkIn.dateTime.toLocalDate().fullDate(resources),
                ),
                // A long date in large type on a small screen held sideways
                Modifier.testTag(TestTags.MESSAGE_TEXT).verticalScroll(rememberScrollState()),
            )
        },
    )
}
