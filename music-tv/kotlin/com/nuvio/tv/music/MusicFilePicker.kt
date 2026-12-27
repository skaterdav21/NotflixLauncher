package com.nuvio.tv.music

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Opens the system's file picker for songs the scan can't see, and hands them to [onPicked]. */
@Composable
internal fun rememberMusicFilePicker(onPicked: (List<Song>) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            onPicked(withContext(Dispatchers.IO) { uris.map { pickedSong(context.applicationContext, it) } })
        }
    }
    return {
        // Many TV boxes have no file picker at all.
        runCatching { launcher.launch(arrayOf("audio/*")) }
            .onFailure { Toast.makeText(context, R.string.music_source_no_picker, Toast.LENGTH_LONG).show() }
    }
}

private fun pickedSong(app: Context, uri: Uri): Song {
    // Kept, so the song still plays from the queue after a restart.
    runCatching { app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    val name = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()
    return Song(
        videoId = "local:$uri", title = name.substringBeforeLast('.').ifBlank { name }, artist = "",
        thumbnailUrl = null, localUri = uri.toString(),
    )
}
