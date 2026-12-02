package com.notflix.mobile

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileState
import kotlinx.coroutines.flow.MutableStateFlow

/** Only test memory is changed; no account, profile RPC or app data is used. */
internal class ReviewProfileFixture : AutoCloseable {
    @Suppress("UNCHECKED_CAST")
    private fun <T> state(owner: Any): MutableStateFlow<T> =
        owner.javaClass.getDeclaredField("_state").apply { isAccessible = true }.get(owner) as MutableStateFlow<T>

    private val auth = state<AuthState>(AuthRepository)
    private val profiles = state<ProfileState>(ProfileRepository)
    private val index = ProfileRepository.javaClass.getDeclaredField("activeProfileIndex").apply { isAccessible = true }
    private val originalAuth = auth.value
    private val originalProfiles = profiles.value
    private val originalIndex = ProfileRepository.activeProfileId

    fun select(profile: Int, account: String = "review-account") {
        auth.value = AuthState.Authenticated(account, null, false)
        index.setInt(ProfileRepository, profile)
        val choices = (1..2).map { NuvioProfile(id = "review-$it", userId = account, profileIndex = it, name = "Review $it") }
        profiles.value = ProfileState(profiles = choices, activeProfile = choices.first { it.profileIndex == profile }, isLoaded = true)
    }

    override fun close() {
        index.setInt(ProfileRepository, originalIndex)
        profiles.value = originalProfiles
        auth.value = originalAuth
    }
}
