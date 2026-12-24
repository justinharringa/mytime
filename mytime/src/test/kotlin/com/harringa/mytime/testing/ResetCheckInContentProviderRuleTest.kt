package com.harringa.mytime.testing

import com.harringa.mytime.saveScope
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ResetCheckInContentProviderRuleTest {

    // An export that waits behind another one, say, when the test has seen what it came for
    @Test
    fun whatATestLeavesRunningEndsBeforeTheNextTest() {
        val ended = AtomicBoolean()

        runAsATest {
            saveScope.launch(Dispatchers.IO) {
                delay(300)
                ended.set(true)
            }
        }

        assertTrue(ended.get())
    }

    @Test
    fun whatThatStartsInItsTurnEndsToo() {
        val ended = AtomicBoolean()

        runAsATest {
            saveScope.launch(Dispatchers.IO) {
                delay(100)
                saveScope.launch(Dispatchers.IO) {
                    delay(300)
                    ended.set(true)
                }
            }
        }

        assertTrue(ended.get())
    }

    // Said there and then, by the test that did it. The next one does not wait for it as well.
    @Test
    fun aTestThatHoldsWorkUpForGoodFailsAndIsNotWaitedForAgain() {
        val letGo = CountDownLatch(1)
        saveScope.launch(Dispatchers.IO) { letGo.await() }
        try {
            assertThrows(AssertionError::class.java) { ProcessWork.waitUntilDone(timeoutMillis = 50) }

            // The next one, with that work still held up
            ProcessWork.waitUntilDone(timeoutMillis = 50)
        } finally {
            letGo.countDown()
        }
    }

    private fun runAsATest(test: () -> Unit) {
        val statement = object : Statement() {
            override fun evaluate() = test()
        }
        ResetCheckInContentProviderRule().apply(statement, Description.EMPTY).evaluate()
    }
}
