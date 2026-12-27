package com.nuvio.tv.livetv.sync

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.domain.model.AuthState
import java.net.URL
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** This app's side against the real server code, running on this computer (backend/sync/README.md says how). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SetupVaultServerTest {
    private val address = System.getenv("SETUP_SYNC_TEST_URL")

    @Before fun needsTheServer() = assumeTrue(address != null)

    private object Plain : DeviceSecret {
        override fun lock(text: String) = "locked:" + text.reversed()
        override fun unlock(locked: String) = locked.removePrefix("locked:").reversed()
    }

    /** Each device has its own storage. */
    private class Storage(val name: String) : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(file: String, mode: Int): SharedPreferences = baseContext.getSharedPreferences("$name $file", mode)
    }

    private var asked = 0
    private fun device(name: String, person: String?, storage: Context = Storage("$name $person"), app: String = "test-app"): SetupVault {
        val login = MutableStateFlow(if (person == null) AuthState.SignedOut else AuthState.FullAccount(person, "$person@mail.test"))
        val http = OkHttpClient.Builder().addInterceptor { asked++; it.proceed(it.request()) }.build()
        return SetupVault(storage, address!!.toHttpUrl(), http, login, { person?.let { URL("$address/login/$it").readText() } }, Plain, app, pollMs = 50)
    }

    private fun until(what: String, check: () -> Boolean) = runBlocking {
        runCatching { withTimeout(10_000) { while (!check()) delay(20) } }.getOrElse { error("Never: $what") }
    }

    private fun SetupVault.on() = apply { beginSignIn(); until("on") { account.value != null } }
    private fun SetupVault.value() = runBlocking { savedCopy() }?.data?.getString("v")
    private fun SetupVault.save(from: String?, what: String) = runBlocking { saveCopy(from, JSONObject().put("v", what)) }
    private fun person() = "person-" + java.util.UUID.randomUUID()

    /** [new] is let in by [old], both people saying the numbers match. */
    private fun letIn(old: SetupVault, new: SetupVault) {
        new.beginSignIn()
        until("waiting") { new.join.value != null }
        old.startApproving()
        until("numbers") { new.join.value?.digits != null && old.approval.value?.digits != null }
        assertEquals(new.join.value?.digits, old.approval.value?.digits)
        old.approveVisitor()
        Thread.sleep(300)
        assertNull("no key before it is confirmed here too", new.account.value)
        new.answerDigits(true)
        until("in") { new.account.value != null }
    }

    @Test fun `two devices share a setup the server can't read`() {
        val ann = person()
        val tv = device("tv", ann).on()
        assertNull(tv.value())
        assertEquals(DriveSave.SAVED, tv.save(null, "my-playlist-password"))
        val phone = device("phone", ann)
        letIn(tv, phone)
        assertEquals("my-playlist-password", phone.value())
        assertEquals(DriveSave.SAVED, phone.save("1", "second"))
        assertEquals(DriveSave.CONFLICT, tv.save("1", "too late"))
        assertEquals("second", tv.value())
        assertEquals("my-playlist-password", runBlocking { tv.earlierCopy() }?.getString("v"))
        val stored = URL("$address/stored").readText()
        for (secret in listOf("my-playlist-password", ann, "mail.test")) assertFalse(stored.contains(secret))
    }

    @Test fun `a device keeps its place after a restart, and stops while signed out`() {
        val ann = person()
        val storage = Storage(ann)
        device("tv", ann, storage).on().save(null, "kept")
        assertEquals("kept", device("tv", ann, storage).value())
        val out = device("tv", null, storage)
        until("off") { out.account.value == null }
        until("off for someone else") { device("tv", person(), storage).account.value == null }
        assertEquals("kept", device("tv", ann, storage).value())
    }

    @Test fun `numbers that don't match let nobody in`() {
        val ann = person()
        val tv = device("tv", ann).on()
        val phone = device("phone", ann)
        phone.beginSignIn()
        until("waiting") { phone.join.value != null }
        tv.startApproving()
        until("numbers") { phone.join.value?.digits != null && tv.approval.value?.digits != null }
        tv.stopApproving()
        until("turned away") { phone.join.value == null }
        assertNull(phone.account.value)
        assertNotNull(phone.state.value.message)
    }

    @Test fun `the recovery code opens it with every device lost, and only the newest code does`() {
        val ann = person()
        val tv = device("tv", ann).on()
        tv.save(null, "years of work")
        val old = runBlocking { tv.newCode() }!!
        val code = runBlocking { tv.newCode() }!!
        val new = device("new", ann)
        new.beginSignIn()
        until("waiting") { new.join.value != null }
        for (wrong in listOf(old, "nonsense")) {
            new.useCode(wrong)
            until("refused") { new.join.value?.wrongCode == true }
        }
        new.useCode(code.lowercase())
        until("in") { new.account.value != null }
        assertEquals("years of work", new.value())
    }

    @Test fun `starting over, taking it back, and deleting`() {
        val ann = person()
        val tv = device("tv", ann).on()
        tv.save(null, "old")
        val other = device("other", ann)
        other.startOver()
        until("started over") { other.account.value != null }
        assertNull(other.value())
        assertEquals("old", tv.value())
        assertNotNull(tv.erasedAt.value)
        tv.keep()
        until("kept") { tv.erasedAt.value == null }
        runBlocking { tv.deleteCopy() }
        assertNull(tv.account.value)
        assertFalse(tv.state.value.connected)
    }

    @Test fun `someone who synced before starts without a question, once`() = runBlocking {
        val ann = person()
        assertNull(device("tv", ann).startQuietly("someone else"))
        assertEquals(true, device("tv", ann).startQuietly(ann))
        assertEquals(false, device("second", ann).startQuietly(ann))
    }

    @Test fun `signed out, it says nothing to the server, and another app is turned away`() {
        val nobody = device("tv", null)
        assertFalse(nobody.signedIn)
        nobody.beginSignIn()
        until("answered") { nobody.state.value.message != null }
        assertEquals(0, asked)
        val fork = device("fork", person(), app = "other-app")
        fork.beginSignIn()
        until("refused") { fork.state.value.message != null }
        assertNull(fork.account.value)
        assertNotEquals(0, asked)
        assertTrue(fork.join.value == null)
    }

    private fun SetupVault.others() = runBlocking { devices() }!!.also { assertTrue(it.first().here) }.drop(1)

    @Test fun `a lost device is taken out, and the others carry on by themselves`() {
        val ann = person()
        val storage = Storage(ann)
        val tv = device("tv", ann).on()
        tv.save(null, "first")
        tv.save("1", "years of work")
        val lost = device("lost", ann).also { letIn(tv, it) }
        lost.value()
        val lostId = tv.others().single().id
        val stays = device("stays", ann, storage).also { letIn(tv, it) }
        assertEquals("years of work", stays.value())
        val code = runBlocking { tv.newCode() }!!
        assertEquals(true, tv.hasCode.value)
        assertEquals(2, tv.others().size)

        assertTrue(runBlocking { tv.remove(lostId) })
        assertEquals(false, tv.hasCode.value)
        assertTrue(runCatching { lost.value() }.isFailure)
        assertNull(lost.account.value)
        assertNotNull(lost.state.value.message)
        // The one that stays takes the new key, also after a restart, and what was saved is all there.
        assertEquals("years of work", stays.value())
        assertEquals("first", runBlocking { stays.earlierCopy() }?.getString("v"))
        assertEquals(DriveSave.SAVED, stays.save("2", "third"))
        assertEquals("third", device("stays", ann, storage).value())
        assertEquals("third", tv.value())
        assertTrue(tv.others().none { it.id == lostId })
        assertTrue("already gone", runBlocking { tv.remove(lostId) })

        val new = device("new", ann)
        new.beginSignIn()
        until("waiting") { new.join.value != null }
        new.useCode(code)
        until("the old code is refused") { new.join.value?.wrongCode == true }
        new.useCode(runBlocking { stays.newCode() }!!)
        until("in") { new.account.value != null }
        assertEquals("third", new.value())
    }

    @Test fun `a save on the way isn't lost while a device is taken out`() {
        val ann = person()
        val tv = device("tv", ann).on()
        tv.save(null, "before")
        val phone = device("phone", ann).also { letIn(tv, it) }
        val lost = device("lost", ann).also { letIn(tv, it) }
        phone.value(); lost.value()
        val known = tv.others().map { it.id }.toSet()
        assertEquals(2, known.size)
        val lostId = runBlocking { lost.devices() }!!.first().id
        assertTrue(runBlocking { tv.remove(lostId) })
        // The phone still has the old key: its save is refused as one from an old copy, and works the next time.
        assertEquals(DriveSave.CONFLICT, phone.save("1", "from the phone"))
        assertEquals("before", phone.value())
        assertEquals(DriveSave.SAVED, phone.save("1", "from the phone"))
        assertEquals("from the phone", tv.value())
    }

    @Test fun `a device that was away for two changes is approved again`() {
        val ann = person()
        val tv = device("tv", ann).on()
        tv.save(null, "kept")
        val away = device("away", ann).also { letIn(tv, it) }
        away.value()
        repeat(2) { n ->
            val lost = device("lost$n", ann).also { letIn(tv, it) }
            assertTrue(runBlocking { tv.remove(lost.devicesHere()) })
        }
        assertTrue(runCatching { away.value() }.isFailure)
        assertNull(away.account.value)
        assertNotNull(away.state.value.message)
        letIn(tv, away)
        assertEquals("kept", away.value())
    }

    private fun SetupVault.devicesHere() = runBlocking { devices() }!!.first().id

    @Test fun `turning sync off takes a device off the list`() {
        val ann = person()
        val tv = device("tv", ann).on()
        val phone = device("phone", ann).also { letIn(tv, it) }
        phone.value()
        assertEquals(1, tv.others().size)
        phone.disconnect()
        until("off the list") { tv.others().isEmpty() }
    }
}
