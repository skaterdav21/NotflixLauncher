package com.nuvio.tv.livetv.sync

import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The saved setup's file in Google Drive, against a pretend Drive that keeps versions as the real one does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DriveSetupFileTest {
    private class Drive {
        /** File id to its versions, oldest file first. */
        val files = linkedMapOf<String, MutableList<String>>()
        var made = 0
        /** Runs just before a new file is made: another device being quicker. */
        var beforeCreate: () -> Unit = {}
    }

    private class Device(val drive: Drive) {
        var id: String? = null
        val file = DriveSetupFile({ true }, { id }, { id = it }, { answer(it.build()) })

        fun answer(request: Request): String {
            val url = request.url
            val after = url.encodedPath.substringAfter("/files", "").trim('/').split('/').filter { it.isNotEmpty() }
            if (after.isEmpty() && request.method == "GET") {
                assertTrue(url.queryParameter("spaces") == "appDataFolder" && url.queryParameter("orderBy") == "createdTime")
                return drive.files.keys.joinToString(",", """{"files":[""", "]}") { """{"id":"$it"}""" }
            }
            val sent = request.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }.orEmpty()
            if (after.isEmpty()) {
                drive.beforeCreate()
                val name = "file${++drive.made}"
                drive.files[name] = mutableListOf(sent.lines().first { "\"data\"" in it }.trim())
                return """{"id":"$name"}"""
            }
            val versions = drive.files[after[0]] ?: run { id = null; error("HTTP 404") } // As LiveTvDriveSync does
            return when {
                request.method == "DELETE" -> { drive.files.remove(after[0]); "" }
                request.method == "PATCH" -> { versions += sent; "{}" }
                after.size == 2 -> versions.indices.joinToString(",", """{"revisions":[""", "]}") { """{"id":"$it"}""" }
                after.size == 3 -> versions[after[2].toInt()]
                url.queryParameter("alt") == "media" -> versions.last()
                else -> """{"headRevisionId":"v${versions.size}"}"""
            }
        }

        fun read() = runBlocking { file.read() }
        fun save(from: String?, what: String) = runBlocking { file.save(from, """{"data":{"v":"$what"}}""") }
        fun value() = read()?.data?.getString("v")
        fun earlier() = runBlocking { file.earlier() }?.getString("v")
    }

    @Test fun `what one device saves another reads, and the copy before it can be had back`() {
        val drive = Drive()
        val tv = Device(drive)
        val phone = Device(drive)
        assertNull(tv.read())
        assertNull(tv.earlier())
        assertTrue(tv.save(null, "one"))
        assertEquals("one", phone.value())
        assertNull(phone.earlier())
        assertTrue(phone.save(phone.read()!!.version, "two"))
        assertEquals("two", tv.value())
        assertEquals("one", tv.earlier())
    }

    @Test fun `a save made from an old copy is refused`() {
        val drive = Drive()
        val tv = Device(drive)
        val phone = Device(drive)
        tv.save(null, "one")
        val seen = phone.read()!!.version
        assertTrue(tv.save(tv.read()!!.version, "two"))
        assertFalse(phone.save(seen, "stale"))
        assertFalse(phone.save(null, "never looked"))
        assertEquals("two", phone.value())
    }

    @Test fun `two devices making the file at once end up with the same one`() {
        val drive = Drive()
        val tv = Device(drive)
        val phone = Device(drive)
        drive.beforeCreate = { drive.beforeCreate = {}; phone.save(null, "phone") }
        assertFalse(tv.save(null, "tv"))
        assertEquals(1, drive.files.size)
        assertEquals("phone", tv.value())
        assertTrue(tv.save(tv.read()!!.version, "both"))
        assertEquals("both", phone.value())
    }

    @Test fun `a deleted copy is gone for the other devices too, and can be made again`() {
        val drive = Drive()
        val tv = Device(drive)
        val phone = Device(drive)
        tv.save(null, "one")
        val seen = phone.read()!!.version
        runBlocking { tv.file.delete() }
        assertNull(phone.read())
        assertFalse(phone.save(seen, "over a file that's gone"))
        assertTrue(phone.save(null, "new"))
        assertEquals("new", tv.value())
    }
}
