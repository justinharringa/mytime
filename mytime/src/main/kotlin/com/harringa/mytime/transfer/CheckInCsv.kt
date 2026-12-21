package com.harringa.mytime.transfer

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.Reader
import java.time.LocalDateTime
import java.time.format.DateTimeParseException

/**
 * The file an export writes and an import reads: UTF-8 text, one value per line.
 *
 * ```
 * mytime-check-ins-v1
 * 2026-01-05T09:00
 * 2026-01-05T17:30
 * ```
 *
 * The first line is [HEADER], which names the format and its version. Every other line is one
 * check-in as an ISO-8601 local date-time, to the minute, or with the seconds (and their
 * fraction) for a check-in that has them. A local time, as the app shows it: the file has no
 * time zone.
 *
 * A later version that adds columns or changes a value's meaning takes the next number
 * (`mytime-check-ins-v2,note`); this one then tells the user to update rather than guess.
 */
object CheckInCsv {

    const val HEADER = "mytime-check-ins-v1"

    /**
     * The most check-ins [read] returns: an import holds the whole file in memory to check it
     * before it saves any of it. Twenty check-ins a day for thirteen years.
     */
    const val MAX_CHECK_INS = 100_000

    /** The longest line [read] takes in. A check-in is at most 29 characters. */
    const val MAX_LINE_LENGTH = 1_000

    // What a spreadsheet expects of a .csv file (RFC 4180)
    private const val LINE_END = "\r\n"

    private const val BYTE_ORDER_MARK = "\uFEFF"

    // The header of version 2 on, which may be the first of several columns
    private val LATER_HEADER = Regex("mytime-check-ins-v([1-9][0-9]{0,8})")

    // The years that are written with four digits, as the header comment says and a
    // spreadsheet expects; also far inside what the database can store
    private val YEARS = 1..9999

    /** Writes [checkIns] to [output], in the order given. Does not close [output]. */
    @JvmStatic
    @Throws(IOException::class)
    fun write(checkIns: List<LocalDateTime>, output: OutputStream) {
        val writer = output.bufferedWriter(Charsets.UTF_8)
        writer.append(HEADER).append(LINE_END)
        for (checkIn in checkIns) {
            // LocalDateTime.toString leaves out seconds that are zero
            writer.append(checkIn.toString()).append(LINE_END)
        }
        writer.flush()
    }

    /**
     * Reads the whole of [input]: either every check-in in it, in the file's order, or the
     * first thing that is wrong with it. Never some of a file. Does not close [input].
     *
     * Reads no further than the first problem, and keeps no more than [MAX_CHECK_INS]
     * check-ins and one line of [MAX_LINE_LENGTH] characters, whatever the size of the file.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun read(input: InputStream): CsvContents {
        // Bytes that are not UTF-8 become U+FFFD, which is in neither the header nor a time
        val lines = Lines(input.bufferedReader(Charsets.UTF_8))
        val checkIns = ArrayList<LocalDateTime>()
        var headerRead = false
        while (true) {
            val line = lines.next() ?: break
            // Blank lines are skipped anywhere: editors and spreadsheets add them at the end
            val text = line.text?.removePrefix(if (line.number == 1) BYTE_ORDER_MARK else "")?.trim()
            if (text != null && text.isEmpty()) {
                continue
            }
            if (!headerRead) {
                when {
                    text == null -> return CsvProblem.NotAnExport(line.number)
                    text.unquoted() == HEADER -> headerRead = true
                    else -> return laterFormat(text) ?: CsvProblem.NotAnExport(line.number)
                }
                continue
            }
            if (text == null) {
                return CsvProblem.LineTooLong(line.number)
            }
            val checkIn = parse(text.unquoted()) ?: return CsvProblem.NotACheckIn(line.number, text)
            if (checkIns.size == MAX_CHECK_INS) {
                return CsvProblem.TooManyCheckIns
            }
            checkIns += checkIn
        }
        return if (headerRead) CsvContents.CheckIns(checkIns) else CsvProblem.Empty
    }

    private fun laterFormat(firstLine: String): CsvProblem.NewerFormat? {
        val firstColumn = firstLine.substringBefore(',').trim().unquoted()
        val version = LATER_HEADER.matchEntire(firstColumn)?.groupValues?.get(1)
        return version?.takeIf { it != "1" }?.let(CsvProblem::NewerFormat)
    }

    // LocalDateTime.parse is strict: no 30 February, no 24:00, no time zone
    private fun parse(value: String): LocalDateTime? = try {
        LocalDateTime.parse(value).takeIf { it.year in YEARS }
    } catch (e: DateTimeParseException) {
        null
    }

    // A spreadsheet may put a value in double quotes. None of this format's values needs them,
    // so there is nothing to unescape inside.
    private fun String.unquoted(): String =
        if (length >= 2 && startsWith('"') && endsWith('"')) substring(1, length - 1) else this

    /** One line of the file: its number, from 1, and its text, or null if it is too long. */
    private class Line(val number: Int, val text: String?)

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
            return Line(number, text.toString())
        }
    }
}

/** What [CheckInCsv.read] found in a file. */
sealed interface CsvContents {

    /** The file is an export, with these check-ins in it (possibly none). */
    data class CheckIns(val checkIns: List<LocalDateTime>) : CsvContents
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
}
