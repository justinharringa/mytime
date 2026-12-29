package com.harringa.mytime.transfer

import com.harringa.mytime.repository.CheckIn
import com.harringa.mytime.repository.TimeList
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
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.abs

/**
 * The file an export writes and an import reads: UTF-8 text, four values per line.
 *
 * ```
 * mytime-check-ins-v2,zone,day,list
 * 2026-01-05T09:00-05:00,America/New_York,,Work
 * 2026-01-05T17:30-05:00,,,Work
 * mytime-check-ins-end-2,,,
 * ```
 *
 * The first line is [HEADER], which names the format, its version and its columns. The last is
 * [END] and the number of check-ins: a file without it, or with another number of them, was cut
 * short on its way and is not read as if it were whole. Every line between is one check-in:
 *
 * 1. Its time as an ISO-8601 date-time: the local time, to the minute (or with the seconds and
 *    their fraction, for a check-in that has them), then the offset from UTC that local time had.
 *    Together they are one moment, so a file read back in another time zone, or after the clocks
 *    changed, gives the same check-ins. It is the local time where the check-in was made, if that
 *    is known, and where the export was made if not.
 * 2. The ID of the time zone it was made in, or nothing if that is not known. The offset does not
 *    say which one it was: several have the same.
 * 3. For shifts through midnight: the day it counts for (`2026-01-05`), or nothing where that follows
 *    from its local time and its zone, as `byDay` has it. A shift has it on each of its times. Versions
 *    of the app that did not know such shifts refuse a file with one.
 * 4. The name of the list it is in, or nothing for the one that is open when the file is read: whoever has only one
 *    list has nothing there. Versions of the app that did not know separate lists refuse a file with one.
 *
 * All of these are in use now. A version that adds columns or changes a value's meaning takes the next number
 * (`mytime-check-ins-v3,note`).
 *
 * A line may leave the offset out (`2026-01-05T09:00`). It is then a local time in the zone on the
 * line, or on the phone that reads the file if there is none. An export never writes one.
 *
 * A value may be in double quotes, as RFC 4180 has it. An export only does that to the name of a list with a comma
 * or a quote in it. No value has a line end in it. Empty values
 * at the end of a line may be missing, with their commas: Excel leaves them out further down a file.
 *
 * Version 1, of the app up to 1.5, has only the time on each line, and is read as well. Its
 * check-ins have no zone.
 */
object CheckInCsv {

    const val HEADER = "mytime-check-ins-v2,zone,day,list"

    /** The first line of a file of version 1. */
    const val HEADER_V1 = "mytime-check-ins-v1"

    /**
     * What the last line starts with. The number of check-ins in the file follows it, in the
     * same value, and then as many empty values as a check-in has columns after its time: a
     * spreadsheet that saves the file would add them.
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
     * the days. The list shows a day's check-ins in one row, and a tap on that row is also the way
     * to delete them: a file with a day too long to show would leave a list that cannot be
     * shown, and with it no way to take out what the file put in. Each list has its own days. No day of
     * real use comes near this: it is more than three a minute, all day and all night. An
     * import does not leave a day with more than this either, counting what is saved already.
     */
    const val MAX_CHECK_INS_ON_ONE_DAY = 5_000

    /**
     * How far from its date the day of a check-in can be. A shift ends on the next date at the latest, a
     * flight can go over the date line, and without a zone its date is the one where the file is read.
     */
    private const val MAX_DAYS_FROM_ITS_DATE = 3

    /** The longest line [read] takes in. A check-in that this version writes has fewer than 200. */
    const val MAX_LINE_LENGTH = 1_000

    // What a spreadsheet expects of a .csv file (RFC 4180)
    private const val LINE_END = "\r\n"

    private const val BYTE_ORDER_MARK = "\uFEFF"

    private val COLUMNS = HEADER.split(',')

    // What follows the count in the last line
    private val NO_MORE_VALUES = ",".repeat(COLUMNS.size - 1)

    // The header of any version, which may be the first of several columns
    private val LATER_HEADER = Regex("mytime-check-ins-v([1-9][0-9]{0,8})")

    private val END_LINE = Regex(Regex.escape(END) + "([0-9]{1,9})")

    private const val WRITTEN_DATE = "[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])"

    // A check-in as an export writes it (OffsetDateTime.toString): what a cut can leave the
    // start of. A month, day and time that a clock shows; seconds, if any, with 3, 6 or 9
    // digits of their fraction; an offset of hours and minutes, and seconds if it has them.
    private const val WRITTEN_TIME =
        "${WRITTEN_DATE}T([01][0-9]|2[0-3]):[0-5][0-9]" +
            "(:[0-5][0-9](\\.[0-9]{3}|\\.[0-9]{6}|\\.[0-9]{9})?)?" +
            "(Z|[+-][0-9]{2}:[0-9]{2}(:[0-9]{2})?)"

