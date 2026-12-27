package com.nuvio.tv.core.discover

import android.content.Context
import com.nuvio.tv.core.profile.ProfileScopedCredentialStore
import com.nuvio.tv.core.ratinglimit.RatingLimitGate
import com.nuvio.tv.core.discover.ask.AskSpend
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Removes a deleted profile's Discover files, or all of them on sign-out, so a later profile starts clean. */
@Singleton
class DiscoverProfileFiles @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: dagger.Lazy<DiscoverEngine>,
    private val spend: AskSpend,
    private val ratingLimit: dagger.Lazy<RatingLimitGate>
) : ProfileScopedCredentialStore {
    private fun folder() = File(context.filesDir, "discover")

    override fun removeProfile(profileId: Int) {
        discoverDeleteProfileFiles(folder(), profileId)
        engine.get().forget(profileId)
        spend.forget(profileId)
        ratingLimit.get().forgetProfile(profileId)
    }

    override fun clearAllProfiles() {
        discoverDeleteProfileFiles(folder(), null)
        engine.get().forget(null)
        spend.forget(null)
        ratingLimit.get().forgetAll()
    }
}

internal fun discoverDeleteProfileFiles(folder: File, profileId: Int?) {
    if (profileId == null) {
        folder.deleteRecursively()
        return
    }
    listOf("pool", "ai", "taste", "shown", "mood_ai").forEach { File(folder, "${it}_$profileId.json").delete() }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DiscoverProfileFilesModule {
    @Binds
    @IntoSet
    abstract fun bindFiles(files: DiscoverProfileFiles): ProfileScopedCredentialStore
}
