package com.harringa.mytime.view

import android.content.Context
import android.os.Bundle
import android.util.AttributeSet
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import com.harringa.mytime.R

/**
 * A day's row in the list, which offers accessibility services an action of its own: "Delete a
 * check-in". On screen that is a long press on the row, a gesture not everyone can make, or
 * thinks to try. TalkBack lists the action in its menu for the row, and so does any other
 * service that shows a view's custom actions.
 *
 * In the row itself, not in an accessibility delegate: the list sets its own delegate on each
 * row that has none, and that one is what tells TalkBack the row is a list item with a click
 * and a long press. A delegate here would take its place.
 */
class CheckInRow(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {

    /** What the action does, or null for a row that offers none. */
    var onDelete: (() -> Unit)? = null

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (onDelete != null) {
            info.addAction(
                AccessibilityNodeInfo.AccessibilityAction(
                    R.id.action_delete_check_in,
                    context.getString(R.string.deleteCheckInTitle),
                ),
            )
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val delete = onDelete
        if (action == R.id.action_delete_check_in && delete != null) {
            delete()
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }
}
