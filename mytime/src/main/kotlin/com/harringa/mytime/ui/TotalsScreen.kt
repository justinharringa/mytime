package com.harringa.mytime.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.harringa.mytime.R
import com.harringa.mytime.view.inShort
import com.harringa.mytime.view.inWords
import com.harringa.mytime.view.monthAndYear
import com.harringa.mytime.view.spanOfDates
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * What the days come to by week, month or year, newest first. Each total has the average of its days
 * under it.
 *
 * @param checkIns the list of the main screen, or null until it has been read
 * @param now the clock: today's total counts up to it
 * @param list what the list is called that they are of, or null while there is only one
 * @param onUp called for the arrow in the top bar
 */
@Composable
fun TotalsScreen(checkIns: CheckInList?, list: String?, now: ZonedDateTime, onUp: () -> Unit) {
    var period by rememberSaveable { mutableStateOf(Period.WEEK) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (list == null) stringResource(R.string.totalsTitle) else stringResource(R.string.totalsOfList, list),
                        Modifier.testTag(TestTags.SCREEN_TITLE),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onUp) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.navigateUp),
                        )
                    }
                },
            )
        },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        Column(
            Modifier.padding(
                start = padding.calculateStartPadding(direction),
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(direction),
            ),
        ) {
            Periods(period, onPick = { period = it })
            if (checkIns != null) {
                val weekStart = Totals.weekStart(LocalResources.current.configuration.locales[0])
                val totals = remember(checkIns, now, weekStart, period) { Totals(checkIns, now, weekStart).all(period) }
                // Each begins at its own start
                key(period) {
                    TotalList(period, totals, now.toLocalDate(), bottom = padding.calculateBottomPadding())
                }
            }
        }
    }
}

@Composable
private fun Periods(picked: Period, onPick: (Period) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin), vertical = 8.dp)
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (period in Period.entries) {
            val name = stringResource(period.label)
            Segment(
                Control(
                    name,
                    name,
                    tag = null,
                    onClick = { onPick(period) },
                    startsAGroup = period == Period.entries.first(),
                    endsAGroup = period == Period.entries.last(),
                    isPicked = period == picked,
                    isSelected = period == picked,
                ),
                textWidth = 0,
                Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun TotalList(period: Period, totals: List<PeriodTotal>, today: LocalDate, bottom: Dp) {
    val state = rememberLazyListState()
    val step = with(LocalDensity.current) { KeyboardScrollStep.toPx() }
    val underNavigationBar = with(LocalDensity.current) { bottom.toPx() }
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    // Only to who uses keys, as on the main screen
    val showsTheFocus = focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val canScroll by remember { derivedStateOf { state.canScrollForward || state.canScrollBackward } }
    LazyColumn(
        Modifier
            .fillMaxSize()
            .then(if (showsTheFocus) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier)
            .testTag(TestTags.TOTALS)
            .scrolledByKeys(
                state,
                rememberCoroutineScope(),
                step = step,
                page = { state.layoutInfo.viewportSize.height - underNavigationBar - step },
            )
            // With nothing to scroll there is nothing for a key to do
            .focusable(enabled = canScroll, interactionSource = interactions),
        state,
        contentPadding = PaddingValues(bottom = bottom),
    ) {
        items(totals, key = { it.first.toEpochDay() }) { TotalRow(period, it, today) }
    }
}

// TalkBack reads it as one, in full words
@Composable
private fun TotalRow(period: Period, total: PeriodTotal, today: LocalDate) {
    val resources = LocalResources.current
    val dates = when (period) {
        Period.WEEK -> spanOfDates(total.first, total.last, resources, today)
        Period.MONTH -> total.first.monthAndYear(resources)
        Period.YEAR -> total.first.year.toString()
    }
    val name = if (total.isCurrent) stringResource(period.current) else dates
    val days = total.average?.let { daysAndAverage(total, it.inShort()) to daysAndAverage(total, it.inWords(resources)) }
    val missing = if (total.daysMissingATime == 0) null else missingDays(total.daysMissingATime)
    val spoken = listOfNotNull(
        name,
        dates.takeIf { total.isCurrent },
        stringResource(R.string.totalDescription, total.time.inWords(resources)),
        days?.second,
        missing,
    ).joinToString(". ")
    Column(
        Modifier
            .fillMaxWidth()
            .testTag(TestTags.TOTAL)
            .clearAndSetSemantics { contentDescription = spoken }
            .padding(horizontal = dimensionResource(R.dimen.activity_horizontal_margin), vertical = 8.dp),
    ) {
        // As a day of the main screen: the total goes under the name where they do not fit on one line
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(name, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleMedium)
            Text(
                total.time.inShort(),
                maxLines = 1,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            )
        }
        for (line in listOfNotNull(dates.takeIf { total.isCurrent }, days?.first)) {
            Text(
                line,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (missing != null) {
            Row {
                // Beside the first line, where the text takes more of them
                val line = with(LocalDensity.current) { MaterialTheme.typography.bodyMedium.lineHeight.toDp() }
                Icon(
                    painterResource(R.drawable.ic_warning),
                    contentDescription = null,
                    Modifier.height(line).width(16.dp),
                    tint = LocalTotalColors.current.belowTarget,
                )
                Spacer(Modifier.width(6.dp))
                Text(missing, color = LocalTotalColors.current.belowTarget, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

// One day is not a plural of its own: in some languages that form is for 21 as well
@Composable
private fun daysAndAverage(total: PeriodTotal, average: String): String {
    val days = total.daysOver
    return when {
        days == 1 && total.isCurrent -> stringResource(R.string.oneEarlierDay, average)
        days == 1 -> stringResource(R.string.oneDay)
        total.isCurrent -> pluralStringResource(R.plurals.earlierDaysWithAverage, days, days, average)
        else -> pluralStringResource(R.plurals.daysWithAverage, days, days, average)
    }
}

@Composable
internal fun missingDays(days: Int): String = pluralStringResource(R.plurals.daysNotCounted, days, days)

private val Period.label: Int
    get() = when (this) {
        Period.WEEK -> R.string.week
        Period.MONTH -> R.string.month
        Period.YEAR -> R.string.year
    }

private val Period.current: Int
    get() = when (this) {
        Period.WEEK -> R.string.thisWeek
        Period.MONTH -> R.string.thisMonth
        Period.YEAR -> R.string.thisYear
    }
