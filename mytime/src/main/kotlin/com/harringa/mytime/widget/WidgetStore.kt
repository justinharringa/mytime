package com.harringa.mytime.widget

import android.content.Context
import android.content.SharedPreferences
import java.time.Instant

private const val FILE = "widgets"
private const val LIST = "list-"
private const val NOTICE = "notice-"
private const val SHOWN = "shown-"

private const val SAVED = "saved"
private const val NOT_SAVED = "notSaved"
private const val NOT_UNDONE = "notUndone"

/**
 * What is kept for each widget, by the number that Android gives it: its list, what it has done last, and what it shows.
 *
 * Android's backup has it too. On a new phone the widgets have other numbers, which Android tells the app
 * then ([move]). So a list is not forgotten just because there is no such widget: only when the user has taken it away.
 */
internal class WidgetStore(context: Context) {

    private val saved: SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun listOf(widget: Int): Long? = saved.getLong(LIST + widget, 0).takeIf { it != 0L }

    fun setList(widget: Int, list: Long) = saved.edit().putLong(LIST + widget, list).remove(NOTICE + widget).apply()

    fun forget(widgets: IntArray) = saved.edit().apply { widgets.forEach { remove(LIST + it).remove(NOTICE + it).remove(SHOWN + it) } }.apply()

    /** All at once: a new number can be the old one of another. */
    fun move(from: IntArray, to: IntArray) {
        val lists = from.map(::listOf)
        forget(from)
        saved.edit().apply {
            to.zip(lists).forEach { (widget, list) -> if (list == null) remove(LIST + widget) else putLong(LIST + widget, list) }
        }.apply()
    }

    /** The [WidgetContent.key] of what it was drawn with last. */
    fun shownOn(widget: Int): String? = saved.getString(SHOWN + widget, null)

    fun setShown(widget: Int, key: String) = saved.edit().putString(SHOWN + widget, key).apply()

    fun noticeOf(widget: Int): Notice? {
        val parts = saved.getString(NOTICE + widget, null)?.split('/') ?: return null
        val at = Instant.ofEpochMilli(parts[1].toLong())
        val all = parts[2]
        return when (parts[0]) {
            SAVED -> Notice.Saved(
                at,
                all,
                row = parts[3].toLong(),
                moment = Instant.ofEpochMilli(parts[4].toLong()),
                isCheckIn = parts[5].toBoolean(),
                gotADay = parts[6].split(',').filter { it.isNotEmpty() }.map { it.toLong() },
            )
            NOT_SAVED -> Notice.NotSaved(at, all)
            else -> Notice.NotUndone(at, all)
        }
    }

    fun setNotice(widget: Int, notice: Notice?) {
        val begins = "${notice?.at?.toEpochMilli()}/${notice?.all}"
        val value = when (notice) {
            is Notice.Saved ->
                "$SAVED/$begins/${notice.row}/${notice.moment.toEpochMilli()}/${notice.isCheckIn}/${notice.gotADay.joinToString(",")}"
            is Notice.NotSaved -> "$NOT_SAVED/$begins"
            is Notice.NotUndone -> "$NOT_UNDONE/$begins"
            null -> null
        }
        saved.edit().putString(NOTICE + widget, value).apply()
    }
}
