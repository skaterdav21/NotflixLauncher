package com.nuvio.tv.livetv.sync

import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** How a save went. */
enum class DriveSave { SAVED, CONFLICT, TOO_BIG }

/** The saved setup as read from where it is kept. [version] changes with every save, by any device. */
class DriveCopy(val version: String, val data: JSONObject)

/** Where Setup Sync keeps the one saved copy: our own locked server ([SetupVault]), or the person's Google Drive ([LiveTvDriveSync]). */
interface SetupStore {
    val state: StateFlow<DriveSyncState>
    /** The connected account, or null. */
    val account: StateFlow<DriveAccount?>
    /** Called with the account when someone has just connected here, before [account] changes. */
    var onNewSignIn: ((DriveAccount) -> Unit)?

    fun beginSignIn()
    fun cancelSignIn()
    fun disconnect()

    /** The saved copy, or null when there is none. Throws when it can't be read. */
    suspend fun savedCopy(): DriveCopy?
    /** Saves [data] over the copy [from]; a conflict when another device saved since. */
    suspend fun saveCopy(from: String?, data: JSONObject): DriveSave
    /** The copy from before the last save, or null. */
    suspend fun earlierCopy(): JSONObject?
    suspend fun deleteCopy()
}
