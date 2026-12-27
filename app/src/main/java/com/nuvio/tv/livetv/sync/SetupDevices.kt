package com.nuvio.tv.livetv.sync

import org.json.JSONArray
import org.json.JSONObject

/** One of the person's devices that syncs. [here]: the one this runs on. */
data class SetupDevice(val id: String, val name: String, val addedMs: Long, val here: Boolean = false)

/**
 * The person's own list of the devices that sync, kept locked like the setup itself. Removing a device changes the key,
 * and this list, never the server, says which devices get the new one.
 */
internal object SetupDevices {
    /** [box]: the public key a new key is locked with, so that only this device can open it. */
    class Entry(val id: String, val name: String, val addedMs: Long, val box: ByteArray)

    /** Entries that can't be used are left out: such a device has to be approved again. */
    fun read(text: String): List<Entry> {
        val list = JSONObject(text).getJSONArray("devices")
        return List(list.length()) { list.getJSONObject(it) }.mapNotNull { o ->
            runCatching {
                Entry(o.getString("id"), o.getString("name"), o.optLong("added"), o.getString("box").fromUrl64().also(SetupLock::publicKey))
            }.getOrNull()
        }.distinctBy { it.id }
    }

    fun write(entries: List<Entry>): String = JSONObject().put("devices", JSONArray(entries.map {
        JSONObject().put("id", it.id).put("name", it.name).put("added", it.addedMs).put("box", it.box.url64())
    })).toString()

    /**
     * The [new] key for the device [id], which alone can open it with its own [box] key. Inside it is locked with the
     * [old] key as well: that shows it comes from a device of theirs, and not from the server.
     */
    fun sealKey(old: ByteArray, new: ByteArray, epoch: Long, id: String, box: ByteArray): ByteArray {
        val once = SetupLock.newPair()
        val inner = SetupLock.seal(SetupLock.derive(old, "new key"), new, about(epoch, id))
        return once.public + SetupLock.seal(SetupLock.shared(once.private, box, meeting(box, once.public)), inner, about(epoch, id))
    }

    /** Throws when it wasn't made for this device, this [epoch], or by a device that had the [old] key. */
    fun openKey(old: ByteArray, sealed: ByteArray, epoch: Long, id: String, box: SetupLock.Pair): ByteArray {
        val once = sealed.copyOf(POINT)
        val inner = SetupLock.open(SetupLock.shared(box.private, once, meeting(box.public, once)), sealed.copyOfRange(POINT, sealed.size), about(epoch, id))
        return SetupLock.open(SetupLock.derive(old, "new key"), inner, about(epoch, id)).also { require(it.size == 32) }
    }

    private fun meeting(box: ByteArray, once: ByteArray) = SetupLock.meeting(box, ByteArray(0), once, ByteArray(0))
    private fun about(epoch: Long, id: String) = "new key $epoch $id"

    private const val POINT = 65
}
