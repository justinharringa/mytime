package com.harringa.mytime.repository

import java.text.Normalizer
import java.util.Locale

/**
 * One of the user's lists: work, or guitar. Each has its own check-ins, days and totals, and no check-in of one
 * ever counts for another.
 *
 * @param id its number, which no other list gets, also once this one is deleted
 * @param name what the user calls it. Null for the list that everybody starts with, for as long as there has not been
 * another: there is nothing to tell it from.
 */
data class TimeList(val id: Long, val name: String?) {

    companion object {

        /** The one that everybody has at first, with all that was saved before there were others. */
        const val FIRST = 1L

        /** The most lists there can be: an imported file could make any number of them. */
        const val MOST = 50

        /** The longest name, in characters. */
        const val LONGEST_NAME = 40

        /**
         * The name that [typed] is, or null if there is nothing to be seen in it, or nothing but question marks: that is
         * what a spreadsheet program can make of every letter of a name, and of another name as well. On one line, and without the spaces
         * around it, which a file that is imported would not have either.
         */
        fun nameOf(typed: String): String? =
            typed.filter { it != DAMAGED && it != BYTE_ORDER_MARK }.map { if (it.isISOControl() || it.category in LINE_ENDS) ' ' else it }.joinToString("").trim()
                .takeIf { name -> name.any { !it.isWhitespace() && it.category != CharCategory.FORMAT && it != '?' } }

        /** What a character becomes that a program has written in another encoding. Two names can be the same then. */
        const val DAMAGED = '\uFFFD'

        /** What some text files begin with. It cannot be seen, and SQLite leaves it out where it is the first of a name. */
        private const val BYTE_ORDER_MARK = '\uFEFF'

        /** The first [length] characters of [name], and not half of one that takes two. */
        fun cut(name: String, length: Int = LONGEST_NAME): String =
            name.take(length).let { if (it.length < name.length && it.last().isHighSurrogate()) it.dropLast(1) else it }

        /**
         * [typed], which the user has made of [name], with no more than there is room for: what they put in ends early, and
         * not what was there after it.
         */
        fun withRoom(name: String, typed: String): String {
            if (typed.length <= LONGEST_NAME) {
                return typed
            }
            var start = name.commonPrefixWith(typed).length
            if (start > 0 && typed[start - 1].isHighSurrogate()) start--
            var end = name.drop(start).commonSuffixWith(typed.drop(start)).length
            if (end > 0 && typed[typed.length - end].isLowSurrogate()) end--
            val room = LONGEST_NAME - start - end
            val new = typed.substring(start, typed.length - end)
            return typed.take(start) + (if (room > 0) cut(new, room) else "") + typed.takeLast(end)
        }

        /** Whether the two would be the same to a user, who may have typed one in lower case. */
        fun isSameName(one: String, other: String): Boolean = key(one) == key(other)

        /** The same for every way to write a name: see [isSameName]. */
        internal fun key(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFC).lowercase(Locale.ROOT)

        private val LINE_ENDS = setOf(CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR)
    }
}
