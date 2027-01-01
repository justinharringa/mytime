package com.harringa.mytime.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.os.Build
import android.os.Bundle
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.harringa.mytime.R
import com.harringa.mytime.ui.NextCheckIn.Line
import com.harringa.mytime.ui.nameOnTheButton
import com.harringa.mytime.view.PhoneClock
import com.harringa.mytime.view.asText
import com.harringa.mytime.view.inOnePiece
import com.harringa.mytime.view.inShort
import com.harringa.mytime.view.inWords
import com.harringa.mytime.view.toSpeak
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Draws a [WidgetContent] for each size that a widget has on its home screen.
 *
 * The launcher shows it, and nothing here can ask how it came out. So what goes in is measured before: as much of it as fits,
 * in the size of the text that the user has set, or smaller, but not smaller than it is for who has set none. What is left out
 * is still there for TalkBack, other than a total that goes on.
 */
internal class WidgetViews(private val context: Context) {

    private val resources = context.resources
    private val density = resources.displayMetrics.density
    private val clock = PhoneClock(context)

    fun of(widget: Int, content: WidgetContent, otherNames: List<String>, options: Bundle?): RemoteViews {
        val shown = Shown(widget, content, otherNames)
        val sizes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) options?.sizes().orEmpty() else emptyList()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sizes.isNotEmpty()) {
            return RemoteViews(sizes.associateWith { shown.at(it.width, it.height) })
        }
        fun option(name: String, otherwise: Float) = options?.getInt(name)?.takeIf { it > 0 }?.toFloat() ?: otherwise
        val narrow = option(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, LEAST_WIDTH)
        val low = option(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, LEAST_HEIGHT)
        // The phone on its side, and upright
        return RemoteViews(
            shown.at(option(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, narrow), low),
            shown.at(narrow, option(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, low)),
        )
    }

    private fun Bundle.sizes(): List<SizeF> =
        @Suppress("DEPRECATION") getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            .orEmpty().distinct().take(MOST_SIZES)

    /** The size of a text that is [sp], in dp, [share] of the way from what it is for everybody to what the user has set. */
    private fun textSize(sp: Float, share: Float): Float {
        val asSet = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics) / density
        return if (share < 0) minOf(asSet, sp) * (1 + share) else sp + (asSet - sp) * share
    }

    // From what the user has set down to what is usual
    private val shares: List<Float> = if (textSize(MEDIUM, 1f) > MEDIUM) listOf(1f, 0.75f, 0.5f, 0.25f, 0f) else listOf(1f)

    // As a TextView has it: bolder if the user has set that, and with the height that some scripts need
    private val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
        val usual = Typeface.create("sans-serif", Typeface.NORMAL)
        typeface = usual
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val bolder = resources.configuration.fontWeightAdjustment
            if (bolder != 0 && bolder != Configuration.FONT_WEIGHT_ADJUSTMENT_UNDEFINED) {
                typeface = Typeface.create(usual, (NORMAL_WEIGHT + bolder).coerceIn(1, BOLDEST), false)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            isElegantTextHeight = true
        }
    }

    // It goes from 9 hours to 10 by itself. Not in every script are all digits as wide as each other.
    private val widestTotal = ('0'..'9').map { "$it${it}h $it${it}m".inOnePiece().inTheDigitsOfTheClock() }.maxBy { widthOf(it, LARGE) }

    // Android's clock has those of the phone's language, and the total that stays is to look the same
    private fun String.inTheDigitsOfTheClock(): String {
        val zero = DecimalFormatSymbols.getInstance(Locale.getDefault()).zeroDigit
        return map { if (it in '0'..'9') zero + (it - '0') else it }.joinToString("")
    }

    // Not in an apply(): a paint has a density of its own
    private fun paintAt(size: Float): TextPaint = paint.also { it.textSize = size * density }

    private fun widthOf(text: String, size: Float): Float = ceil(paintAt(size).measureText(text)) / density

    private fun widthOfTheWidestWord(text: String, size: Float): Float = text.split(' ').maxOf { widthOf(it, size) }

    private fun heightOf(text: String, size: Float, width: Float = Float.MAX_VALUE): Float {
        val pixels = if (width == Float.MAX_VALUE) Int.MAX_VALUE / 2 else (width * density).toInt().coerceAtLeast(1)
        return StaticLayout.Builder.obtain(text, 0, text.length, paintAt(size), pixels)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setUseLineSpacingFromFallbacks(true) }
            .build().height / density
    }

    /** One content, in words. */
    private inner class Shown(private val widget: Int, private val content: WidgetContent, private val otherNames: List<String>) {

        private val button: String = resources.getString(
            when (content.button) {
                WidgetContent.Button.CHECK_IN -> R.string.checkInButton
                WidgetContent.Button.CHECK_OUT -> R.string.checkOutButton
                WidgetContent.Button.SAVED -> R.string.savedButton
                WidgetContent.Button.UNDO -> R.string.undoButton
                WidgetContent.Button.OPEN_THE_APP -> R.string.widgetOpenButton
                WidgetContent.Button.PICK_A_LIST -> R.string.widgetPickListButton
            },
        )

        private val isMain = content.button == WidgetContent.Button.CHECK_IN || content.button == WidgetContent.Button.CHECK_OUT

        private val day: String? = content.total?.day?.asText(resources, content.today)

        // How things are, with the longest first if there is more than one way to say it
        private val lines: List<String> = when (val says = content.says) {
            is WidgetContent.Says.HowThingsAre -> says.line.inWords()
            is WidgetContent.Says.JustSaved ->
                listOf(resources.getString(if (says.isCheckIn) R.string.checkedInAt else R.string.checkedOutAt, clock.timeInOnePiece(says.moment)))
            WidgetContent.Says.NotSaved -> listOf(resources.getString(R.string.checkInNotSavedTitle))
            WidgetContent.Says.NotUndone -> listOf(resources.getString(R.string.notUndoneTitle))
            WidgetContent.Says.NotRead -> listOf(resources.getString(R.string.checkInsNotReadTitle))
            WidgetContent.Says.ListIsGone -> listOf(resources.getString(R.string.widgetListIsGone))
            WidgetContent.Says.NoListPicked -> listOf(resources.getString(R.string.widgetNoList))
        }

        private fun Line.inWords(): List<String> = when (this) {
            is Line.CheckedInSince -> listOf(resources.getString(R.string.checkedInSince, clock.timeAndDay(moment, content.today)))
            is Line.CheckedOutAt -> listOfNotNull(
                goesOnWith?.let {
                    resources.getString(
                        R.string.checkedOutAtGoesOn, clock.timeAndDay(moment, content.today), it.asText(resources, content.today),
                    )
                },
                resources.getString(R.string.checkedOutAt, clock.timeInOnePiece(moment)),
            )
            is Line.OpenSince -> listOf(resources.getString(R.string.openSince, clock.timeAndDay(moment, content.today)))
            is Line.LaterToday -> listOf(
                if (moment.toLocalDate() == content.today) {
                    resources.getString(R.string.laterToday, clock.timeInOnePiece(moment))
                } else {
                    resources.getString(R.string.laterThanToday, clock.timeAndDay(moment, content.today))
                },
            )
            // The app says the next two of a time that is set, and here there is none
            is Line.AlreadySaved, is Line.WouldBe -> emptyList()
            Line.NotCheckedInToday -> listOf(resources.getString(R.string.notCheckedInToday))
        }

        private val fixedTotal: String? = (content.total as? WidgetContent.Total.Fixed)?.worked?.inShort()?.inOnePiece()?.inTheDigitsOfTheClock()

        fun at(width: Float, height: Float): RemoteViews = wide(width, height) ?: small(width, height)

        // ---- With the room for more than the button ----

        private fun wide(width: Float, height: Float): RemoteViews? {
            for (share in shares) {
                val buttonSize = textSize(MEDIUM, share)
                val beside = width - WIDE_PADDING - maxOf(LEAST_BUTTON, widthOf(button, buttonSize) + BUTTON_PADDING)
                if (beside <= 0 || heightOf(button, buttonSize) > height) {
                    continue
                }
                val label = label(beside, textSize(SMALL, share)) ?: continue
                val labelHeight = if (label.isEmpty()) 0f else heightOf(label, textSize(SMALL, share))
                fun fits(line: String, size: Float, above: Float) =
                    widthOfTheWidestWord(line, size) <= beside && labelHeight + above + heightOf(line, size, beside) <= height - WIDE_MARGIN
                if (content.total == null) {
                    val words = lines.firstOrNull { fits(it, textSize(MEDIUM, share), above = 0f) } ?: continue
                    return wide(share, label, line = null, words)
                }
                val total = heightOf(widestTotal, textSize(LARGE, share))
                if (widthOf(widestTotal, textSize(LARGE, share)) > beside || labelHeight + total > height - WIDE_MARGIN) {
                    continue
                }
                return wide(share, label, lines.firstOrNull { fits(it, textSize(SMALL, share), above = total) }, words = null)
            }
            return null
        }

        // Empty for none, or null if there is no room for it
        private fun label(width: Float, size: Float): String? {
            val name = content.name
            val isSaved = content.button == WidgetContent.Button.UNDO && name == null
            val after = day ?: if (isSaved) resources.getString(R.string.savedButton) else null
            if (name == null) {
                return after.orEmpty().takeIf { widthOf(it, size) <= width }
            }
            fun withName(shortened: String) = if (after == null) shortened else resources.getString(R.string.listAndTime, shortened, after)
            return when {
                widthOf(withName(name), size) <= width -> withName(name)
                // The day that it is anyway goes before a part of the name does
                content.total?.day == content.today -> shortened(name, width, size)
                // The launcher would cut off the day, and not the name
                else -> shortened(name, width - widthOf(withName(""), size), size)?.takeIf { it.length > LEAST_OF_A_NAME }?.let(::withName)
            }
        }

        /**
         * As much of [name] as there is room for: its start, or its start and its end if another list would look the same with
         * that, or what is different in it. Null if there is no room to tell them apart.
         */
        private fun shortened(name: String, width: Float, size: Float): String? {
            if (widthOf(name, size) <= width) {
                return name
            }
            return listOf(TextUtils.TruncateAt.END, TextUtils.TruncateAt.MIDDLE).firstNotNullOfOrNull { where ->
                cut(name, where, width, size).takeIf { short ->
                    otherNames.none { other -> cut(other, where, width, size).let { looksLike(short, it, isCut = it != other) } }
                }
            } ?: whatIsDifferentIn(name, width, size)
        }

        private fun cut(what: String, where: TextUtils.TruncateAt, width: Float, size: Float): String {
            var room = width
            while (true) {
                val short = TextUtils.ellipsize(what, paintAt(size), (room * density).coerceAtLeast(0f), where).toString()
                // In some scripts, a letter becomes a wider one when it is the last
                if (short.isEmpty() || widthOf(short, size) <= width) {
                    return short
                }
                room -= 1f
            }
        }

        // One letter more before the dots does not tell two names apart
        private fun looksLike(name: String, other: String, isCut: Boolean): Boolean {
            val (start, itsStart) = listOf(name, other).map { it.trimEnd('…', ' ') }
            return name == other || isCut && (start.startsWith(itsStart) || itsStart.startsWith(start))
        }

        // From the last word on with which there is something in it that no other name has
        private fun whatIsDifferentIn(name: String, width: Float, size: Float): String? =
            name.indices.reversed().filter { it > 0 && name[it - 1] == ' ' && name[it] != ' ' }.firstNotNullOfOrNull { from ->
                cut("…" + name.substring(from), TextUtils.TruncateAt.END, width, size).takeIf { short ->
                    val part = short.trim('…', ' ')
                    part.isNotEmpty() && otherNames.none { part in it }
                }
            }

        private fun wide(share: Float, label: String, line: String?, words: String?) =
            RemoteViews(context.packageName, R.layout.widget_wide).apply {
                text(R.id.widget_label, label.ifEmpty { null }, textSize(SMALL, share))
                if (content.name != null) {
                    setContentDescription(R.id.widget_label, listOfNotNull(content.name, day).joinToString().toSpeak())
                }
                total(R.id.widget_running, R.id.widget_total, textSize(LARGE, share), isShown = true)
                text(R.id.widget_line, line, textSize(SMALL, share))
                text(R.id.widget_words, words, textSize(MEDIUM, share))
                val (shown, other) = (R.id.widget_button to R.id.widget_other_button).let { if (isMain) it else it.second to it.first }
                text(shown, button, textSize(MEDIUM, share))
                setContentDescription(shown, description(shownLine = words ?: line))
                setOnClickPendingIntent(shown, onButton())
                text(other, null, textSize(MEDIUM, share))
                setOnClickPendingIntent(android.R.id.background, CheckInWidget.openTheApp(context, content.list))
            }

        // ---- The button alone ----

        /** What there is under what the button says. */
        private inner class Under(val name: String?, val hasTotal: Boolean, val line: String?) {
            val total: String? = if (hasTotal) "$day $widestTotal" else null
        }

        private fun small(width: Float, height: Float): RemoteViews {
            if (content.button == WidgetContent.Button.UNDO) {
                savedWithUndo(width, height)?.let { return it }
            }
            val beside = width - SMALL_PADDING
            val line = lines.lastOrNull()
            // The name of the list is the last to go: without it, the button of another widget says the same
            val under = listOf(
                Under(content.name, content.total != null, line.takeIf { content.total == null }),
                Under(content.name, hasTotal = false, line = null),
            )
            fun Under.fits(share: Float): Boolean {
                val size = textSize(SMALLEST, share)
                val high = listOfNotNull(
                    heightOf(button, textSize(SMALL_BUTTON, share), beside),
                    name?.let { heightOf(it, size) },
                    this.line?.let { heightOf(it, size, beside) },
                    total?.let { heightOf(it, size) },
                ).sum()
                return high <= height && widthOfTheWidestWord(button, textSize(SMALL_BUTTON, share)) <= beside &&
                    (this.line == null || widthOfTheWidestWord(this.line, size) <= beside) &&
                    (total == null || widthOf(total, size) + DAY_AND_TOTAL_GAP <= beside)
            }
            fun Under.tellsTheList(share: Float) = name == null || shortened(name, beside, textSize(SMALLEST, share)) != null
            // Rather a smaller text than one that two lists have
            for (isToTell in listOf(true, false)) {
                fun Under.canBe(share: Float) = fits(share) && (!isToTell || tellsTheList(share))
                for (most in under) {
                    shares.firstOrNull { most.canBe(it) }?.let { return small(it, most, beside) }
                }
                under.last().takeIf { it.name != null && it.canBe(LESS) }?.let { return small(LESS, it, beside) }
            }
            // No launcher should make it as small as this
            val share = TIGHT_SHARES.firstOrNull { share ->
                val size = textSize(SMALL_BUTTON, share)
                widthOfTheWidestWord(button, size) <= beside && heightOf(button, size, beside) <= height
            } ?: TIGHT_SHARES.last()
            return small(share, Under(name = null, hasTotal = false, line = null), beside)
        }

        private fun small(share: Float, under: Under, beside: Float) = RemoteViews(context.packageName, R.layout.widget_small).apply {
            val parts = if (isMain) SMALL_MAIN else SMALL_OTHER
            (if (isMain) SMALL_OTHER else SMALL_MAIN).let { setViewVisibility(it.all, View.GONE) }
            setViewVisibility(R.id.widget_small_saved, View.GONE)
            setViewVisibility(parts.all, View.VISIBLE)
            text(parts.text, button, textSize(SMALL_BUTTON, share))
            if (content.says is WidgetContent.Says.JustSaved) {
                // TalkBack says this one when it changes, and the button alone would not tell what happened
                setContentDescription(parts.text, listOf(lines.single(), button).joinToString().toSpeak())
            }
            val size = textSize(SMALLEST, share)
            text(parts.list, under.name?.let { shortened(it, beside, size) ?: cut(it, TextUtils.TruncateAt.END, beside, size) }, size)
            under.name?.let { setContentDescription(parts.list, it.toSpeak()) }
            text(parts.line, under.line, size)
            text(parts.day, if (under.hasTotal) day else null, size)
            if (under.hasTotal) {
                setContentDescription(parts.day, listOfNotNull(lines.firstOrNull(), day).joinToString().toSpeak())
            }
            total(parts.running, parts.total, size, under.hasTotal)
            setContentDescription(
                parts.all,
                // All of it is one thing to TalkBack, which reads the texts on it if nothing else is said
                if (under.hasTotal && content.total is WidgetContent.Total.Running && under.name == content.name) {
                    null
                } else {
                    description(shownLine = under.line, withTotal = true)
                },
            )
            setOnClickPendingIntent(parts.all, onButton())
        }

        // Null if there is no room for both
        private fun savedWithUndo(width: Float, height: Float): RemoteViews? {
            val names = content.name?.let { listOf(it, nameOnTheButton(it, otherNames + it)).distinct() }
            return if (names == null) {
                savedWithUndo(width, height, lines.single())
            } else {
                names.firstNotNullOfOrNull { savedWithUndo(width, height, resources.getString(R.string.listAndTime, it, lines.single())) }
            }
        }

        private fun savedWithUndo(width: Float, height: Float, line: String): RemoteViews? {
            val share = shares.firstOrNull { share ->
                val size = textSize(SMALL, share)
                val undo = maxOf(LEAST_UNDO, heightOf(button, textSize(MEDIUM, share)))
                widthOfTheWidestWord(line, size) <= width - SAVED_PADDING &&
                    heightOf(line, size, width - SAVED_PADDING) + SAVED_GAP + undo <= height - SAVED_PADDING &&
                    widthOf(button, textSize(MEDIUM, share)) + BUTTON_PADDING <= width - SAVED_PADDING
            } ?: return null
            return RemoteViews(context.packageName, R.layout.widget_small).apply {
                setViewVisibility(SMALL_MAIN.all, View.GONE)
                setViewVisibility(SMALL_OTHER.all, View.GONE)
                setViewVisibility(R.id.widget_small_saved, View.VISIBLE)
                text(R.id.widget_small_saved_line, line, textSize(SMALL, share))
                text(R.id.widget_small_undo, button, textSize(MEDIUM, share))
                setOnClickPendingIntent(R.id.widget_small_undo, onButton())
                setOnClickPendingIntent(R.id.widget_small_saved, CheckInWidget.openTheApp(context, content.list))
            }
        }

        // ---- What both have ----

        private fun RemoteViews.text(id: Int, text: String?, size: Float) {
            setViewVisibility(id, if (text == null) View.GONE else View.VISIBLE)
            if (text != null) {
                setTextViewText(id, text)
                // Not in sp: if the user sets another size, what was measured stays true until the next look
                setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, size)
                setContentDescription(id, text.toSpeak())
            }
        }

        private fun RemoteViews.total(running: Int, fixed: Int, size: Float, isShown: Boolean) {
            text(fixed, fixedTotal.takeIf { isShown }, size)
            (content.total as? WidgetContent.Total.Fixed)?.let { setContentDescription(fixed, it.worked.inWords(resources)) }
            val since = (content.total as? WidgetContent.Total.Running)?.since.takeIf { isShown }
            setViewVisibility(running, if (since == null) View.GONE else View.VISIBLE)
            if (since != null) {
                setString(running, "setTimeZone", zoneWhereItIsMidnightAt(since))
                setCharSequence(running, "setFormat12Hour", AS_A_TOTAL)
                setCharSequence(running, "setFormat24Hour", AS_A_TOTAL)
                setTextViewTextSize(running, TypedValue.COMPLEX_UNIT_DIP, size)
            }
        }

        // What the button says, and what is not to be seen beside it
        private fun description(shownLine: String?, withTotal: Boolean = false): String {
            // One that goes on is not read: this stays as it is
            val worked = (content.total as? WidgetContent.Total.Fixed)?.worked?.takeIf { withTotal }?.inWords(resources)
            return listOfNotNull(
                button,
                content.name,
                worked?.let { "$day $it" },
                lines.firstOrNull().takeIf { it != shownLine || withTotal },
            ).joinToString().toSpeak()
        }

        private fun onButton(): PendingIntent = when (content.button) {
            WidgetContent.Button.CHECK_IN, WidgetContent.Button.CHECK_OUT, WidgetContent.Button.SAVED ->
                CheckInWidget.tap(context, widget, content.key)
            WidgetContent.Button.UNDO -> CheckInWidget.undo(context, widget, (content.says as WidgetContent.Says.JustSaved).row)
            WidgetContent.Button.OPEN_THE_APP -> CheckInWidget.openTheApp(context, content.list)
            WidgetContent.Button.PICK_A_LIST -> CheckInWidget.pickAList(context, widget)
        }
    }

    private class Parts(val all: Int, val text: Int, val list: Int, val line: Int, val day: Int, val running: Int, val total: Int)

    internal companion object {

        // The sizes of the texts
        private const val LARGE = 26f
        private const val SMALL_BUTTON = 18f
        private const val MEDIUM = 16f
        private const val SMALL = 13f
        private const val SMALLEST = 12f

        // What the layouts have beside the texts, and one more here, as each part is rounded to whole pixels
        private const val WIDE_PADDING = 18f + 12f + 8f + 1f
        private const val WIDE_MARGIN = 12f
        private const val LEAST_BUTTON = 108f
        private const val BUTTON_PADDING = 32f
        private const val SMALL_PADDING = 24f + 1f
        private const val DAY_AND_TOTAL_GAP = 4f
        private const val SAVED_PADDING = 16f + 1f
        private const val SAVED_GAP = 4f
        private const val LEAST_UNDO = 48f

        // As in check_in_widget.xml, for a launcher that does not say
        private const val LEAST_WIDTH = 110f
        private const val LEAST_HEIGHT = 40f

        private const val NORMAL_WEIGHT = 400
        private const val BOLDEST = 1000

        // Android takes no more
        private const val MOST_SIZES = 16

        private const val LEAST_OF_A_NAME = 6

        // For the name of a list, which is not to go if it only needs a little
        private const val LESS = -0.1f

        private val TIGHT_SHARES = listOf(0f, -0.1f, -0.2f, -0.3f, -0.4f, -0.5f)

        // As Duration.inShort() has it
        private const val AS_A_TOTAL = "H'h'\u00A0mm'm'"

        private val SMALL_MAIN = Parts(
            R.id.widget_small_button, R.id.widget_small_button_text, R.id.widget_small_button_list, R.id.widget_small_button_line,
            R.id.widget_small_button_day, R.id.widget_small_button_running, R.id.widget_small_button_total,
        )
        private val SMALL_OTHER = Parts(
            R.id.widget_small_other, R.id.widget_small_other_text, R.id.widget_small_other_list, R.id.widget_small_other_line,
            R.id.widget_small_other_day, R.id.widget_small_other_running, R.id.widget_small_other_total,
        )

        private const val MINUTES_OF_A_DAY = 24 * 60

        /**
         * A time zone in which a clock shows 0:00 at [moment], a whole minute, and so after that how long ago it was.
         *
         * Android has a clock that goes by itself in a widget, and a stopwatch, but that one counts seconds. No more than 12 hours from UTC,
         * as real zones are: more than 18 would stop the launcher.
         */
        fun zoneWhereItIsMidnightAt(moment: Instant): String {
            val utc = moment.atZone(ZoneOffset.UTC).let { it.hour * 60 + it.minute }
            val offset = if (utc > MINUTES_OF_A_DAY / 2) MINUTES_OF_A_DAY - utc else -utc
            return String.format(Locale.ROOT, "GMT%s%02d:%02d", if (offset < 0) "-" else "+", abs(offset) / 60, abs(offset) % 60)
        }
    }
}
