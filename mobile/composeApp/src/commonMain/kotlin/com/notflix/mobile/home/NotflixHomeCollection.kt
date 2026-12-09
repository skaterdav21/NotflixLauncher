package com.notflix.mobile.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.appearance.AppAppearance
import com.notflix.mobile.appearance.NotflixAppearanceRepository
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionFolder
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.CollectionSource
import com.nuvio.app.features.collection.CollectionSyncService
import com.nuvio.app.features.collection.findCollectionCatalog
import com.nuvio.app.features.home.isUnreleased
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.notflix.mobile.streams.NotflixProfileContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_tv_collection_account_checking
import nuvio.composeapp.generated.resources.notflix_tv_collection_account_local
import nuvio.composeapp.generated.resources.notflix_tv_collection_account_sync
import nuvio.composeapp.generated.resources.notflix_tv_collection_context_changed
import nuvio.composeapp.generated.resources.notflix_tv_collection_create
import nuvio.composeapp.generated.resources.notflix_tv_collection_created_account
import nuvio.composeapp.generated.resources.notflix_tv_collection_created_local
import nuvio.composeapp.generated.resources.notflix_tv_collection_creating
import nuvio.composeapp.generated.resources.notflix_tv_collection_exists
import nuvio.composeapp.generated.resources.notflix_tv_collection_failed
import nuvio.composeapp.generated.resources.notflix_tv_collection_help
import nuvio.composeapp.generated.resources.notflix_tv_home_collection_title
import nuvio.composeapp.generated.resources.notflix_tv_home_folder_action
import nuvio.composeapp.generated.resources.notflix_tv_home_folder_animated_movies
import nuvio.composeapp.generated.resources.notflix_tv_home_folder_comedy
import nuvio.composeapp.generated.resources.notflix_tv_home_folder_drama_series
import nuvio.composeapp.generated.resources.notflix_tv_home_folder_family_movies
import nuvio.composeapp.generated.resources.notflix_tv_home_folder_featured_movies
import nuvio.composeapp.generated.resources.notflix_tv_home_folder_new_movies
import nuvio.composeapp.generated.resources.notflix_tv_home_folder_new_series
import nuvio.composeapp.generated.resources.notflix_tv_home_folder_popular_movies
import nuvio.composeapp.generated.resources.notflix_tv_home_folder_popular_series
import nuvio.composeapp.generated.resources.notflix_tv_home_folder_sci_fi
import org.jetbrains.compose.resources.stringResource

/** Texts of the preset in the app language (the TV's `NotflixHomeCollectionTexts`). */
internal data class NotflixHomeCollectionTexts(
    val title: String,
    val popularMovies: String,
    val popularSeries: String,
    val animatedMovies: String,
    val newMovies: String,
    val newSeries: String,
    val familyMovies: String,
    val action: String,
    val comedy: String,
    val sciFi: String,
    val dramaSeries: String,
    val featuredMovies: String,
)

internal enum class NotflixCollectionResult { CREATED_LOCAL, CREATED_ACCOUNT, EXISTS, CONTEXT_CHANGED, FAILED }

/**
 * The TV's «Notflix Home» collection (`NotflixHomeCollectionPreset` / `NotflixHomeCollectionCreator`):
 * same identifier, folders and Cinemeta catalogues. Only Nuvio's own collection store and sync are used.
 */
internal object NotflixHomeCollection {
    const val ID = "notflix-inicio"
    private const val ADDON = "com.linvo.cinemeta"

    fun create(texts: NotflixHomeCollectionTexts, year: Int): Collection = Collection(
        id = ID, title = texts.title, pinToTop = true, viewMode = "ROWS", showAllTab = false,
        folders = listOf(
            folder("peliculas-populares", texts.popularMovies, "movie", "top"),
            folder("series-populares", texts.popularSeries, "series", "top"),
            folder("animacion", texts.animatedMovies, "movie", "top", "Animation"),
            folder("novedades-peliculas", texts.newMovies, "movie", "year", year.toString()),
            folder("novedades-series", texts.newSeries, "series", "year", year.toString()),
            folder("familia", texts.familyMovies, "movie", "top", "Family"),
            folder("accion", texts.action, "movie", "top", "Action"),
            folder("comedia", texts.comedy, "movie", "top", "Comedy"),
            folder("ciencia-ficcion", texts.sciFi, "movie", "top", "Sci-Fi"),
            folder("series-drama", texts.dramaSeries, "series", "top", "Drama"),
            folder("peliculas-destacadas", texts.featuredMovies, "movie", "imdbRating"),
        ),
    )