    // What a zone's ID can be, as ZoneId has it: also one of a fixed offset. Not a day or a time, which
    // would be here on a line that has lost a comma. The longest has 32. Without a limit, an import
    // could take one that makes the line too long to be read again after the next export.
    private const val ZONE_ID = "[A-Za-z+-][A-Za-z0-9~/._+:-]{0,99}"

    // The name of a list: in quotes if there are quotes or commas in it. Possessive, as is QUOTED: a line can be long.
    private const val WRITTEN_LIST = "(\"(?:[^\"]|\"\")*+\"|[^\",]*+)"

    private val WRITTEN_CHECK_IN: Pattern = Pattern.compile("$WRITTEN_TIME,($ZONE_ID)?,($WRITTEN_DATE)?,$WRITTEN_LIST")
    private val WRITTEN_CHECK_IN_V1: Pattern = Pattern.compile(WRITTEN_TIME)

    private val ZONE_ID_ONLY = Regex(ZONE_ID)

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
     * Writes [checkIns] to [output], in the order given. [zone] is for the local time of those
     * without a zone, or with one that this phone does not know. Does not close [output].
     */
    @JvmStatic
    @Throws(IOException::class)
    fun write(checkIns: List<CheckIn>, zone: ZoneId, output: OutputStream) {
        val writer = output.bufferedWriter(Charsets.UTF_8)
        // Without it, Excel takes the file for one in the encoding of the computer, and shows and saves other letters
        if (checkIns.any { checkIn -> checkIn.list.orEmpty().any { it.code > 127 } }) {
            writer.append(BYTE_ORDER_MARK)
        }
        writer.append(HEADER).append(LINE_END)
        for (checkIn in checkIns) {
            writer.append(format(checkIn, zone)).append(LINE_END)
        }
        writer.append(END).append(checkIns.size.toString()).append(NO_MORE_VALUES).append(LINE_END)
        writer.flush()
    }

    /** One check-in as a line of the file, see [write]. */
    @JvmStatic
    fun format(checkIn: CheckIn, zone: ZoneId): String =
        time(checkIn.moment, checkIn.knownZone() ?: zone) + "," + checkIn.zone.orEmpty() + "," + (checkIn.day ?: "") + "," +
            checkIn.list.orEmpty().let { if (it.any { char -> char == ',' || char == '"' }) "\"" + it.replace("\"", "\"\"") + "\"" else it }

    /** The first value of that line. Seconds that are zero are left out. */
    @JvmStatic
    fun time(moment: Instant, zone: ZoneId): String = moment.atZone(zone).toOffsetDateTime().toString()

