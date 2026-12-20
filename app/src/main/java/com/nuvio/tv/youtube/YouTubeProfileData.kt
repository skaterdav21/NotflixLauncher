package com.nuvio.tv.youtube

import android.content.Context
import com.nuvio.tv.core.profile.ProfileScopedCredentialStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Clears OneTube's per-profile data when a Nuvio profile is deleted, so a new profile that reuses
 * the id starts signed out and with an empty Continue Watching row.
 */
@Singleton
class YouTubeProfileData @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : ProfileScopedCredentialStore {

    override fun removeProfile(profileId: Int) {
        YouTubeProgress.removeProfile(context, profileId)
        YouTubeAccountScopes.removeProfile(context, profileId)
    }

    /**
     * Signing out of the Nuvio account: the profiles go, so their watch records go too.
     * Profile 1's record and every YouTube sign-in are kept, as they were before profiles split.
     */
    override fun clearAllProfiles() {
        val names = File(context.applicationInfo.dataDir, "shared_prefs").list().orEmpty()
        names.mapNotNull { PROFILE_STORE.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }
            .toSet()
            .forEach { YouTubeProgress.removeProfile(context, it) }
    }

    private companion object {
        val PROFILE_STORE = Regex("""youtube_progress(?:_hidden)?_p(\d+)\.xml""")
    }
}

@Module
@InstallIn(SingletonComponent::class)
object YouTubeProfileDataModule {
    @Provides
    @IntoSet
    fun credentialStore(store: YouTubeProfileData): ProfileScopedCredentialStore = store
}
