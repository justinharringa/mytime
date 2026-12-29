package com.harringa.mytime.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.harringa.mytime.R

/**
 * A screen of text that scrolls, opened from the main screen's menu: Settings, Help and About. An
 * arrow in the bar at the top goes back.
 *
 * All of the text is there at once rather than row by row as it scrolls into view: it is a
 * hundred or two short texts at most, and the place the user had scrolled to survives a rotation.
 *
 * @param onUp called for the arrow
 * @param contentTag what the tests find the text by
 * @param canTakeTheFocus whether something in the text can: a link, or a setting. A keyboard scrolls the text
 * once that has the focus. Otherwise the arrow is all there is to have it, and the keys scroll
 * the text from there.
 * @param margins around the text
 * @param isTypedIn whether there is something to type in it: then it ends where the keyboard begins
 */
@Composable
internal fun TextScreen(
    title: String,
    onUp: () -> Unit,
    contentTag: String,
    canTakeTheFocus: Boolean,
    margins: PaddingValues = PaddingValues(
        horizontal = dimensionResource(R.dimen.activity_horizontal_margin),
        vertical = dimensionResource(R.dimen.activity_vertical_margin),
    ),
    isTypedIn: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scrollState = rememberScrollState()
    val underNavigationBar = remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val step = with(density) { KeyboardScrollStep.toPx() }
    val scrolledByKeys = Modifier.scrolledByKeys(
        scrollState,
        rememberCoroutineScope(),
        step = step,
        // What can be read, less a step, so the eye finds its place again
        page = { scrollState.viewportSize - underNavigationBar.floatValue - step },
    )
    Scaffold(
        modifier = if (canTakeTheFocus) Modifier else scrolledByKeys,
        topBar = {
            TopAppBar(
                title = { Text(title, Modifier.testTag(TestTags.SCREEN_TITLE)) },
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
        val layoutDirection = LocalLayoutDirection.current
        underNavigationBar.floatValue = with(density) { padding.calculateBottomPadding().toPx() }
        Column(
            Modifier
                .fillMaxSize()
                // From the bar at the top, not from behind it: what is scrolled to the top,
                // by a key or because it has the focus, can be seen
                .padding(top = padding.calculateTopPadding())
                .testTag(contentTag)
                .then(if (isTypedIn) Modifier.imePadding() else Modifier)
                .then(if (canTakeTheFocus) scrolledByKeys else Modifier)
                .verticalScroll(scrollState)
                // Inside the scrolling, so the text runs on under the navigation bar and its
                // end still comes clear of it
                .padding(
                    start = padding.calculateStartPadding(layoutDirection),
                    end = padding.calculateEndPadding(layoutDirection),
                    bottom = padding.calculateBottomPadding(),
                )
                .padding(margins),
            content = content,
        )
    }
}

/** The room above the heading of each section but the first. */
internal val SectionSpacing = 24.dp
private val ParagraphSpacing = 8.dp

/** The title of a section, which TalkBack can go to from the one before it. */
@Composable
internal fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
    )
}

@Composable
internal fun Paragraph(text: String, modifier: Modifier = Modifier) =
    Paragraph(AnnotatedString(text), modifier)

@Composable
internal fun Paragraph(text: AnnotatedString, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(top = ParagraphSpacing),
        style = MaterialTheme.typography.bodyMedium,
    )
}