    /**
     * Reads the whole of [input]: either every check-in in it, in the file's order, or the
     * first thing that is wrong with it. Never some of a file. Does not close [input].
     *
     * A line with neither an offset nor a time zone is a local time in [zone], and the days of
     * [MAX_CHECK_INS_ON_ONE_DAY] are the days there, where a check-in does not say which one it counts for.
     *
     * An export ends every line it writes. A file that stops in a line after the first, with
     * no line end after it, is [CsvProblem.CutShort] (after the line before it) if that line
     * is not a check-in or the right count but could be the start of a line an export writes
     * there ([isStartOfWrittenLine]): that is how a cut export looks, and why it is wrong.
     * Any other line that is wrong is named itself, line end or not. (In version 1,
     * what is left of a cut check-in may still read as a local time; then the file is CutShort after
     * that line.)
     *
     * Reads no further than the first problem, and keeps no more than [MAX_CHECK_INS]
     * check-ins and one line of [MAX_LINE_LENGTH] characters, whatever the size of the file.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun read(input: InputStream, zone: ZoneId): CsvContents {
        // Bytes that are not UTF-8 become U+FFFD, which is in neither the header nor a time, nor taken for a name
        val lines = Lines(input.bufferedReader(Charsets.UTF_8))
        val checkIns = ArrayList<CheckIn>()
        // Of each list by itself
        val onEachDay = HashMap<Pair<String?, LocalDate>, Int>()
        var format: Format? = null
        var endRead = false
        var lastLineWithText = 0
        while (true) {
            val line = lines.next() ?: break
            // Blank lines are skipped anywhere: editors and spreadsheets add them at the end
            val text = line.text?.removePrefix(if (line.number == 1) BYTE_ORDER_MARK else "")?.trim()
            if (text != null && text.isEmpty()) {
                continue
            }
            // And an empty row of a spreadsheet is a line of commas
            if (format == Format.V2 && text != null && values(text)?.all(String::isEmpty) == true) {
                continue
            }
            val lineBefore = lastLineWithText
            lastLineWithText = line.number
            if (format == null) {
                format = text?.let(::formatOf)
                if (format == null) {
                    return text?.let(::laterFormat) ?: CsvProblem.NotAnExport(line.number)
                }
                continue
            }
            if (endRead) {
                return CsvProblem.AfterTheEnd(line.number)
            }
            if (text == null) {
                return CsvProblem.LineTooLong(line.number)
            }
            val values = format.valuesOf(text, line.isCut)
            val count = values?.let(::countOf)
            if (count != null) {
                if (count != checkIns.size) {
                    return if (line.isCut && format.isStartOfWrittenLine(text, checkIns.size)) {
                        CsvProblem.CutShort(lineBefore)
                    } else {
                        CsvProblem.WrongCount(line.number, said = count, found = checkIns.size)
                    }
                }
                endRead = true
                continue
            }
            val checkIn = values?.let { checkInOf(it, zone) }
                ?: return if (line.isCut && format.isStartOfWrittenLine(text, checkIns.size)) {
                    CsvProblem.CutShort(lineBefore)
                } else {
                    CsvProblem.NotACheckIn(line.number, text, withZone = format == Format.V2, withDay = !values?.getOrNull(2).isNullOrEmpty())
                }
            if (checkIn.list == null && !values.getOrNull(3).isNullOrEmpty()) {
                // In the middle of a letter that takes several bytes
                val isHalfAName = line.isCut && values.getOrNull(3)?.last() == TimeList.DAMAGED
                return if (isHalfAName) CsvProblem.CutShort(lineBefore) else CsvProblem.NotAListName(line.number)
            }
            if (checkIns.size == MAX_CHECK_INS) {
                return CsvProblem.TooManyCheckIns
            }
            val day = checkIn.day ?: checkIn.moment.atZone(zone).toLocalDate()
            if (onEachDay.merge(checkIn.list?.let(TimeList::key) to day, 1, Int::plus)!! > MAX_CHECK_INS_ON_ONE_DAY) {
                return CsvProblem.TooManyOnOneDay(line.number, day)
            }
            checkIns += checkIn
        }
        return when {
            format == null -> CsvProblem.Empty
            !endRead -> CsvProblem.CutShort(lastLineWithText)
            else -> CsvContents.CheckIns(checkIns)
        }
    }

    private enum class Format(private val writtenCheckIn: Pattern, private val afterTheCount: String) {
        V1(WRITTEN_CHECK_IN_V1, ""),
        V2(WRITTEN_CHECK_IN, NO_MORE_VALUES),
        ;

        /**
         * The values on a line, one for each column, or null if it is not such a line. Of a line
         * that has its line end, the last ones may be missing: they are empty. Without one
         * ([isCut]), nobody can tell whether they were.
         */
        fun valuesOf(text: String, isCut: Boolean): List<String>? = when (this) {
            V1 -> listOf(text.unquoted())
            V2 -> values(text)
                ?.let { if (isCut) it else it + List(maxOf(0, COLUMNS.size - it.size)) { "" } }
                ?.takeIf { it.size == COLUMNS.size }
        }