    internal fun folder(id: String, title: String, type: String, catalog: String, genre: String? = null) =
        CollectionFolder(
            id = id, title = title, tileShape = "poster",
            sources = listOf(CollectionSource(provider = "addon", addonId = ADDON, type = type, catalogId = catalog, genre = genre)),
        )

    internal fun catalogTarget(
        folder: CollectionFolder,
        addons: List<com.nuvio.app.features.addons.ManagedAddon>,
    ): com.nuvio.app.features.catalog.CatalogTarget.Addon? {
        val source = folder.resolvedSources.singleOrNull()?.addonCatalogSource() ?: return null
        val resolved = addons.findCollectionCatalog(source) ?: return null
        return com.nuvio.app.features.catalog.CatalogTarget.Addon(
            manifestUrl = resolved.addon.manifestUrl,
            contentType = source.type,
            catalogId = resolved.catalog.id,
            genre = source.genre,
            supportsPagination = resolved.catalog.extra.any { it.name.equals("skip", ignoreCase = true) },
        )
    }

    private val MULTI_SPACE_REGEX = Regex("\\s+")

    /** As the TV's store: an existing collection with the same identifier or name (spaces and case aside) wins. */
    fun collides(existing: List<Collection>, preset: Collection): Boolean {
        fun normalized(value: String) = value.trim().replace(MULTI_SPACE_REGEX, " ").lowercase()
        return existing.any { normalized(it.id) == normalized(preset.id) || normalized(it.title) == normalized(preset.title) }
    }

    private data class CachedFolderTitles(
        val items: List<com.nuvio.app.features.home.MetaPreview>,
        val fetchedAt: kotlin.time.TimeMark,
    )

    private val folderCacheLock = kotlinx.atomicfu.locks.SynchronizedObject()
    private val folderCache = linkedMapOf<String, CachedFolderTitles>()
    private val folderCacheTtl = 10L * 60L * 1000L
    private const val MAX_FOLDER_CACHE_ENTRIES = 32

    fun clearFolderCache() {
        kotlinx.atomicfu.locks.synchronized(folderCacheLock) { folderCache.clear() }
    }

    /**
     * Titles of one folder: its add-on catalogue (resolved as Nuvio's folder screen does), first page,
     * at most 40; unreleased titles left out when Nuvio's setting asks. Nothing when it cannot load.
     * Cached in memory for 10 minutes so scrolling rows off-screen and back never refetches over HTTP.
     */
    suspend fun loadFolder(
        folder: CollectionFolder,
        addons: List<com.nuvio.app.features.addons.ManagedAddon>,
    ): List<com.nuvio.app.features.home.MetaPreview> = runCatching {
        val target = catalogTarget(folder, addons) ?: return emptyList()
        val hideUnreleased = com.nuvio.app.features.home.HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent
        val cacheKey = "${target.manifestUrl}|${target.contentType}|${target.catalogId}|${target.genre.orEmpty()}|$hideUnreleased"
        kotlinx.atomicfu.locks.synchronized(folderCacheLock) { folderCache[cacheKey] }?.let { cached ->
            if (cached.fetchedAt.elapsedNow().inWholeMilliseconds <= folderCacheTtl) {
                return cached.items
            }
        }
        val page = com.nuvio.app.features.catalog.fetchCatalogPage(
            manifestUrl = target.manifestUrl,
            type = target.contentType,
            catalogId = target.catalogId,
            genre = target.genre,
            maxItems = NotflixHomeRules.COLLECTION_MAX_ITEMS,
        )
        currentCoroutineContext().ensureActive()
        val today = com.nuvio.app.features.watchprogress.CurrentDateProvider.todayIsoDate()
        val filtered = page.items.filterNot { hideUnreleased && it.isUnreleased(today) }
            .take(NotflixHomeRules.COLLECTION_MAX_ITEMS)
        if (filtered.isNotEmpty()) {
            val nowMark = kotlin.time.TimeSource.Monotonic.markNow()
            kotlinx.atomicfu.locks.synchronized(folderCacheLock) {
                if (folderCache.size >= MAX_FOLDER_CACHE_ENTRIES && !folderCache.containsKey(cacheKey)) {
                    folderCache.keys.firstOrNull()?.let { folderCache.remove(it) }
                }
                folderCache[cacheKey] = CachedFolderTitles(filtered, nowMark)
            }
        }
        filtered
    }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())

    private fun signedIn(): Boolean = (AuthRepository.state.value as? AuthState.Authenticated)?.isAnonymous == false

    /**
     * Signed in: bring the account's list, add, upload; a failed upload undoes the addition (as the TV).
     * Without an account the collection stays on this device.
     */
    suspend fun createFor(texts: NotflixHomeCollectionTexts, year: Int): NotflixCollectionResult {
        val context = NotflixProfileContext()
        val profileId = context.profileId
        val auth = AuthRepository.state.value
        if (auth is AuthState.Loading) return NotflixCollectionResult.CONTEXT_CHANGED
        val account = signedIn()
        val current = {
            context.isCurrent() &&
                NotflixAppearanceRepository.appearance.value == AppAppearance.NOTFLIX
        }
        return try {
            if (account && !CollectionSyncService.pullFromServer(profileId)) {
                return if (current()) NotflixCollectionResult.FAILED else NotflixCollectionResult.CONTEXT_CHANGED
            }
            if (!current()) return NotflixCollectionResult.CONTEXT_CHANGED
            val preset = create(texts, year)
            if (collides(CollectionRepository.collections.value, preset)) return NotflixCollectionResult.EXISTS
            CollectionRepository.addCollection(preset)
            val inserted = CollectionRepository.getCollection(preset.id)
            if (!account) return NotflixCollectionResult.CREATED_LOCAL
            if (!current()) return NotflixCollectionResult.CONTEXT_CHANGED
            val uploaded = CollectionSyncService.pushNow(profileId)
            if (!current()) return NotflixCollectionResult.CONTEXT_CHANGED
            if (uploaded) NotflixCollectionResult.CREATED_ACCOUNT
            else {
                // An edit made while uploading belongs to the user; never undo it or another profile.
                if (CollectionRepository.getCollection(preset.id) == inserted) {
                    CollectionRepository.removeCollection(preset.id)
                }
                NotflixCollectionResult.FAILED
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            NotflixCollectionResult.FAILED
        }
    }
}

