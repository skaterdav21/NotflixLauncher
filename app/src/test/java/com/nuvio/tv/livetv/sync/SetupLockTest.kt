package com.nuvio.tv.livetv.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** The locks on a saved setup: what opens them, and that nothing else does. */
class SetupLockTest {
    private val key = ByteArray(32) { it.toByte() }

    @Test fun `a saved setup opens only with its key, name, version and epoch, and never once changed`() {
        val text = """{"data":{"playlist":"http://tv.test/get.php?username=ann&password=secret"}}""" + "å漢字".repeat(5_000)
        val sealed = SetupLock.sealRecord(key, text, "shared", 7, 1)
        assertEquals(text, SetupLock.openRecord(key, sealed, "shared", 7, 1))
        assertThrows(Exception::class.java) { SetupLock.openRecord(ByteArray(32), sealed, "shared", 7, 1) }
        assertThrows(Exception::class.java) { SetupLock.openRecord(key, sealed, "devices", 7, 1) }
        assertThrows(Exception::class.java) { SetupLock.openRecord(key, sealed, "shared", 6, 1) }
        assertThrows(Exception::class.java) { SetupLock.openRecord(key, sealed, "shared", 7, 2) }
        for (at in listOf(0, 20, sealed.size - 1)) {
            val changed = sealed.clone().also { it[at] = (it[at] + 1).toByte() }
            assertThrows(Exception::class.java) { SetupLock.openRecord(key, changed, "shared", 7, 1) }
        }
    }

    @Test fun `its size says little, and the same setup never looks the same twice`() {
        val one = SetupLock.sealRecord(key, "a", "shared", 1, 1)
        val other = SetupLock.sealRecord(key, "a".repeat(9_000) + "b", "shared", 1, 1)
        assertEquals(one.size, other.size)
        assertNotEquals(one.url(), SetupLock.sealRecord(key, "a", "shared", 1, 1).url())
    }

    @Test fun `a recovery code reads back however it is typed`() {
        val code = SetupLock.newCode()
        assertEquals(26, code.count { it != '-' })
        assertNotEquals(code, SetupLock.newCode())
        val secret = SetupLock.readCode(code)
        assertArrayEquals(secret, SetupLock.readCode(" " + code.lowercase().replace("-", " ")))
        assertArrayEquals(secret, SetupLock.readCode(code.replace('0', 'O').replace('1', 'l')))
        assertNull(SetupLock.readCode(code.dropLast(1)))
        assertNull(SetupLock.readCode("U" + code.drop(1)))
        assertNull(SetupLock.readCode(""))
    }

    @Test fun `two devices agree, and someone in between shows a different number`() {
        val new = SetupLock.newPair()
        val old = SetupLock.newPair()
        val between = SetupLock.newPair()
        val (a, b) = SetupLock.random(32) to SetupLock.random(32)
        val met = SetupLock.meeting(new.public, a, old.public, b)
        assertArrayEquals(SetupLock.shared(new.private, old.public, met), SetupLock.shared(old.private, new.public, met))
        assertEquals(6, SetupLock.digits(met).length)
        // Numbers may meet by chance once in a million; the whole meeting never does.
        assertNotEquals(met.url(), SetupLock.meeting(new.public, a, between.public, b).url())
        assertNotEquals(SetupLock.hello(new.public, a).url(), SetupLock.hello(between.public, a).url())
    }

    @Test fun `a point that isn't on the curve is refused, and keys survive being saved`() {
        val pair = SetupLock.newPair()
        assertThrows(Exception::class.java) { SetupLock.publicKey(pair.public.clone().also { it[64] = (it[64] + 1).toByte() }) }
        assertThrows(Exception::class.java) { SetupLock.publicKey(ByteArray(65).also { it[0] = 4 }) }
        repeat(50) { assertEquals(64, SetupLock.sign(SetupLock.privateKey(pair.private.encoded), "text $it").size) }
    }

    private fun ByteArray.url() = joinToString("") { "%02x".format(it) }

    @Test fun `a new key opens only for its device, at its turn, and when it comes from a device that had the old one`() {
        val new = ByteArray(32) { 9 }
        val box = SetupLock.newPair()
        val sealed = SetupDevices.sealKey(key, new, 2, "phone", box.public)
        assertArrayEquals(new, SetupDevices.openKey(key, sealed, 2, "phone", box))
        assertThrows(Exception::class.java) { SetupDevices.openKey(ByteArray(32), sealed, 2, "phone", box) }
        assertThrows(Exception::class.java) { SetupDevices.openKey(key, sealed, 3, "phone", box) }
        assertThrows(Exception::class.java) { SetupDevices.openKey(key, sealed, 2, "tv", box) }
        assertThrows(Exception::class.java) { SetupDevices.openKey(key, sealed, 2, "phone", SetupLock.newPair()) }
    }
}