        /**
         * Whether [text], the last of a file with no line end after it, is the start of a line,
         * but not the whole of it, that an export writes after [checkIns] check-ins: a check-in,
         * or the end line with that count. An export writes nothing after the name of a list, so a
         * value too many, or anything else that an export does not write, says that the line is not a cut one.
         */
        fun isStartOfWrittenLine(text: String, checkIns: Int): Boolean {
            val endLine = END + checkIns + afterTheCount
            if (text.length < endLine.length && endLine.startsWith(text)) {
                return true
            }
            // Did not match, but more text could have made it
            val checkIn = writtenCheckIn.matcher(text)
            return !checkIn.matches() && checkIn.hitEnd()
        }
    }

    private fun formatOf(firstLine: String): Format? = when {
        firstLine.unquoted() == HEADER_V1 -> Format.V1
        values(firstLine) == COLUMNS -> Format.V2
        else -> null
    }

    // The number of check-ins, if these are the values of the last line
    private fun countOf(values: List<String>): Int? =
        END_LINE.matchEntire(values.first())?.takeIf { values.drop(1).all(String::isEmpty) }
            ?.groupValues?.get(1)?.toInt()

    // Null if these are not the values of a check-in, of this version or a later one
    private fun checkInOf(values: List<String>, zone: ZoneId): CheckIn? {
        val zoneId = values.getOrElse(1) { "" }
        if (zoneId.isNotEmpty() && !ZONE_ID_ONLY.matches(zoneId)) {
            return null
        }
        // Without an offset, a time in a zone that this phone does not know could be any moment
        val moment = parse(values.first(), if (zoneId.isEmpty()) zone else CheckIn.zoneOrNull(zoneId)) ?: return null
        val written = values.getOrElse(2) { "" }
        val day = CheckIn.dayOrNull(written)?.takeIf { day ->
            val date = moment.atZone(zoneId.ifEmpty { null }?.let(CheckIn::zoneOrNull) ?: zone).toLocalDate()
            abs(ChronoUnit.DAYS.between(date, day)) <= MAX_DAYS_FROM_ITS_DATE
        }
        return if (day == null && written.isNotEmpty()) null else CheckIn(moment, zoneId.ifEmpty { null }, day, listOf(values))
    }

    // Null for none, and for one that the app would not have let the user type
    private fun listOf(values: List<String>): String? =
        values.getOrNull(3)?.takeIf { TimeList.DAMAGED !in it }?.let(TimeList::nameOf)?.takeIf { it.length <= TimeList.LONGEST_NAME }

    private fun laterFormat(firstLine: String): CsvProblem.NewerFormat? {
        // A spreadsheet may have put the whole line in quotes
        val firstColumn = values(firstLine)?.first() ?: return null
        val version = LATER_HEADER.matchEntire(firstColumn)?.groupValues?.get(1)
        return version?.takeIf { it.toInt() > 2 }?.let(CsvProblem::NewerFormat)
    }

    private fun parse(value: String, zone: ZoneId?): Instant? = try {
        val parsed = DATE_TIME.parse(value)
        val checkIn = if (parsed.isSupported(ChronoField.OFFSET_SECONDS)) {
            OffsetDateTime.from(parsed).toInstant()
        } else {
            // A time the clocks skip in this zone is moved on by what they skipped, as it is
            // for a check-in made in the app
            zone?.let { LocalDateTime.from(parsed).atZone(it).toInstant() }
        }
        checkIn?.takeIf { it in EARLIEST..LATEST }
    } catch (e: DateTimeException) {
        null
    }

    /**
     * The values of a line, or null if its quotes are not in order. A spreadsheet that has another
     * character than a comma between its columns takes the line for one value, and may put
     * quotes around the whole of it.
     */
    private fun values(line: String): List<String>? {
        val values = valuesBetweenCommas(line)
        return if (values?.size == 1) valuesBetweenCommas(values.single()) else values
    }

    private fun valuesBetweenCommas(line: String): List<String>? {
        val values = ArrayList<String>()
        var rest = line.trim()
        while (true) {
            val value: String
            if (rest.startsWith('"')) {
                val quoted = QUOTED.matchAt(rest, 0) ?: return null
                value = quoted.groupValues[1].replace("\"\"", "\"").trim()
                rest = rest.substring(quoted.value.length).trimStart()
                if (rest.isNotEmpty() && !rest.startsWith(',')) {
                    return null
                }
            } else {
                value = rest.substringBefore(',').trim()
                if ('"' in value) {
                    return null
                }
                rest = rest.removePrefix(rest.substringBefore(','))
            }
            values += value
            if (rest.isEmpty()) {
                return values
            }
            rest = rest.substring(1).trimStart()
        }
    }

    // In quotes, where two of them are one that belongs to the value
    private val QUOTED = Regex("\"((?:[^\"]|\"\")*+)\"")

    // In version 1. None of its values needs the quotes that a spreadsheet may put around them, so
    // there is nothing to unescape inside.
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
    data class CheckIns(val checkIns: List<CheckIn>) : CsvContents
}

/** Why a file cannot be imported. Lines are numbered from 1, as a text editor numbers them. */
sealed interface CsvProblem : CsvContents {

    /** Nothing in the file but, at most, blank lines. */
    data object Empty : CsvProblem

    /** The first line with text on it, [line], is not [CheckInCsv.HEADER], or that of an older version. */
    data class NotAnExport(val line: Int) : CsvProblem

    /** The header names format version [version], which is later than this app knows. */
    data class NewerFormat(val version: String) : CsvProblem

    /**
     * [line] reads [text], which is not a check-in.
     *
     * @param withZone whether the lines of this file have more on them than a time
     * @param withDay whether this one has something for its day, which can be what is wrong with it: Excel
     * writes a date in its own way
     */
    data class NotACheckIn @JvmOverloads constructor(
        val line: Int,
        val text: String,
        val withZone: Boolean = false,
        val withDay: Boolean = false,
    ) : CsvProblem

    /** [line] has something for its list that is no name of one, or a longer one than the app takes. */
    data class NotAListName(val line: Int) : CsvProblem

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
