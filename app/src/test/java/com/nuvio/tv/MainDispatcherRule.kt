package com.nuvio.tv

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val dispatcher: TestDispatcher = StandardTestDispatcher()
) : TestWatcher() {

    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        // Robolectric has a main thread of its own to go back to.
        if (description.testClass?.isAnnotationPresent(RunWith::class.java) == true) Dispatchers.resetMain() else parkMain()
    }
}

/**
 * Ends a test's use of Dispatchers.Main in a test without Robolectric. A view model's work on another thread can end
 * just after its test, and then goes back to Main: with resetMain that threw, and the next test was failed for it. Here
 * it lands on a Main that never runs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun parkMain() = Dispatchers.setMain(ParkedMain)

/** Not a TestDispatcher: runTest would take over its clock and whatever was left on it. */
private object ParkedMain : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) = Unit
}
