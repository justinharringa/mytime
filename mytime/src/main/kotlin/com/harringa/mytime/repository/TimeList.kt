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
         * The name that [typed] is, or null if there is nothing to be seen in it. On one line, and without the spaces
         * around it, which a file that is imported would not have either.
         */
        fun nameOf(typed: String): String? =
            typed.filter { it != DAMAGED }.map { if (it.isISOControl() || it.category in LINE_ENDS) ' ' else it }.joinToString("").trim()
                .takeIf { name -> name.any { !it.isWhitespace() && it.category != CharCategory.FORMAT } }

        /** What a character becomes that a program has written in another encoding. Two names can be the same then. */
        const val DAMAGED = '\uFFFD'

        /** The first [length] characters of [name], and not half of one that takes two. */
        fun cut(name: String, length: Int = LONGEST_NAME): String =
            name.take(length).let { if (it.length < name.length && it.last().isHighSurrogate()) it.dropLast(1) else it }

        /** Whether the two would be the same to a user, who may have typed one in lower case. */
        fun isSameName(one: String, other: String): Boolean = key(one) == key(other)

        /** The same for every way to write a name: see [isSameName]. */
        internal fun key(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFC).lowercase(Locale.ROOT)

        private val LINE_ENDS = setOf(CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR)
    }
}
