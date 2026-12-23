package com.harringa.mytime

import java.util.Collections
import java.util.IdentityHashMap

/**
 * This throwable as the log may show it: the class and stack trace of it, of its causes and of
 * the ones it suppressed, but none of their messages.
 *
 * A message is written by whatever threw, and may name what the user was working on: a file
 * provider's names the address of the document ("No persistable permission grants found for
 * … content://…"). Anything with access to the log reads it (adb, a bug report the user
 * shares), so the app logs a throwable only through this. The frames are the app's code and
 * the platform's, not the user's data, and they are what a bug report is read for.
 *
 * Release builds drop the app's Log.v, Log.d and Log.i calls (proguard-rules.txt). Log.w and
 * Log.e stay, so their own messages must hold no check-in time, date or document address
 * either.
 */
fun Throwable.withoutMessages(): Throwable =
    WithoutMessage(this, Collections.newSetFromMap(IdentityHashMap()))

// Shows as the class it stands for, "java.io.FileNotFoundException", with no ": message". The
// rest of a stack trace's lines are made from the frames and from "Caused by: " and
// "Suppressed: " followed by toString(), so this is the only line a message can be on.
private class WithoutMessage(
    original: Throwable,
    // A cause chain can go round in a circle (initCause allows it): each throwable once
    seen: MutableSet<Throwable>,
) : Throwable() { // Not Throwable(null, null): a cause given there, null too, is set for good

    private val className = original.javaClass.name

    init {
        seen += original
        stackTrace = original.stackTrace
        original.cause?.takeIf { it !in seen }?.let { initCause(WithoutMessage(it, seen)) }
        for (suppressed in original.suppressed) {
            if (suppressed !in seen) addSuppressed(WithoutMessage(suppressed, seen))
        }
    }

    // The stack trace is the original's, set in init: no need to record this constructor's
    override fun fillInStackTrace(): Throwable = this

    override fun toString(): String = className
}
