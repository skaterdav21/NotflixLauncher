package com.nuvio.tv.core.di

import com.nuvio.tv.data.local.ProfileDataStore
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.profile.ProfileScopedCredentialStore
import com.nuvio.tv.core.tracking.TrackingHistoryWriter
import com.nuvio.tv.core.tracking.TrackingLibraryProvider
import com.nuvio.tv.core.tracking.TrackingProgressProvider
import com.nuvio.tv.core.tracking.TrackingProvider
import com.nuvio.tv.core.tracking.TrackingRatingProvider
import com.nuvio.tv.data.wetrakr.AndroidWeTrakrAuthPersistence
import com.nuvio.tv.data.wetrakr.AndroidWeTrakrSyncStorage
import com.nuvio.tv.data.wetrakr.WeTrakrApiClient
import com.nuvio.tv.data.wetrakr.WeTrakrAuthStore
import com.nuvio.tv.data.wetrakr.WeTrakrHistoryWriter
import com.nuvio.tv.data.wetrakr.WeTrakrLibraryProvider
import com.nuvio.tv.data.wetrakr.WeTrakrProgressProvider
import com.nuvio.tv.data.wetrakr.WeTrakrRatings
import com.nuvio.tv.data.wetrakr.WeTrakrSyncRepository
import com.nuvio.tv.data.wetrakr.WeTrakrTrackingProvider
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
object WeTrakrModule {
    @Provides
    @Singleton
    fun authStore(persistence: AndroidWeTrakrAuthPersistence, profileDataStore: ProfileDataStore): WeTrakrAuthStore {
        val store = WeTrakrAuthStore(persistence)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            profileDataStore.activeProfileId.collect(store::selectProfile)
        }
        return store
    }

    @Provides
    @IntoSet
    fun credentialStore(store: WeTrakrAuthStore): ProfileScopedCredentialStore = store

    @Provides
    @Singleton
    fun api(store: WeTrakrAuthStore): WeTrakrApiClient = WeTrakrApiClient(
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
        storage: AndroidWeTrakrSyncStorage,
        auth: WeTrakrAuthStore,
        api: WeTrakrApiClient,
        profiles: ProfileManager
    ) = WeTrakrSyncRepository(
        storage, auth, api, profiles.activeProfileId,
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class WeTrakrBindingsModule {
    @Binds
    @IntoSet
    abstract fun bindProvider(provider: WeTrakrTrackingProvider): TrackingProvider

    @Binds
    @IntoSet
    abstract fun bindLibrary(provider: WeTrakrLibraryProvider): TrackingLibraryProvider

    @Binds
    @IntoSet
    abstract fun bindProgress(provider: WeTrakrProgressProvider): TrackingProgressProvider

    @Binds
    @IntoSet
    abstract fun bindHistory(writer: WeTrakrHistoryWriter): TrackingHistoryWriter

    @Binds
    @IntoSet
    abstract fun bindRatings(provider: WeTrakrRatings): TrackingRatingProvider
}
