package com.nuvio.tv.livetv.sync

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * The one file in the person's own Google Drive that Setup Sync keeps their setup in.
 *
 * A save says which version it was made from, and is refused when another device saved since, so an out-of-date
 * device never replaces newer work. Drive has no such check of its own: the version is read just before writing.
 * The copy from before the last save is Drive's own earlier version of the file.
 *
 * [send] makes the request with this connection's sign-in and returns the answer; it throws when Google refuses it.
 */
internal class DriveSetupFile(
    private val inAppFolder: () -> Boolean,
    private val savedId: () -> String?,
    private val saveId: (String?) -> Unit,
    private val send: suspend (Request.Builder) -> String
) {
    /** The saved setup, or null when there is none. A failed or damaged read throws: it must never look like "none". */
    suspend fun read(): DriveCopy? = freshId {
        val id = id() ?: return@freshId null
        // The version first: a save landing in between makes this copy look old, never newer than it is.
        val version = version(id)
        val envelope = checkNotNull(DriveBackupRead.read(id) { send(get("files/$it?alt=media")) })
        DriveCopy(version, envelope.getJSONObject("data"))
    }

    /** Saves [content] over version [from] (null: there was nothing saved). False: another device saved first. */
    suspend fun save(from: String?, content: String): Boolean = freshId {
        val id = id()
        if (id == null) return@freshId from == null && create(content)
        if (version(id) != from) return@freshId false
        send(Request.Builder().url("$UPLOAD/files/$id?uploadType=media").patch(content.toRequestBody(JSON)))
        true
    }

    /** The setup from before the last save, or null when there is no earlier one. */
    suspend fun earlier(): JSONObject? = freshId {
        val id = id() ?: return@freshId null
        val list = JSONObject(send(get("files/$id/revisions?pageSize=1000&fields=revisions(id)"))).getJSONArray("revisions")
        if (list.length() < 2) return@freshId null
        val revision = list.getJSONObject(list.length() - 2).getString("id")
        checkNotNull(DriveBackupRead.read(revision) { send(get("files/$id/revisions/$it?alt=media")) }).getJSONObject("data")
    }

    suspend fun delete() = freshId {
        id()?.let { send(Request.Builder().url("$API/files/$it").delete()) }
        saveId(null)
    }

    /** Two devices can make the file at the same moment. The older one is kept, so all of them use the same file. */
    private suspend fun create(content: String): Boolean {
        val meta = JSONObject().put("name", NAME)
        if (inAppFolder()) meta.put("parents", org.json.JSONArray().put("appDataFolder"))
        val body = MultipartBody.Builder().setType("multipart/related".toMediaType())
            .addPart(meta.toString().toRequestBody(JSON))
            .addPart(content.toRequestBody(JSON))
            .build()
        val made = JSONObject(send(Request.Builder().url("$UPLOAD/files?uploadType=multipart&fields=id").post(body))).getString("id")
        val kept = find() ?: made
        saveId(kept)
        if (kept == made) return true
        send(Request.Builder().url("$API/files/$made").delete())
        return false
    }

    private suspend fun version(id: String): String =
        JSONObject(send(get("files/$id?fields=headRevisionId"))).getString("headRevisionId")

    private suspend fun id(): String? = savedId()?.takeIf { it.isNotBlank() } ?: find()?.also(saveId)

    private suspend fun find(): String? = DriveBackupRead.fileId(
        send(
            get(
                "files?spaces=${if (inAppFolder()) "appDataFolder" else "drive"}&orderBy=createdTime" +
                    "&q=" + java.net.URLEncoder.encode("name='$NAME' and trashed=false", "UTF-8").replace("+", "%20") +
                    "&fields=files(id)"
            )
        )
    )

    /** A remembered file can be gone (deleted on another device); [send] forgets it then, and it's looked for once more. */
    private suspend fun <T> freshId(action: suspend () -> T): T {
        val had = savedId()
        return try {
            action()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (had == null || savedId() != null) throw e
            action()
        }
    }

    private fun get(path: String) = Request.Builder().url("$API/$path").get()

    companion object {
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        private const val NAME = "Nuvio Live TV backup.json"
        private val JSON = "application/json; charset=UTF-8".toMediaType()
        /** The most Drive takes in one plain upload. */
        const val MAX_BYTES = 5 * 1024 * 1024
    }
}
