package com.nuvio.tv.music

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.ui.plainError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MusicGeminiState(
    /** This profile has a key. */
    val configured: Boolean = false,
    val generating: Boolean = false,
    /** The last ones asked for, kept so opening Music doesn't use up the key's quota. */
    val picks: GeminiMusicPicks = GeminiMusicPicks(),
    /** What the card says went wrong, or went right. */
    val error: String? = null,
    val notice: String? = null
)

/** The open profile's Gemini picks: songs and albums suggested by the owner's own Gemini key from what they listen to. */
class MusicGeminiStore internal constructor(private val library: MusicRuntime) {
    private val scope = CoroutineScope(SupervisorJob(library.job) + Dispatchers.Main)
    private val repository = MusicGeminiRepository(library)
    private val _state = MutableStateFlow(MusicGeminiState())
    val state: StateFlow<MusicGeminiState> = _state.asStateFlow()
    private lateinit var app: Context
    private lateinit var keys: GeminiKeyStore

    @Synchronized
    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        keys = GeminiKeyStore(app)
        MusicGeminiSettings.init(app)
        MusicGeminiSettings.load(library.profile)
        scope.launch {
            val (configured, saved) = withContext(Dispatchers.IO) {
                (keys.read(library.profile) != null) to MusicGeminiCache.load(app, library.profile)
            }
            _state.update { it.copy(configured = configured, picks = saved ?: it.picks) }
        }
    }

    fun saveKey(key: String) {
        if (key.isBlank()) return fail(R.string.music_gemini_paste_first)
        keys.write(library.profile, key)
        _state.update { it.copy(configured = true, error = null, notice = text(R.string.music_gemini_key_saved)) }
    }

    fun removeKey() {
        keys.write(library.profile, null)
        MusicGeminiCache.clear(app, library.profile)
        _state.value = MusicGeminiState(notice = text(R.string.music_gemini_key_removed))
    }

    fun setEnabled(enabled: Boolean) {
        update { it.copy(enabled = enabled) }
        if (enabled && _state.value.configured && _state.value.picks.isEmpty) generate()
    }

    fun update(change: (GeminiSettings) -> GeminiSettings) {
        MusicGeminiSettings.update(library.profile, change)
    }

    fun generate() {
        if (_state.value.generating) return
        val key = keys.read(library.profile) ?: return fail(R.string.music_gemini_add_first)
        _state.update { it.copy(generating = true, error = null, notice = null) }
        scope.launch {
            repository.generate(key, MusicGeminiSettings.load(library.profile)).fold(
                onSuccess = { picks ->
                    withContext(Dispatchers.IO) { MusicGeminiCache.save(app, library.profile, picks) }
                    update { it.copy(lastGeneratedAtMs = System.currentTimeMillis()) }
                    val count = picks.tracks.size + picks.albums.size
                    val notice = when {
                        picks.isEmpty -> text(R.string.music_gemini_nothing_playable)
                        picks.unmatched > 0 -> app.withAppLocale().resources
                            .getQuantityString(R.plurals.music_gemini_ready_unmatched, count, count, picks.unmatched)
                        else -> text(R.string.music_gemini_updated)
                    }
                    _state.update { it.copy(generating = false, picks = picks, notice = notice) }
                },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    _state.update { it.copy(generating = false, error = plainError(app, error, text(R.string.music_gemini_failed))) }
                }
            )
        }
    }

    fun clear() {
        MusicGeminiCache.clear(app, library.profile)
        _state.update { it.copy(picks = GeminiMusicPicks(), error = null, notice = text(R.string.music_gemini_cleared)) }
    }

    private fun fail(message: Int) = _state.update { it.copy(error = text(message), notice = null) }

    private fun text(id: Int): String = app.withAppLocale().getString(id)
}
