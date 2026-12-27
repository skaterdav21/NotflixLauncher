package com.nuvio.tv.settings.sharing

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

/** Saving a backup while a sync writes settings used to close the app. */
@OptIn(ExperimentalCoroutinesApi::class)
class SharingTransactionsTest {
    private fun read(during: () -> Unit = {}): String {
        val stamp = SharingTransactions.snapshot()
        during()
        SharingTransactions.verify(stamp)
        return "read"
    }

    private fun aWrite() = SharingTransactions.finish(SharingTransactions.begin())

    @Test fun `a read waits for a write to finish`() = runTest {
        val token = SharingTransactions.begin()
        val result = async { SharingTransactions.whenQuiet { read() } }
        runCurrent()
        assertFalse(result.isCompleted)
        SharingTransactions.finish(token)
        assertEquals("read", result.await())
    }

    @Test fun `a write in the middle of a read makes it read again`() = runTest {
        var reads = 0
        assertEquals("read", SharingTransactions.whenQuiet { read { if (++reads == 1) aWrite() } })
        assertEquals(2, reads)
    }

    @Test fun `it gives up when the settings never settle`() {
        var reads = 0
        assertThrows(SettingsBusyException::class.java) {
            runTest { SharingTransactions.whenQuiet<String>(tries = 3) { read { reads++; aWrite() } } }
        }
        assertEquals(3, reads)
    }
}
