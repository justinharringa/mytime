package com.harringa.mytime.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.harringa.mytime.R
import com.harringa.mytime.view.inShort
import com.harringa.mytime.view.inWords

/**
 * The name of the app, and beside it what this week comes to: a button that opens all the totals.
 * Where there is no room for both, as with large text on a phone, only the week: it says something new.
 *
 * @param week null while there are no check-ins, or they have not been read. Then it is only the name.
 * @param ignoresTouch whether a touch on the button that began then is dropped: see
 * [ignoringTouchesThatBeginWhile]
 */
@Composable
internal fun TitleAndWeek(week: PeriodTotal?, ignoresTouch: (wentDownAt: Long) -> Boolean, onTotals: () -> Unit) {
    val title = @Composable {
        Text(stringResource(R.string.app_name), Modifier.testTag(TestTags.SCREEN_TITLE), maxLines = 1)
    }
    if (week == null) {
        title()
        return
    }
    val text = stringResource(R.string.thisWeekTotal, week.time.inShort())
    val style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
    val textWidth = rememberTextMeasurer().measure(text, style, maxLines = 1, softWrap = false).size.width + 1
    val isMissingADay = week.daysMissingATime > 0
    Layout(
        content = {
            title()
            WeekButton(week, text, isMissingADay, Modifier.ignoringTouchesThatBeginWhile(ignoresTouch), onTotals)
        },
        Modifier.fillMaxWidth(),
    ) { (name, button), constraints ->
        val icons = ChevronSize + if (isMissingADay) WarningSize + WarningGap else 0.dp
        val whole = textWidth + (ButtonPadding * 2 + icons).roundToPx()
        val nameWidth = name.maxIntrinsicWidth(constraints.maxHeight)
        val both = nameWidth + whole <= constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val week = button.measure(loose.copy(maxWidth = minOf(whole, constraints.maxWidth)))
        val title = if (both) name.measure(loose.copy(maxWidth = constraints.maxWidth - week.width)) else null
        val height = maxOf(week.height, title?.height ?: 0)
        layout(constraints.maxWidth, height) {
            title?.placeRelative(0, (height - title.height) / 2)
            // By itself it begins where the name would, and not its padding
            val start = if (title == null) -ButtonPadding.roundToPx() else constraints.maxWidth - week.width
            week.placeRelative(start, (height - week.height) / 2)
        }
    }
}

@Composable
private fun WeekButton(
    week: PeriodTotal,
    text: String,
    isMissingADay: Boolean,
    modifier: Modifier,
    onTotals: () -> Unit,
) {
    val spoken = listOfNotNull(
        stringResource(R.string.thisWeekTotal, week.time.inWords(LocalResources.current)),
        if (isMissingADay) missingDays(week.daysMissingATime) else null,
    ).joinToString(". ")
    val action = stringResource(R.string.showTotalsAction)
    TextButton(
        onClick = onTotals,
        modifier.testTag(TestTags.WEEK_TOTAL).semantics {
            onClick(action) {
                onTotals()
                true
            }
        },
        contentPadding = PaddingValues(horizontal = ButtonPadding),
    ) {
        if (isMissingADay) {
            Icon(
                painterResource(R.drawable.ic_warning),
                contentDescription = null,
                Modifier.size(WarningSize),
                tint = LocalTotalColors.current.belowTarget,
            )
            Spacer(Modifier.width(WarningGap))
        }
        val style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
        Text(
            text,
            Modifier.weight(1f, fill = false).semantics { contentDescription = spoken },
            autoSize = FullSizeOrSmaller(style.fontSize),
            maxLines = 1,
            softWrap = false,
            style = style,
        )
        // Says that there is more behind it: a total by itself looks like something to read
        Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, Modifier.size(ChevronSize))
    }
}

private val ButtonPadding = 12.dp
private val WarningSize = 18.dp
private val WarningGap = 6.dp
private val ChevronSize = 18.dp
