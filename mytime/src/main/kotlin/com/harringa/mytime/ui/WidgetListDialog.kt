package com.harringa.mytime.ui

import android.os.SystemClock
import android.view.ViewConfiguration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.harringa.mytime.R
import com.harringa.mytime.repository.TimeList

/**
 * Asks which of [lists] a widget on the home screen is for. A tap on one is the answer.
 *
 * @param picked the one that it is for now, or null if there is none
 */
@Composable
internal fun WidgetListDialog(lists: List<TimeList>, picked: Long?, onPick: (Long) -> Unit, onCancel: () -> Unit) {
    val openedAt = remember { SystemClock.uptimeMillis() }
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier
            // It opens under the finger that tapped the widget
            .ignoringTouchesThatBeginWhile { it - openedAt < ViewConfiguration.getDoubleTapTimeout() }
            .ignoringClickKeysHeldFromBefore(),
        title = { Text(stringResource(R.string.widgetListTitle)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.widgetListExplanation), Modifier.padding(bottom = 8.dp))
                Column(Modifier.selectableGroup()) {
                    for (list in lists) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(selected = list.id == picked, role = Role.RadioButton) { onPick(list.id) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = list.id == picked, onClick = null)
                            Spacer(Modifier.width(16.dp))
                            Text(list.name.orEmpty())
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onCancel) { Text(stringResource(android.R.string.cancel)) } },
    )
}
