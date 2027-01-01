package com.harringa.mytime

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.harringa.mytime.repository.CheckInContentProvider
import com.harringa.mytime.repository.TimeList
import com.harringa.mytime.transfer.TransferOutcome
import com.harringa.mytime.transfer.TransferOutcomes
import com.harringa.mytime.ui.ListProblem
import com.harringa.mytime.ui.ListScreen
import com.harringa.mytime.ui.MyTimeTheme
import java.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "ListActivity"

private const val EXTRA_LIST = "list"
private const val STATE_TO_DELETE = "toDelete"
private const val STATE_LIST_IDS = "listIds"
private const val STATE_LIST_NAMES = "listNames"

/** The screen for a new list, or to change or delete one (com.harringa.mytime.ui.ListScreen). */
class ListActivity : ComponentActivity() {

    /** What came of the last thing that the user asked for. It outlives the activity, which may be rotated before that. */
    internal class Outcome : ViewModel() {
        val isUnderWay = MutableStateFlow(false)
        val result = MutableStateFlow<Result?>(null)
        var problem by mutableStateOf<ListProblem?>(null)

        // All there were as the screen opened, or null until they have been read. Not read again after a rotation, nor
        // once Android has stopped the app: an import may have made or named one since, and what is typed for the first
        // list is for the one that the user was asked about.
        var lists by mutableStateOf<List<TimeList>?>(null)
    }

    internal sealed interface Result {
        /** It is done, and there is nothing left to do here. The user goes on with the list [toOpen], or where they were. */
        data class Done(val toOpen: Long? = null) : Result

        data class Failed(val problem: ListProblem) : Result

        /** The list has [count] check-ins: whether to delete them is still to be asked, or again. */
        data class ToDelete(val count: Int) : Result
    }

    private lateinit var outcome: Outcome
    private lateinit var provider: CheckInContentProvider
    private lateinit var preferences: Preferences

