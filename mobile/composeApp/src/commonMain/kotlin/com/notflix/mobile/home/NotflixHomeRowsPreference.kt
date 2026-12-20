package com.notflix.mobile.home

import com.notflix.mobile.streams.NotflixProfileStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Per-profile Home row choices: Top 10 rows and the « · add-on» suffix of catalog rows. Both on by default. */
internal object NotflixHomeRowsPreference {
    private const val SHOW_TOP10_KEY = "notflix_home_show_top10"
    private const val SHOW_ADDON_NAME_KEY = "notflix_home_show_addon_name"
    private const val SHOW_MY_LIST_KEY = "notflix_home_show_my_list"
    private const val SHOW_FOR_YOU_KEY = "notflix_home_show_for_you"
    private const val SHOW_TRAILER_FEED_KEY = "notflix_show_trailer_feed"
    private const val FLOATING_NAV_BAR_KEY = "notflix_floating_nav_bar"

    private val _revision = MutableStateFlow(0)
    /** Bumps on every change so Home and Settings redraw. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun showTop10(profileId: Int): Boolean = NotflixProfileStorage.loadBoolean(profileId, SHOW_TOP10_KEY) ?: true

    fun setShowTop10(profileId: Int, show: Boolean) = save(profileId, SHOW_TOP10_KEY, show)

    fun showMyList(profileId: Int): Boolean = NotflixProfileStorage.loadBoolean(profileId, SHOW_MY_LIST_KEY) ?: true

    fun setShowMyList(profileId: Int, show: Boolean) = save(profileId, SHOW_MY_LIST_KEY, show)

    fun showForYou(profileId: Int): Boolean = NotflixProfileStorage.loadBoolean(profileId, SHOW_FOR_YOU_KEY) ?: true

    fun setShowForYou(profileId: Int, show: Boolean) = save(profileId, SHOW_FOR_YOU_KEY, show)

    /** The "Trailers" tab of the bottom bar; on by default, some people do not want it (promoter 30-11). */
    fun showTrailerFeed(profileId: Int): Boolean = NotflixProfileStorage.loadBoolean(profileId, SHOW_TRAILER_FEED_KEY) ?: true

    fun setShowTrailerFeed(profileId: Int, show: Boolean) = save(profileId, SHOW_TRAILER_FEED_KEY, show)

    /** Optional Netflix-style translucent floating pill nav bar (off by default, toggle in Home settings). */
    fun floatingNavBar(profileId: Int): Boolean = NotflixProfileStorage.loadBoolean(profileId, FLOATING_NAV_BAR_KEY) ?: false

    fun setFloatingNavBar(profileId: Int, enabled: Boolean) = save(profileId, FLOATING_NAV_BAR_KEY, enabled)

    fun showAddonName(profileId: Int): Boolean = NotflixProfileStorage.loadBoolean(profileId, SHOW_ADDON_NAME_KEY) ?: true

    fun setShowAddonName(profileId: Int, show: Boolean) = save(profileId, SHOW_ADDON_NAME_KEY, show)

    private fun save(profileId: Int, key: String, value: Boolean) {
        NotflixProfileStorage.saveBoolean(profileId, key, value)
        _revision.update { it + 1 }
    }
}