@Composable
private fun notflixHomeCollectionTexts() = NotflixHomeCollectionTexts(
    title = stringResource(Res.string.notflix_tv_home_collection_title),
    popularMovies = stringResource(Res.string.notflix_tv_home_folder_popular_movies),
    popularSeries = stringResource(Res.string.notflix_tv_home_folder_popular_series),
    animatedMovies = stringResource(Res.string.notflix_tv_home_folder_animated_movies),
    newMovies = stringResource(Res.string.notflix_tv_home_folder_new_movies),
    newSeries = stringResource(Res.string.notflix_tv_home_folder_new_series),
    familyMovies = stringResource(Res.string.notflix_tv_home_folder_family_movies),
    action = stringResource(Res.string.notflix_tv_home_folder_action),
    comedy = stringResource(Res.string.notflix_tv_home_folder_comedy),
    sciFi = stringResource(Res.string.notflix_tv_home_folder_sci_fi),
    dramaSeries = stringResource(Res.string.notflix_tv_home_folder_drama_series),
    featuredMovies = stringResource(Res.string.notflix_tv_home_folder_featured_movies),
)

/** The TV's «Create Notflix Home» row (`NotflixHomeCollectionCreationContent`), in the Notflix settings. */
@Composable
internal fun NotflixHomeCollectionRow(isTablet: Boolean) {
    val texts = notflixHomeCollectionTexts()
    val auth by AuthRepository.state.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<NotflixCollectionResult?>(null) }
    val scope = rememberCoroutineScope()
    val account = stringResource(
        when {
            auth is AuthState.Loading -> Res.string.notflix_tv_collection_account_checking
            (auth as? AuthState.Authenticated)?.isAnonymous == false -> Res.string.notflix_tv_collection_account_sync
            else -> Res.string.notflix_tv_collection_account_local
        },
    )
    val message = result?.let {
        stringResource(
            when (it) {
                NotflixCollectionResult.CREATED_LOCAL -> Res.string.notflix_tv_collection_created_local
                NotflixCollectionResult.CREATED_ACCOUNT -> Res.string.notflix_tv_collection_created_account
                NotflixCollectionResult.EXISTS -> Res.string.notflix_tv_collection_exists
                NotflixCollectionResult.CONTEXT_CHANGED -> Res.string.notflix_tv_collection_context_changed
                NotflixCollectionResult.FAILED -> Res.string.notflix_tv_collection_failed
            },
        )
    }
    val year = remember { com.nuvio.app.features.watchprogress.CurrentDateProvider.todayIsoDate().take(4).toIntOrNull() ?: 2026 }
    SettingsNavigationRow(
        title = stringResource(
            if (busy) Res.string.notflix_tv_collection_creating else Res.string.notflix_tv_collection_create,
            texts.title,
        ),
        description = (message ?: stringResource(Res.string.notflix_tv_collection_help, texts.title)) + "\n" + account,
        enabled = !busy && auth !is AuthState.Loading,
        isTablet = isTablet,
        onClick = {
            if (!busy) {
                busy = true
                scope.launch {
                    result = try { NotflixHomeCollection.createFor(texts, year) } finally { busy = false }
                }
            }
        },
    )
}
