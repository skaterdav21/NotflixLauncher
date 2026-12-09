package com.nuvio.tv.livetv.sync

import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** What the Live TV settings screen needs from a Google Drive sync, main profile or a profile of its own. */
interface DriveSyncController {
    val state: StateFlow<DriveSyncState>
    fun beginSignIn(forImport: Boolean = false)
    fun cancelSignIn()
    fun disconnect()
    fun setAutoSync(enabled: Boolean)
    fun backUpNow()
    fun restoreNow()
    suspend fun backupInfo(): LiveTvDriveSync.BackupInfo?
    fun localChangedAt(): Long

    /** Writes [data] (a setup in the backup format) to this sync's own part of Live TV's stored data. */
    suspend fun applyLocally(data: JSONObject)
}
