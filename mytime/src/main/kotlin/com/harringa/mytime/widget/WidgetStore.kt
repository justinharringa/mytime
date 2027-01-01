package com.harringa.mytime.widget

import android.content.Context
import android.content.SharedPreferences
import java.time.Instant

private const val FILE = "widgets"
private const val LIST = "list-"
private const val NOTICE = "notice-"

private const val SAVED = "saved"
private const val NOT_SAVED = "notSaved"
private const val NOT_UNDONE = "notUndone"

/**
 * What is kept for each widget, by the number that Android gives it: its list, and what it has done last.
 *
 * Android's backup has it too. On a new phone the widgets have other numbers, which Android tells the app
 * then ([move]). So a list is not forgotten just because there is no such widget: only when the user has taken it away.
 */
internal class WidgetStore(context: Context) {

    private val saved: SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun listOf(widget: Int): Long? = saved.getLong(LIST + widget, 0).takeIf { it != 0L }

    fun setList(widget: Int, list: Long) = saved.edit().putLong(LIST + widget, list).remove(NOTICE + widget).apply()

    fun forget(widgets: IntArray) = saved.edit().apply { widgets.forEach { remove(LIST + it).remove(NOTICE + it) } }.apply()

    /** All at once: a new number can be the old one of another. */
    fun move(from: IntArray, to: IntArray) {
        val lists = from.map(::listOf)
        forget(from)
        saved.edit().apply {
            to.zip(lists).forEach { (widget, list) -> if (list == null) remove(LIST + widget) else putLong(LIST + widget, list) }
        }.apply()
    }

    fun noticeOf(widget: Int): Notice? {
        val parts = saved.getString(NOTICE + widget, null)?.split('/') ?: return null
        val at = Instant.ofEpochMilli(parts[1].toLong())
        return when (parts[0]) {
            SAVED -> Notice.Saved(
                at,
                row = parts[2].toLong(),
                moment = Instant.ofEpochMilli(parts[3].toLong()),
                isCheckIn = parts[4].toBoolean(),
                gotADay = parts[5].split(',').filter { it.isNotEmpty() }.map { it.toLong() },
            )
            NOT_SAVED -> Notice.NotSaved(at)
            else -> Notice.NotUndone(at)
        }
    }

    fun setNotice(widget: Int, notice: Notice?) {
        val at = notice?.at?.toEpochMilli()
        val value = when (notice) {
            is Notice.Saved ->
                "$SAVED/$at/${notice.row}/${notice.moment.toEpochMilli()}/${notice.isCheckIn}/${notice.gotADay.joinToString(",")}"
            is Notice.NotSaved -> "$NOT_SAVED/$at"
            is Notice.NotUndone -> "$NOT_UNDONE/$at"
            null -> null
        }
        saved.edit().putString(NOTICE + widget, value).apply()
    }
}