    private var toDelete by mutableStateOf<Int?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // As on the main screen
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        outcome = ViewModelProvider(this)[Outcome::class.java]
        provider = CheckInContentProvider.getInstance(this)
        preferences = Preferences(this)
        if (outcome.lists == null) {
            outcome.lists = savedInstanceState?.savedLists()
        }
        val id = intent.getLongExtra(EXTRA_LIST, NEW)
        // For TalkBack, which reads it as the screen opens
        setTitle(if (id == NEW) R.string.newListTitle else R.string.editListTitle)
        toDelete = savedInstanceState?.getInt(STATE_TO_DELETE, -1)?.takeIf { it >= 0 }
        setContent {
            MyTimeTheme {
                val isUnderWay by outcome.isUnderWay.collectAsState()
                // Also before there is anything to see here, as after a rotation
                BackHandler(enabled = isUnderWay) {}
                outcome.lists?.let { lists ->
                    val list = lists.firstOrNull { it.id == id }
                    ListScreen(
                        list,
                        target = if (list == null) null else preferences.targetOf(id),
                        reminder = if (list == null) Reminder.OFF else preferences.reminderOf(id),
                        first = if (list == null) lists.singleOrNull() else null,
                        canBeDeleted = list != null && lists.size > 1,
                        outcome.problem,
                        onChange = { outcome.problem = null },
                        onSave = { name, target, reminder, nameOfTheFirst ->
                            if (list == null) create(name, target, reminder, nameOfTheFirst) else change(id, name, target, reminder)
                        },
                        isUnderWay,
                        toDelete,
                        onAskToDelete = { inTheDatabase(ListProblem.NOT_DELETED) { provider -> Result.ToDelete(provider.countIn(id)) } },
                        // Once they have said yes, it cannot be called off
                        onKeep = { if (!outcome.isUnderWay.value) toDelete = null },
                        onDelete = { count -> delete(id, count) },
                        // Up goes back to the screen before this as it was, like Back
                        onUp = { if (!outcome.isUnderWay.value) finish() },
                    )
                }
            }
        }
        lifecycleScope.launch {
            val read = try {
                outcome.lists ?: withContext(databaseDispatcher) { provider.getLists() }
            } catch (e: SQLiteException) {
                Log.e(TAG, "Could not read the lists", e.withoutMessages())
                // The main screen says so, and has the same database to read
                val outcomes = TransferOutcomes.of(application)
                if (outcomes.unseen.value.none { it.outcome == TransferOutcome.CheckInsNotRead }) {
                    outcomes.add(TransferOutcome.CheckInsNotRead)
                }
                finish()
                return@launch
            }
            if (id != NEW && read.none { it.id == id }) {
                // Deleted since, and there is nothing to change
                finish()
            } else {
                outcome.lists = read
            }
        }
        lifecycleScope.launch {
            outcome.result.collect { result ->
                when (result) {
                    is Result.Done -> {
                        setResult(Activity.RESULT_OK, Intent().apply { result.toOpen?.let { putExtra(EXTRA_LIST, it) } })
                        finish()
                    }
                    is Result.Failed -> {
                        toDelete = null
                        outcome.problem = result.problem
                        outcome.result.value = null
                    }
                    is Result.ToDelete -> {
                        toDelete = result.count
                        outcome.result.value = null
                    }
                    null -> {}
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TO_DELETE, toDelete ?: -1)
        outcome.lists?.let { lists ->
            outState.putLongArray(STATE_LIST_IDS, LongArray(lists.size) { lists[it].id })
            outState.putStringArray(STATE_LIST_NAMES, Array(lists.size) { lists[it].name })
        }
    }

    private fun Bundle.savedLists(): List<TimeList>? {
        val names = getStringArray(STATE_LIST_NAMES) ?: return null
        return getLongArray(STATE_LIST_IDS)?.mapIndexed { at, id -> TimeList(id, names[at]) }
    }

    private fun create(name: String, target: Duration?, reminder: Reminder, nameOfTheFirst: String?) {
        val preferences = preferences
        val inPlaceOf = outcome.lists?.singleOrNull()?.name ?: getString(R.string.nameForTheFirstList)
        val outcomes = TransferOutcomes.of(application)
        inTheDatabase(ListProblem.NOT_SAVED) { provider ->
            val before = provider.getLists()
            val new = provider.addList(name, nameOfTheFirst, inPlaceOf)
            if (new == null) {
                Result.Failed(if (before.size >= TimeList.MOST) ListProblem.TOO_MANY else ListProblem.NAME_TAKEN)
            } else {
                preferences.setTarget(new, target)
                preferences.setReminder(new, reminder)
                preferences.openList = new
                outcomes.listIsRenamed(before.first().name, provider.getLists().first().name)
                Result.Done(toOpen = new)
            }
        }
    }

    private fun change(list: Long, name: String, target: Duration?, reminder: Reminder) {
        val preferences = preferences
        val outcomes = TransferOutcomes.of(application)
        inTheDatabase(ListProblem.NOT_SAVED) { provider ->
            val before = provider.getLists().firstOrNull { it.id == list }
            if (provider.renameList(list, name)) {
                preferences.setTarget(list, target)
                preferences.setReminder(list, reminder)
                outcomes.listIsRenamed(before?.name, name)
                Result.Done()
            } else if (provider.getLists().none { it.id == list }) {
                // Deleted since, from another copy of the main screen
                Result.Done()
            } else {
                Result.Failed(ListProblem.NAME_TAKEN)
            }
        }
    }

    private fun delete(list: Long, count: Int) {
        val preferences = preferences
        inTheDatabase(ListProblem.NOT_DELETED) { provider ->
            val lists = provider.getLists()
            if (provider.deleteList(list, count)) {
                // The one before it, or the first
                val at = lists.indexOfFirst { it.id == list }
                preferences.openList = lists.filter { it.id != list }[maxOf(0, at - 1)].id
                preferences.forget(list)
                Result.Done()
            } else if (lists.none { it.id == list }) {
                Result.Done()
            } else if (lists.size == 1) {
                // The others are gone since, and one there always is
                Result.Failed(ListProblem.NOT_DELETED)
            } else {
                // An import has ended since the user was told how many
                Result.ToDelete(provider.countIn(list))
            }
        }
    }

    // In the scope of the process, as a check-in: it happens in full also if this screen is gone first. One thing at a
    // time: the second tap of a double tap is for nothing.
    private fun inTheDatabase(ifItFails: ListProblem, work: (CheckInContentProvider) -> Result) {
        if (outcome.result.value is Result.Done || !outcome.isUnderWay.compareAndSet(expect = false, update = true)) {
            return
        }
        outcome.problem = null
        // Locals, so the work does not hold on to the activity
        val outcome = outcome
        val provider = provider
        saveScope.launch {
            val result = try {
                work(provider)
            } catch (e: SQLiteException) {
                // A full disk, say. Nothing has changed.
                Log.e(TAG, "Could not change the lists", e.withoutMessages())
                Result.Failed(ifItFails)
            }
            outcome.result.value = result
            outcome.isUnderWay.value = false
        }
    }

    companion object {
        private const val NEW = 0L

        /** For a new list, or to change [list]. */
        @JvmStatic
        @JvmOverloads
        fun intent(context: Context, list: Long? = null): Intent =
            Intent(context, ListActivity::class.java).apply { if (list != null) putExtra(EXTRA_LIST, list) }

        /** The list that was made there, from the [result] of the screen, or null if none was. */
        internal fun madeOf(result: Intent?): Long? = result?.getLongExtra(EXTRA_LIST, NEW).takeIf { it != NEW }
    }
}
