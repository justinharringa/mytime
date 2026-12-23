package com.harringa.mytime.transfer

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.Reader
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.util.Locale
import java.util.regex.Pattern

/**
 * The file an export writes and an import reads: UTF-8 text, one value per line.
 *
 * ```
 * mytime-check-ins-v1
 * 2026-01-05T09:00-05:00
 * 2026-01-05T17:30-05:00
 * mytime-check-ins-end-2
 * ```
 *
 * The first line is [HEADER], which names the format and its version. The last is [END] and
 * the number of check-ins: a file without it, or with another number of them, was cut short
 * on its way and is not read as if it were whole. Every line between is one check-in as an
 * ISO-8601 date-time: the local time, to the minute (or with the seconds and
 * their fraction, for a check-in that has them), then the offset from UTC that local time had.
 * Together they are one moment, which is what the database stores, so a file read back in
 * another time zone, or after the clocks changed, gives the same check-ins.
 *
 * A line may leave the offset out (`2026-01-05T09:00`). It is then a local time on the phone
 * that reads the file. An export never writes one.
 *
 * A later version that adds columns or changes a value's meaning takes the next number
 * (`mytime-check-ins-v2,note`); this one then tells the user to update rather than guess.
 */
object CheckInCsv {

    const val HEADER = "mytime-check-ins-v1"

    /**
     * What the last line starts with. The number of check-ins in the file follows it, in the
     * same value: a second column would make a spreadsheet that saves the file add an empty
     * one to every other line.
     */
    const val END = "mytime-check-ins-end-"

    /**
     * The most check-ins [read] returns: an import holds the whole file in memory to check it
     * before it saves any of it. Twenty check-ins a day for thirteen years. An import does not
     * take the database past this number either, so that an export of what was imported is
     * never too large to import.
     */
    const val MAX_CHECK_INS = 100_000

    /**
     * The most check-ins [read] takes on one day, as the reading phone's time zone divides
     * the days. The list shows a day's check-ins in one row, and that row is also where one
     * of them is deleted, one at a time: a file with a day too long to show would leave a list
     * that cannot be shown, and with it no way to take out what the file put in. No day of
     * real use comes near this: it is more than three a minute, all day and all night. An
     * import does not leave a day with more than this either, counting what is saved already.
     */
    const val MAX_CHECK_INS_ON_ONE_DAY = 5_000

    /** The longest line [read] takes in. A check-in is at most 38 characters. */
    const val MAX_LINE_LENGTH = 1_000

    // What a spreadsheet expects of a .csv file (RFC 4180)
    private const val LINE_END = "\r\n"

    private const val BYTE_ORDER_MARK = "\uFEFF"

    // The header of version 2 on, which may be the first of several columns
    private val LATER_HEADER = Regex("mytime-check-ins-v([1-9][0-9]{0,8})")

    private val END_LINE = Regex(Regex.escape(END) + "([0-9]{1,9})")

    // A check-in as an export writes it (OffsetDateTime.toString): what a cut can leave the
    // start of. A month, day and time that a clock shows; seconds, if any, with 3, 6 or 9
    // digits of their fraction; an offset of hours and minutes, and seconds if it has them.
    private val WRITTEN_CHECK_IN: Pattern = Pattern.compile(
        "[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])T([01][0-9]|2[0-3]):[0-5][0-9]" +
            "(:[0-5][0-9](\\.[0-9]{3}|\\.[0-9]{6}|\\.[0-9]{9})?)?" +
            "(Z|[+-][0-9]{2}:[0-9]{2}(:[0-9]{2})?)",
    )

    // The moments a file may hold: those any time zone writes with a four-digit year, as a
    // spreadsheet expects. A day in from year 1 and from year 9999, since an offset is up to
    // 18 hours: an export in another zone must not write a year this would not read back.
    private val EARLIEST: Instant = Instant.parse("0001-01-02T00:00:00Z")
    private val LATEST: Instant = Instant.parse("9999-12-30T23:59:59.999999999Z")

