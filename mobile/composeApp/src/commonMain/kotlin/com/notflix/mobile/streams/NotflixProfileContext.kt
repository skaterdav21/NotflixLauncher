package com.notflix.mobile.streams

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.features.profiles.ProfileRepository

/** Captured owner of a draft or published result, including leaving and returning to the same slot. */
internal class NotflixProfileContext {
    val profileId = ProfileRepository.activeProfileId
    private val profile = ProfileRepository.state.value
    private val account = AuthRepository.state.value

    fun isCurrent(): Boolean = ProfileRepository.activeProfileId == profileId &&
        ProfileRepository.state.value === profile && AuthRepository.state.value == account
}
