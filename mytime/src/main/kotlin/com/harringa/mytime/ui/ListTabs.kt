package com.harringa.mytime.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.harringa.mytime.R
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * What the main screen says of one of the user's lists.
 *
 * @param checkedInSince since when the user is checked in there, or null if they are not. That goes on while another
 * list is open.
 */
data class ListTab(val id: Long, val name: String, val isOpen: Boolean, val checkedInSince: ZonedDateTime?)

/**
 * A tab for each of [lists], to go from one to another. They are as wide as each other where they all fit then, or
 * else as their names are. Where they do not fit at all, the row scrolls, and a button beside it opens a menu of all.
 *
 * @param ignoresTouch whether a touch that began then is dropped: see [ignoringTouchesThatBeginWhile]
 * @param onList called with the number of the one that the user picks, also if that is open already
 */
@Composable
internal fun ListTabs(
    lists: List<ListTab>,
    today: LocalDate,
    ignoresTouch: (wentDownAt: Long) -> Boolean,
    onList: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    val natural = remember(lists, style, density) {
        lists.map { list ->
            val text = measurer.measure(list.name, style, maxLines = 1, softWrap = false).size.width + 1
            val icon = if (list.checkedInSince == null) 0.dp else ClockSize + ClockGap
            maxOf(with(density) { text.toDp() } + icon + TabPadding * 2, LeastTab)
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth().ignoringTouchesThatBeginWhile(ignoresTouch)) {
        val room = maxWidth
        val gaps = TabGap * (lists.size - 1)
        val fit = natural.fold(gaps) { sum, width -> sum + width } <= room
        val isEven = natural.max() * lists.size + gaps <= room
        if (fit) {
            Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(TabGap)) {
                lists.forEachIndexed { index, list ->
                    Tab(list, index, lists.lastIndex, Modifier.weight(if (isEven) 1f else natural[index].value), onList)
                }
            }
        } else {
            // Not so wide that the one beside it cannot be seen: a long name ends in dots
            ScrollingTabs(lists, natural.map { minOf(it, room * MOST_OF_THE_ROW) }, room, today, onList)
        }
    }
}

@Composable
private fun ScrollingTabs(lists: List<ListTab>, widths: List<Dp>, room: Dp, today: LocalDate, onList: (Long) -> Unit) {
    val density = LocalDensity.current
    // Where each begins and ends, in pixels
    val places = remember(widths, density) {
        with(density) {
            var start = 0f
            widths.map { width -> (start..start + width.toPx()).also { start = it.endInclusive + TabGap.toPx() } }
        }
    }
    val widthOfAll = widthOfAllLists()
    // Known before anything is laid out, for the open one to be there from the first frame
    val inView = with(density) { (room - AllGap - widthOfAll).roundToPx() }
    val place = places[lists.indexOfFirst { it.isOpen }.coerceAtLeast(0)]
    // With some of the one beside it, for that to be seen to be there
    val margin = minOf(with(density) { NextToIt.toPx() }, (inView - (place.endInclusive - place.start)) / 2).coerceAtLeast(0f)
    val most = (place.start - margin).toInt().coerceAtLeast(0)
    // Of one that has no room, its start
    // Not further than the row goes, where each tab may be laid out up to a pixel wider
    val end = places.last().endInclusive + lists.size
    val least = (minOf(place.endInclusive + margin, end) - inView).toInt().coerceIn(0, most)
    val scroll = remember { ScrollState(least) }
    // Those that the user is checked in to, and cannot see that they are
    val outOfSight by remember(lists, places, inView) {
        derivedStateOf {
            lists.filterIndexed { index, list ->
                val clock = places[index].start + with(density) { (TabPadding + ClockSize / 2).toPx() } - scroll.value
                list.checkedInSince != null && clock !in 0f..inView.toFloat()
            }
        }
    }
    var picks by remember { mutableIntStateOf(0) }
    LaunchedEffect(place, inView, picks) {
        if (scroll.value !in least..most) {
            scroll.scrollTo(scroll.value.coerceIn(least, most))
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(AllGap), Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .selectableGroup()
                .fadesWhereItGoesOn(scroll, MaterialTheme.colorScheme.surface)
                .horizontalScroll(scroll),
            Arrangement.spacedBy(TabGap),
        ) {
            lists.forEachIndexed { index, list -> Tab(list, index, lists.lastIndex, Modifier.width(widths[index]), onList) }
        }
        AllLists(
            lists,
            outOfSight,
            widthOfAll,
            today,
            onList = {
                // Its tab comes into view, also if it is the one that is open
                picks++
                onList(it)
            },
        )
    }
}