    // A date and time with or without an offset, as strict as the ISO formatters it is made of:
    // no 30 February, no 24:00, no zone name
    private val DATE_TIME: DateTimeFormatter = DateTimeFormatterBuilder()
        .append(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        .optionalStart()
        .appendOffsetId()
        .optionalEnd()
        .toFormatter(Locale.ROOT)
        .withResolverStyle(ResolverStyle.STRICT)
        .withChronology(IsoChronology.INSTANCE)

    /**
     * Writes [checkIns] to [output], in the order given, each as its local time in [zone] and
     * the offset [zone] had then. Does not close [output].
     */
    @JvmStatic
    @Throws(IOException::class)
    fun write(checkIns: List<Instant>, zone: ZoneId, output: OutputStream) {
        val writer = output.bufferedWriter(Charsets.UTF_8)
        writer.append(HEADER).append(LINE_END)
        for (checkIn in checkIns) {
            writer.append(format(checkIn, zone)).append(LINE_END)
        }
        writer.append(END).append(checkIns.size.toString()).append(LINE_END)
        writer.flush()
    }

    /** One check-in as a line of the file. Seconds that are zero are left out. */
    @JvmStatic
    fun format(checkIn: Instant, zone: ZoneId): String =
        checkIn.atZone(zone).toOffsetDateTime().toString()

    /**
     * Reads the whole of [input]: either every check-in in it, in the file's order, or the
     * first thing that is wrong with it. Never some of a file. Does not close [input].
     *
     * A line without an offset is a local time in [zone].
     *
     * An export ends every line it writes. A file that stops in a line after the first, with
     * no line end after it, is [CsvProblem.CutShort] (after the line before it) if that line
     * is not a check-in or the right count but could be the start of a line an export writes
     * there ([isStartOfWrittenLine]): that is how a cut export looks, and why it is wrong.
     * Any other line that is wrong is named itself, line end or not. (What is left of a cut
     * check-in may still read as a local time; then the file is CutShort after that line.)
     *
     * Reads no further than the first problem, and keeps no more than [MAX_CHECK_INS]
     * check-ins and one line of [MAX_LINE_LENGTH] characters, whatever the size of the file.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun read(input: InputStream, zone: ZoneId): CsvContents {
        // Bytes that are not UTF-8 become U+FFFD, which is in neither the header nor a time
        val lines = Lines(input.bufferedReader(Charsets.UTF_8))
        val checkIns = ArrayList<Instant>()
        val onEachDay = HashMap<LocalDate, Int>()
        var headerRead = false
        var endRead = false
        var lastLineWithText = 0
        while (true) {
            val line = lines.next() ?: break
            // Blank lines are skipped anywhere: editors and spreadsheets add them at the end
            val text = line.text?.removePrefix(if (line.number == 1) BYTE_ORDER_MARK else "")?.trim()
            if (text != null && text.isEmpty()) {
                continue
            }
            val lineBefore = lastLineWithText
            lastLineWithText = line.number
            if (!headerRead) {
                when {
                    text == null -> return CsvProblem.NotAnExport(line.number)
                    text.unquoted() == HEADER -> headerRead = true
                    else -> return laterFormat(text) ?: CsvProblem.NotAnExport(line.number)
                }
                continue
            }
            if (endRead) {
                return CsvProblem.AfterTheEnd(line.number)
            }
            if (text == null) {
                return CsvProblem.LineTooLong(line.number)
            }
            val count = END_LINE.matchEntire(text.unquoted())?.groupValues?.get(1)?.toInt()
            if (count != null) {
                if (count != checkIns.size) {
                    return if (line.isCut && isStartOfWrittenLine(text, checkIns.size)) {
                        CsvProblem.CutShort(lineBefore)
                    } else {
                        CsvProblem.WrongCount(line.number, said = count, found = checkIns.size)
                    }
                }
                endRead = true
                continue
            }
            val checkIn = parse(text.unquoted(), zone)
                ?: return if (line.isCut && isStartOfWrittenLine(text, checkIns.size)) {
                    CsvProblem.CutShort(lineBefore)
                } else {
                    CsvProblem.NotACheckIn(line.number, text)
                }
            if (checkIns.size == MAX_CHECK_INS) {
                return CsvProblem.TooManyCheckIns
            }
            val day = checkIn.atZone(zone).toLocalDate()
            if (onEachDay.merge(day, 1, Int::plus)!! > MAX_CHECK_INS_ON_ONE_DAY) {
                return CsvProblem.TooManyOnOneDay(line.number, day)
            }
            checkIns += checkIn
        }
        return when {
            !headerRead -> CsvProblem.Empty
            !endRead -> CsvProblem.CutShort(lastLineWithText)
            else -> CsvContents.CheckIns(checkIns)
        }
    }

    /**
     * Whether [text], the last of a file with no line end after it, is the start of a line,
     * but not the whole of it, that an export writes after [checkIns] check-ins: a check-in,
     * or the end line with that count. An export writes no quotes and no spaces, so a closing
     * quote, or anything an export does not write, says that the line is not a cut one.
     */
    private fun isStartOfWrittenLine(text: String, checkIns: Int): Boolean {
        val endLine = END + checkIns
        if (text.length < endLine.length && endLine.startsWith(text)) {
            return true
        }
        // Did not match, but more text could have made it
        val checkIn = WRITTEN_CHECK_IN.matcher(text)
        return !checkIn.matches() && checkIn.hitEnd()
    }

    private fun laterFormat(firstLine: String): CsvProblem.NewerFormat? {
        val firstColumn = firstLine.substringBefore(',').trim().unquoted()
        val version = LATER_HEADER.matchEntire(firstColumn)?.groupValues?.get(1)
        return version?.takeIf { it != "1" }?.let(CsvProblem::NewerFormat)
    }

    private fun parse(value: String, zone: ZoneId): Instant? = try {
        val parsed = DATE_TIME.parse(value)
        val checkIn = if (parsed.isSupported(ChronoField.OFFSET_SECONDS)) {
            OffsetDateTime.from(parsed).toInstant()
        } else {
            // A time the clocks skip in this zone is moved on by what they skipped, as it is
            // for a check-in made in the app
            LocalDateTime.from(parsed).atZone(zone).toInstant()
        }
        checkIn.takeIf { it in EARLIEST..LATEST }
    } catch (e: DateTimeException) {
        null
    }

    // A spreadsheet may put a value in double quotes. None of this format's values needs them,
    // so there is nothing to unescape inside.
    private fun String.unquoted(): String =
        if (length >= 2 && startsWith('"') && endsWith('"')) substring(1, length - 1) else this

    /**
     * One line of the file: its number, from 1, and its text, or null if it is too long.
     * [isCut] if the file ends in it, with no line end after it.
     */
    private class Line(val number: Int, val text: String?, val isCut: Boolean = false)

    /** The lines of a text, whether they end in LF, CR LF or CR. */
    private class Lines(private val reader: Reader) {

        private var number = 0
        private var afterCarriageReturn = false

        /**
         * The next line, or null after the last one. Stops reading at a line that is too long:
         * the file is wrong from there, and the caller reads no more of it.
         */
        fun next(): Line? {
            var char = reader.read()
            if (afterCarriageReturn && char == '\n'.code) {
                char = reader.read()
            }
            afterCarriageReturn = false
            if (char == -1) {
                return null
            }
            number++
            val text = StringBuilder()
            while (char != -1 && char != '\n'.code && char != '\r'.code) {
                if (text.length == MAX_LINE_LENGTH) {
                    return Line(number, null)
                }
                text.append(char.toChar())
                char = reader.read()
            }
            afterCarriageReturn = char == '\r'.code
            return Line(number, text.toString(), isCut = char == -1)
        }
    }
}

/** What [CheckInCsv.read] found in a file. */
sealed interface CsvContents {

