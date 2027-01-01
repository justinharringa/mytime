package com.harringa.mytime.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.harringa.mytime.databaseDispatcher
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.repository.TimeList
import com.harringa.mytime.ui.MyTimeTheme
import com.harringa.mytime.ui.WidgetListDialog
import com.harringa.mytime.withoutMessages
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "WidgetListActivity"

/**
 * Asks which list a widget is for: when it is put on the home screen, when the user asks to change it there, or from a widget that
 * has none. With only one list, there is nothing to ask, and nothing to see of this.
 *
 * Any app can open it. So it only listens to one that names a widget of this app, and then the user has to pick.
 */
class WidgetListActivity : ComponentActivity() {

    private var lists by mutableStateOf<List<TimeList>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widget = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // If the user leaves, the home screen takes the new widget away again
        setResult(RESULT_CANCELED, result(widget))
        if (!Widgets.isOne(this, widget)) {
            finish()
            return
        }
        val store = WidgetStore(this)
        setContent {
            MyTimeTheme {
                if (lists.isNotEmpty()) {
                    WidgetListDialog(lists, picked = store.listOf(widget), onPick = { done(widget, it) }, onCancel = ::finish)
                }
            }
        }
        val provider = CheckInContentProvider.getInstance(this)
        lifecycleScope.launch {
            val read = try {
                withContext(databaseDispatcher) { provider.getLists() }
            } catch (e: SQLiteException) {
                Log.e(TAG, "Could not read the lists", e.withoutMessages())
                // The widget says so, and asks again once they can be read
                done(widget, list = null)
                return@launch
            }
            if (read.size == 1) done(widget, read.single().id) else lists = read
        }
    }

    private fun done(widget: Int, list: Long?) {
        list?.let { WidgetStore(this).setList(widget, it) }
        // Android does not draw a widget that has asked something first
        Widgets.lookSoon(this)
        setResult(RESULT_OK, result(widget))
        finish()
    }

    private fun result(widget: Int) = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
}
