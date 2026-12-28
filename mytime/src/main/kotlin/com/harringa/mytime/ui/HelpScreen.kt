package com.harringa.mytime.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.harringa.mytime.R
import com.harringa.mytime.view.inWords
import java.time.Duration

private class HelpSection(@param:StringRes val title: Int, @param:StringRes vararg val paragraphs: Int)

// What to do every day first. To add something the app can do: here, or in one of these.
private val HelpSections = listOf(
    HelpSection(R.string.helpCheckingInTitle, R.string.helpCheckingIn, R.string.helpTotals, R.string.helpPeriods),
    HelpSection(R.string.helpAnotherTimeTitle, R.string.helpAnotherTime, R.string.helpAnotherDay),
    HelpSection(R.string.helpMissingTitle, R.string.helpMissing, R.string.helpInAndOut, R.string.helpMidnight),
    HelpSection(R.string.deleteCheckInTitle, R.string.helpDeleting),
    HelpSection(R.string.helpFilesTitle, R.string.helpFiles),
)

/**
 * What the app can do, for who did not find it on the main screen. Short: about one screen.
 *
 * @param dailyTarget the total at which a day has reached its target
 * @param onUp called for the arrow in the top bar
 */
@Composable
fun HelpScreen(dailyTarget: Duration, onUp: () -> Unit) {
    val target = dailyTarget.inWords(LocalResources.current)
    TextScreen(
        title = stringResource(R.string.helpTitle),
        onUp = onUp,
        contentTag = TestTags.HELP_CONTENT,
        canTakeTheFocus = false,
    ) {
        HelpSections.forEachIndexed { index, section ->
            Heading(
                stringResource(section.title),
                if (index == 0) Modifier else Modifier.padding(top = SectionSpacing),
            )
            for (paragraph in section.paragraphs) {
                // Only one of them has a place for it
                Paragraph(stringResource(paragraph, target), Modifier.testTag(TestTags.HELP_PARAGRAPH))
            }
        }
    }
}