    /** The file is an export, with these check-ins in it (possibly none). */
    data class CheckIns(val checkIns: List<Instant>) : CsvContents
}

/** Why a file cannot be imported. Lines are numbered from 1, as a text editor numbers them. */
sealed interface CsvProblem : CsvContents {

    /** Nothing in the file but, at most, blank lines. */
    data object Empty : CsvProblem

    /** The first line with text on it, [line], is not [CheckInCsv.HEADER]. */
    data class NotAnExport(val line: Int) : CsvProblem

    /** The header names format version [version], which is later than this app knows. */
    data class NewerFormat(val version: String) : CsvProblem

    /** [line] reads [text], which is not a check-in. */
    data class NotACheckIn(val line: Int, val text: String) : CsvProblem

    /** [line] is longer than [CheckInCsv.MAX_LINE_LENGTH]. */
    data class LineTooLong(val line: Int) : CsvProblem

    /** More than [CheckInCsv.MAX_CHECK_INS] check-ins. */
    data object TooManyCheckIns : CsvProblem

    /**
     * With [line], the file has more than [CheckInCsv.MAX_CHECK_INS_ON_ONE_DAY] check-ins on
     * [day].
     */
    data class TooManyOnOneDay(val line: Int, val day: LocalDate) : CsvProblem

    /** The file stops after [line] without the [CheckInCsv.END] line: part of it is missing. */
    data class CutShort(val line: Int) : CsvProblem

    /** The end line, [line], says the file holds [said] check-ins, and it holds [found]. */
    data class WrongCount(val line: Int, val said: Int, val found: Int) : CsvProblem

    /** [line] has text on it, and comes after the end line. A file is one export. */
    data class AfterTheEnd(val line: Int) : CsvProblem
}
