package com.nuvio.tv.core.di

import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.profile.ProfileScopedCredentialStore
import com.nuvio.tv.core.tracking.TrackingHistoryWriter
import com.nuvio.tv.core.tracking.TrackingLibraryProvider
import com.nuvio.tv.core.tracking.TrackingProgressProvider
import com.nuvio.tv.core.tracking.TrackingProvider
import com.nuvio.tv.core.tracking.TrackingRatingProvider
import com.nuvio.tv.data.anilist.AndroidAniListAuthPersistence
import com.nuvio.tv.data.anilist.AndroidAniListSyncStorage
import com.nuvio.tv.data.anilist.AniListApiClient
import com.nuvio.tv.data.anilist.AniListAuthStore
import com.nuvio.tv.data.anilist.AniListHistoryWriter
import com.nuvio.tv.data.anilist.AniListIdResolver
import com.nuvio.tv.data.anilist.AniListLibraryProvider
import com.nuvio.tv.data.anilist.AniListProgressProvider
import com.nuvio.tv.data.anilist.AniListRatings
import com.nuvio.tv.data.anilist.AniListSyncRepository
import com.nuvio.tv.data.anilist.AniListTrackingProvider
import com.nuvio.tv.data.local.ProfileDataStore
import com.nuvio.tv.data.local.TraktSettingsDataStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object AniListModule {
    @Provides
    @Singleton
    fun authStore(persistence: AndroidAniListAuthPersistence, profileDataStore: ProfileDataStore): AniListAuthStore {
        val store = AniListAuthStore(persistence)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            profileDataStore.activeProfileId.collect(store::selectProfile)
        }
        return store
    }

    @Provides
    @IntoSet
    fun credentialStore(store: AniListAuthStore): ProfileScopedCredentialStore = store

    @Provides
    @Singleton
    fun api(store: AniListAuthStore): AniListApiClient = AniListApiClient(
        store,
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .build()
    )

    @Provides
    @Singleton
    fun syncRepository(
        storage: AndroidAniListSyncStorage,
        auth: AniListAuthStore,
        api: AniListApiClient,
        profiles: ProfileManager,
        settings: TraktSettingsDataStore
    ) = AniListSyncRepository(
        storage, auth, api, AniListIdResolver(api), profiles.activeProfileId,
        settings.simklAnimeIdPreference,
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AniListBindingsModule {
    @Binds
    @IntoSet
    abstract fun bindProvider(provider: AniListTrackingProvider): TrackingProvider

    @Binds
    @IntoSet
    abstract fun bindLibrary(provider: AniListLibraryProvider): TrackingLibraryProvider

    @Binds
    @IntoSet
    abstract fun bindProgress(provider: AniListProgressProvider): TrackingProgressProvider

    @Binds
    @IntoSet
    abstract fun bindHistory(writer: AniListHistoryWriter): TrackingHistoryWriter

    @Binds
    @IntoSet
    abstract fun bindRatings(provider: AniListRatings): TrackingRatingProvider
}
