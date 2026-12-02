package com.notflix.mobile.hidden

import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.streams.epochMs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Stable key of a hidden title, "apiType:id" (same as Notflix TV). */
fun hiddenTitleKey(apiType: String, id: String): String =
    "${apiType.trim().lowercase()}:${id.trim()}"

/** Stored under `hidden_metadata`; same field names as the TV. */
@Serializable
data class HiddenTitleMetadata(val title: String? = null, val poster: String? = null)

/** Stored under `hidden_changes` as {"key": {"h": hidden, "t": epoch ms}}: when each hide or show happened. */
@Serializable
data class HiddenTitleChange(val h: Boolean, val t: Long)

/** The hidden titles of one profile. Pure: every change returns a new value. */
data class HiddenTitlesData(
    val keys: Set<String> = emptySet(),
    val metadata: Map<String, HiddenTitleMetadata> = emptyMap(),
    val changes: Map<String, HiddenTitleChange> = emptyMap(),
) {
    fun hide(key: String, title: String?, poster: String?, nowMs: Long): HiddenTitlesData {
        val previous = metadata[key]
        val updated = HiddenTitleMetadata(
            title = title?.takeIf { it.isNotBlank() } ?: previous?.title,
            poster = poster?.takeIf { it.isNotBlank() } ?: previous?.poster,
        )
        return copy(
            keys = keys + key,
            metadata = metadata + (key to updated),
            changes = changes + (key to HiddenTitleChange(h = true, t = nowMs)),
        )
    }

    /** The change is kept (h = false) so a future sync can tell "shown again" from "never hidden". */
    fun show(key: String, nowMs: Long): HiddenTitlesData = copy(
        keys = keys - key,
        metadata = metadata - key,
        changes = changes + (key to HiddenTitleChange(h = false, t = nowMs)),
    )

    fun isHidden(apiType: String, id: String): Boolean = hiddenTitleKey(apiType, id) in keys

    /**
     * The hidden titles as posters for the list screen, last hidden first. The key gives type and id
     * ("movie:tt1"); `hidden_metadata` gives title and poster (a title without one shows its name).
     */
    fun asPreviews(): List<MetaPreview> = keys
        .sortedByDescending { changes[it]?.t ?: 0L }
        .map { key ->
            val meta = metadata[key]
            MetaPreview(
                id = key.substringAfter(':'),
                type = key.substringBefore(':'),
                name = meta?.title?.takeIf { it.isNotBlank() } ?: key.substringAfter(':'),
                poster = meta?.poster?.takeIf { it.isNotBlank() },
            )
        }
}

private val json = Json { ignoreUnknownKeys = true }

internal object HiddenTitlesCodec {
    const val KEYS = "hidden_keys"
    const val METADATA = "hidden_metadata"
    const val CHANGES = "hidden_changes"

    private val metadataSerializer = MapSerializer(String.serializer(), HiddenTitleMetadata.serializer())
    private val changesSerializer = MapSerializer(String.serializer(), HiddenTitleChange.serializer())

    fun encodeMetadata(value: Map<String, HiddenTitleMetadata>): String = json.encodeToString(metadataSerializer, value)
    fun decodeMetadata(raw: String?): Map<String, HiddenTitleMetadata> = decode(raw, metadataSerializer).orEmpty()

    fun encodeChanges(value: Map<String, HiddenTitleChange>): String = json.encodeToString(changesSerializer, value)
    fun decodeChanges(raw: String?): Map<String, HiddenTitleChange> = decode(raw, changesSerializer).orEmpty()

    private fun <T> decode(raw: String?, serializer: KSerializer<T>): T? =
        raw?.takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }
}

data class HiddenTitleUndo(val profileId: Int, val key: String, val title: String)

/** Hidden titles per profile. Keys and formats are those of the TV. */
object NotflixHiddenTitles {
    private val cache = mutableMapOf<Int, HiddenTitlesData>()
    private val _revision = MutableStateFlow(0)
    private val _undo = MutableStateFlow<HiddenTitleUndo?>(null)

    /** Bumps on every change so Compose can re-read [dataFor]. */
    val revision: StateFlow<Int> = _revision.asStateFlow()
    val undo: StateFlow<HiddenTitleUndo?> = _undo.asStateFlow()

    fun dataFor(profileId: Int = ProfileRepository.activeProfileId): HiddenTitlesData =
        cache.getOrPut(profileId) {
            fun load(key: String) = runCatching { NotflixProfileStorage.load(profileId, key) }.getOrNull()
            HiddenTitlesData(
                // A set of texts, like the TV's stringSetPreferencesKey("hidden_keys").
                keys = runCatching { NotflixProfileStorage.loadStringSet(profileId, HiddenTitlesCodec.KEYS) }.getOrNull().orEmpty(),
                metadata = HiddenTitlesCodec.decodeMetadata(load(HiddenTitlesCodec.METADATA)),
                changes = HiddenTitlesCodec.decodeChanges(load(HiddenTitlesCodec.CHANGES)),
            )
        }

    fun hide(preview: MetaPreview, profileId: Int = ProfileRepository.activeProfileId, nowMs: Long = epochMs()) {
        val key = hiddenTitleKey(preview.type, preview.id)
        update(profileId, dataFor(profileId).hide(key, preview.name, preview.poster, nowMs))
        _undo.value = HiddenTitleUndo(profileId, key, preview.name)
        com.notflix.mobile.sync.NotflixSettingsSync.localChanged(profileId)
    }

    fun show(key: String, profileId: Int = ProfileRepository.activeProfileId, nowMs: Long = epochMs()) {
        update(profileId, dataFor(profileId).show(key, nowMs))
        if (_undo.value?.key == key) _undo.value = null
        com.notflix.mobile.sync.NotflixSettingsSync.localChanged(profileId)
    }

    fun undoLast() {
        _undo.value?.let { show(it.key, it.profileId) }
    }

    fun clearUndo(undo: HiddenTitleUndo) {
        if (_undo.value == undo) _undo.value = null
    }

    internal fun applyFromSync(profileId: Int, data: HiddenTitlesData) {
        if (data != dataFor(profileId)) update(profileId, data)
    }

    internal fun clearAccountState() {
        cache.clear()
        _undo.value = null
        _revision.value++
    }

    private fun update(profileId: Int, data: HiddenTitlesData) {
        cache[profileId] = data
        runCatching {
            NotflixProfileStorage.saveStringSet(profileId, HiddenTitlesCodec.KEYS, data.keys)
            NotflixProfileStorage.save(profileId, HiddenTitlesCodec.METADATA, HiddenTitlesCodec.encodeMetadata(data.metadata))
            NotflixProfileStorage.save(profileId, HiddenTitlesCodec.CHANGES, HiddenTitlesCodec.encodeChanges(data.changes))
        }
        _revision.value++
    }
}