// The shapes and colours of the buttons under the list, where the one that is picked stands out in the same way
@Composable
private fun Tab(list: ListTab, index: Int, last: Int, modifier: Modifier, onList: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val outside = 24.dp
    val inside = 8.dp
    val start = if (index == 0 || list.isOpen) outside else inside
    val end = if (index == last || list.isOpen) outside else inside
    val spoken = if (list.checkedInSince == null) list.name else stringResource(R.string.listCheckedIn, list.name)
    Surface(
        selected = list.isOpen,
        onClick = { onList(list.id) },
        modifier = modifier.heightIn(min = 48.dp).testTag(TestTags.LIST_TAB).semantics { role = Role.Tab },
        shape = RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end),
        color = if (list.isOpen) colors.secondary else colors.surfaceContainerHighest,
        contentColor = if (list.isOpen) colors.onSecondary else colors.onSurface,
    ) {
        Row(
            Modifier.padding(horizontal = TabPadding),
            Arrangement.Center,
            Alignment.CenterVertically,
        ) {
            if (list.checkedInSince != null) {
                Icon(
                    painterResource(R.drawable.ic_clock),
                    contentDescription = null,
                    Modifier.size(ClockSize),
                    tint = if (list.isOpen) colors.onSecondary else colors.primary,
                )
                Spacer(Modifier.width(ClockGap))
            }
            Text(
                list.name,
                Modifier.semantics { contentDescription = spoken },
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun textIsLarge() = LocalDensity.current.fontScale >= 1.5f

// The same with the clock and without: the tabs beside it would move, and one more or less of them be out of sight
@Composable
private fun widthOfAllLists(): Dp {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    val isLarge = textIsLarge()
    val shown = stringResource(R.string.allListsButton)
    return remember(shown, style, density) {
        val word = with(density) { (measurer.measure(shown, style, maxLines = 1, softWrap = false).size.width + 1).toDp() }
        val clock = ClockSize + ClockGap
        TabPadding + (if (isLarge) maxOf(word, clock) else word + clock) + ExpandSize + AfterExpand
    }
}

/** @param outOfSight those whose tab cannot be seen, and that the user is checked in to */
@Composable
private fun AllLists(lists: List<ListTab>, outOfSight: List<ListTab>, width: Dp, today: LocalDate, onList: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val all = stringResource(R.string.allLists)
    val names = outOfSight.joinToString(", ") { it.name }
    val spoken = if (outOfSight.isEmpty()) all else stringResource(R.string.allListsCheckedIn, all, names)
    Box {
        Surface(
            onClick = { open = true },
            Modifier
                .width(width)
                .heightIn(min = 48.dp)
                .testTag(TestTags.ALL_LISTS)
                .semantics(mergeDescendants = true) {
                    role = Role.DropdownList
                    contentDescription = spoken
                },
            shape = RoundedCornerShape(24.dp),
            color = colors.surfaceContainerHighest,
            contentColor = colors.onSurface,
        ) {
            Row(Modifier.padding(start = TabPadding, end = AfterExpand), Arrangement.Center, Alignment.CenterVertically) {
                if (outOfSight.isNotEmpty()) {
                    Icon(painterResource(R.drawable.ic_clock), contentDescription = null, Modifier.size(ClockSize), tint = colors.primary)
                    Spacer(Modifier.width(ClockGap))
                }
                // The tabs need the room more. What TalkBack reads has it all the same.
                if (!textIsLarge() || outOfSight.isEmpty()) {
                    Text(
                        stringResource(R.string.allListsButton),
                        Modifier.clearAndSetSemantics {},
                        maxLines = 1,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                Icon(painterResource(R.drawable.ic_expand), contentDescription = null, Modifier.size(ExpandSize))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (list in lists) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(list.name)
                            list.checkedInSince?.let {
                                Text(
                                    stringResource(R.string.checkedInSince, it.timeAndDay(today)),
                                    color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    },
                    onClick = {
                        // Once: the menu takes a moment to close
                        if (open) {
                            open = false
                            onList(list.id)
                        }
                    },
                    Modifier.semantics { selected = list.isOpen },
                    leadingIcon = {
                        if (list.isOpen) {
                            Icon(painterResource(R.drawable.ic_check), contentDescription = null)
                        } else {
                            Spacer(Modifier.size(24.dp))
                        }
                    },
                    trailingIcon = list.checkedInSince?.let {
                        {
                            Icon(painterResource(R.drawable.ic_clock), contentDescription = null, Modifier.size(ClockSize), tint = colors.primary)
                        }
                    },
                )
            }
        }
    }
}

// Of the row, for one tab where they scroll
private const val MOST_OF_THE_ROW = 0.65f
private val LeastTab = 56.dp
private val TabPadding = 14.dp
private val TabGap = 2.dp
private val ClockSize = 20.dp
private val ClockGap = 6.dp
private val ExpandSize = 24.dp
private val AfterExpand = 8.dp
private val NextToIt = 24.dp
private val AllGap = 8.dp
