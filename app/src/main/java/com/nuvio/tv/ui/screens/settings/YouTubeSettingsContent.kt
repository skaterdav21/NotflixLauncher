package com.nuvio.tv.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.youtube.YouTubeContentRegion
import com.nuvio.tv.youtube.YouTubeSettings
import java.util.Locale
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Login
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.YouTubeAccountViewModel

/** Settings → YouTube: sign in with a code from youtube.com/activate, or sign out. */
@Composable
internal fun YouTubeSettingsContent(
    viewModel: YouTubeAccountViewModel = hiltViewModel(),
    initialFocusRequester: FocusRequester? = null
) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(Unit) { viewModel.refresh() }

    val context = LocalContext.current
    var sponsorOn by remember { mutableStateOf(YouTubeSettings.sponsorBlockEnabled(context)) }
    var categories by remember { mutableStateOf(YouTubeSettings.sponsorCategoriesOn(context)) }
    var quality by remember { mutableStateOf(YouTubeSettings.preferredHeight(context)) }
    var volumeOffset by remember { mutableStateOf(YouTubeSettings.volumeOffsetDb(context)) }
    var hiddenTabs by remember { mutableStateOf(YouTubeSettings.hiddenTabs(context)) }
    var autoplay by remember { mutableStateOf(YouTubeSettings.autoplayNext(context)) }
    var autoSubtitles by remember { mutableStateOf(YouTubeSettings.autoSubtitles(context)) }
    var videoPreviews by remember { mutableStateOf(YouTubeSettings.videoPreviews(context)) }
    var previewSound by remember { mutableStateOf(YouTubeSettings.previewSound(context)) }
    var sponsorAsk by remember { mutableStateOf(YouTubeSettings.sponsorAsk(context)) }
    var sponsorNotice by remember { mutableStateOf(YouTubeSettings.sponsorNotice(context)) }
    var deTitles by remember { mutableStateOf(YouTubeSettings.deArrowTitles(context)) }
    var tabOrder by remember { mutableStateOf(YouTubeSettings.tabOrder(context)) }
    var reordering by remember { mutableStateOf(false) }
    var pickingTabs by remember { mutableStateOf(false) }
    var pickingSkips by remember { mutableStateOf(false) }
    var rememberTab by remember { mutableStateOf(YouTubeSettings.rememberLastTab(context)) }
    var deThumbs by remember { mutableStateOf(YouTubeSettings.deArrowThumbnails(context)) }
    var hiddenWords by remember { mutableStateOf(YouTubeSettings.hiddenKeywords(context)) }
    var hiddenChannels by remember { mutableStateOf(YouTubeSettings.hiddenChannels(context)) }
    var newWord by remember { mutableStateOf("") }
    var addingWord by remember { mutableStateOf(false) }
    var hideShorts by remember { mutableStateOf(YouTubeSettings.hideShorts(context)) }
    var hideWatched by remember { mutableStateOf(YouTubeSettings.hideWatched(context)) }
    var hideUpcoming by remember { mutableStateOf(YouTubeSettings.hideUpcoming(context)) }
    var codec by remember { mutableStateOf(YouTubeSettings.codecPreference(context)) }
    var compatibility by remember { mutableStateOf(YouTubeSettings.compatibilityMode(context)) }
    var contentRegion by remember { mutableStateOf(YouTubeSettings.contentRegion(context)) }
    var showContentRegion by remember { mutableStateOf(false) }
    var continueWatchingHome by remember { mutableStateOf(YouTubeSettings.continueWatchingOnHome(context)) }
    var cardSize by remember { mutableStateOf(YouTubeSettings.cardSizeDp(context)) }
    var pickingCardSize by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()
    val scrollScope = androidx.compose.runtime.rememberCoroutineScope()
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        SettingsDetailHeader(
            title = stringResource(R.string.onetube_settings_onetube),
            subtitle = stringResource(R.string.onetube_settings_sign_in_to_see_your_subscriptions_and_watch)
        )

        // The header and the signed-in account row can't take focus, so a move onto any row of the first card scrolls
        // back to the top to show them (the card fits the screen).
        SettingsGroupCard(
            title = stringResource(R.string.onetube_settings_account),
            modifier = Modifier
                .onFocusEvent { if (it.hasFocus) scrollScope.launch { scrollState.animateScrollTo(0) } }
                .onPreviewKeyEvent { event ->
                    if (event.type == androidx.compose.ui.input.key.KeyEventType.KeyUp &&
                        event.key == androidx.compose.ui.input.key.Key.DirectionUp
                    ) scrollScope.launch { scrollState.animateScrollTo(0) }
                    false
                }
        ) {
            val first = if (initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier
            when {
                state.code != null -> {
                    Text(
                        text = stringResource(R.string.iptv_gp_onetube_go_to, state.url.orEmpty()),
                        style = MaterialTheme.typography.bodyLarge,
                        color = NuvioTheme.colors.TextSecondary,
                        modifier = Modifier.padding(vertical = NuvioTheme.spacing.sm)
                    )
                    Text(
                        text = state.code.orEmpty(),
                        style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                        color = NuvioTheme.colors.TextPrimary,
                        modifier = Modifier.fillMaxWidth().padding(vertical = NuvioTheme.spacing.sm)
                    )
                    SettingsActionRow(
                        title = stringResource(R.string.onetube_settings_cancel),
                        subtitle = stringResource(R.string.onetube_settings_waiting_for_you_to_approve_on_your_other),
                        onClick = viewModel::cancelSignIn,
                        modifier = first
                    )
                }
                state.signedIn -> {
                    // One row that opens the accounts box, as OneTube's did: switch account, add one, or sign out.
                    var showAccounts by remember { mutableStateOf(false) }
                    SettingsActionRow(
                        title = stringResource(R.string.onetube_settings_signed_in),
                        subtitle = state.accountName ?: stringResource(R.string.iptv_gp_onetube_connected),
                        onClick = { showAccounts = true },
                        modifier = first
                    )
                    if (showAccounts) {
                        NuvioMenuDialog(
                            title = stringResource(R.string.onetube_settings_account),
                            onDismiss = { showAccounts = false },
                            suppressFirstKeyUp = false
                        ) {
                            state.accounts.forEach { a ->
                                NuvioMenuRow(
                                    label = a.name,
                                    description = a.detail,
                                    value = if (a.selected) stringResource(R.string.onetube_settings_in_use) else null,
                                    onClick = { showAccounts = false; viewModel.selectAccount(a.id) }
                                )
                            }
                            NuvioMenuRow(
                                label = stringResource(R.string.onetube_add_account),
                                onClick = { showAccounts = false; viewModel.startSignIn() }
                            )
                            NuvioMenuRow(
                                label = stringResource(R.string.onetube_settings_sign_out),
                                description = stringResource(R.string.onetube_settings_removes_the_account_from_this_device),
                                onClick = { showAccounts = false; viewModel.signOut() }
                            )
                        }
                    }
                }
                else -> {
                    SettingsActionRow(
                        title = stringResource(R.string.onetube_settings_sign_in),
                        subtitle = state.error ?: stringResource(R.string.iptv_gp_onetube_get_code),
                        onClick = viewModel::startSignIn,
                        leadingIcon = Icons.Default.Login,
                        modifier = first
                    )
                }
            }
        }

        SettingsGroupCard(title = stringResource(R.string.onetube_settings_playback)) {
            SettingsToggleRow(
                title = stringResource(R.string.onetube_settings_thumbnail_previews),
                subtitle = stringResource(R.string.onetube_settings_play_a_preview_when_you_pause_on_a),
                checked = videoPreviews,
                onToggle = {
                    videoPreviews = !videoPreviews
                    YouTubeSettings.setVideoPreviews(context, videoPreviews)
                }
            )
            if (videoPreviews) {
                SettingsToggleRow(
                    title = stringResource(R.string.onetube_settings_thumbnail_previews_play_with_sound),
                    subtitle = stringResource(R.string.onetube_settings_off_plays_previews_muted),
                    checked = previewSound,
                    onToggle = {
                        previewSound = !previewSound
                        YouTubeSettings.setPreviewSound(context, previewSound)
                    }
                )
            }
            SettingsToggleRow(
                title = stringResource(R.string.onetube_settings_automatically_select_subtitles),
                subtitle = stringResource(R.string.onetube_settings_start_onetube_videos_with_your_preferred_subtitles_when),
                checked = autoSubtitles,
                onToggle = {
                    autoSubtitles = !autoSubtitles
                    YouTubeSettings.setAutoSubtitles(context, autoSubtitles)
                }
            )
            SettingsActionRow(
                title = stringResource(R.string.onetube_settings_content_region),
                subtitle = stringResource(R.string.onetube_settings_the_country_whose_videos_show_in_news_and),
                value = contentRegionLabel(contentRegion),
                onClick = { showContentRegion = true }
            )
            SettingsToggleRow(
                title = stringResource(R.string.onetube_settings_autoplay_next_video),
                subtitle = stringResource(R.string.onetube_settings_when_a_video_ends_play_a_related_video),
                checked = autoplay,
                onToggle = {
                    autoplay = !autoplay
                    YouTubeSettings.setAutoplayNext(context, autoplay)
                }
            )
            com.nuvio.tv.youtube.OneTubeBackgroundSettingRow() // Launcher
            com.nuvio.tv.youtube.NuTubeMiniWindowSettingRow()
            SettingsActionRow(
                title = stringResource(R.string.onetube_settings_device_compatibility),
                subtitle = YouTubeSettings.compatibilityDescription(context, compatibility),
                value = YouTubeSettings.compatibilityLabel(context, compatibility),
                onClick = {
                    val next = when (compatibility) {
                        "auto" -> "on"
                        "on" -> "off"
                        else -> "auto"
                    }
                    YouTubeSettings.setCompatibilityMode(context, next)
                    compatibility = next
                }
            )
            SettingsActionRow(
                title = stringResource(R.string.onetube_settings_video_format),
                subtitle = if (YouTubeSettings.compatibilityActive(context))
                    "Auto uses H.264 on this device for smoother playback. Pick H.264 if video stutters."
                else "Auto prefers VP9, then H.264, and leaves AV1 for last. Pick H.264 if video stutters.",
                value = YouTubeSettings.codecLabel(codec),
                onClick = {
                    val before = compatibility
                    val choices = YouTubeSettings.codecChoices
                    codec = choices[(choices.indexOf(codec).coerceAtLeast(0) + 1) % choices.size]
                    YouTubeSettings.setCodecPreference(context, codec)
                    YouTubeSettings.onUserSelectedCodec(context, codec)
                    compatibility = YouTubeSettings.compatibilityMode(context)
                    if (before != "off" && compatibility == "off") {
                        Toast.makeText(
                            context,
                            "Compatibility mode off for full codec quality",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            )
            SettingsActionRow(
                title = stringResource(R.string.onetube_settings_default_quality),
                subtitle = if (quality <= 0 && YouTubeSettings.compatibilityActive(context))
                    "Auto currently starts at ${YouTubeSettings.compatibilityMaxHeight(context)}p on this device. You can still change it in the player."
                else "The video size to start at. You can still change it in the player.",
                value = YouTubeSettings.qualityLabel(quality),
                onClick = {
                    val before = compatibility
                    val choices = YouTubeSettings.qualityCycle(context)
                    quality = choices[(choices.indexOf(quality).coerceAtLeast(0) + 1) % choices.size]
                    YouTubeSettings.setPreferredHeight(context, quality)
                    YouTubeSettings.onUserSelectedQuality(context, quality)
                    compatibility = YouTubeSettings.compatibilityMode(context)
                    when {
                        before != "off" && compatibility == "off" ->
                            Toast.makeText(
                                context,
                                "Compatibility mode off for higher quality",
                                Toast.LENGTH_SHORT,
                            ).show()
                        before == "off" && compatibility == "auto" && quality <= 0 ->
                            Toast.makeText(
                                context,
                                "Compatibility mode back on Automatic",
                                Toast.LENGTH_SHORT,
                            ).show()
                    }
                }
            )
            SettingsActionRow(
                title = stringResource(R.string.onetube_settings_volume_offset),
                subtitle = stringResource(R.string.onetube_settings_makes_onetube_quieter_or_louder_than_the_other),
                value = YouTubeSettings.volumeOffsetLabel(volumeOffset),
                onClick = {
                    val choices = YouTubeSettings.volumeOffsetChoices
                    volumeOffset = choices[(choices.indexOf(volumeOffset).coerceAtLeast(0) + 1) % choices.size]
                    YouTubeSettings.setVolumeOffsetDb(context, volumeOffset)
                }
            )
        }

        SettingsGroupCard(
            title = stringResource(R.string.onetube_settings_sponsorblock),
            subtitle = stringResource(R.string.onetube_settings_skips_parts_of_videos_that_viewers_have_marked)
        ) {
            SettingsToggleRow(
                title = stringResource(R.string.onetube_settings_skip_marked_segments),
                subtitle = stringResource(R.string.onetube_settings_jumps_past_them_and_shows_what_was_skipped),
                checked = sponsorOn,
                onToggle = {
                    sponsorOn = !sponsorOn
                    YouTubeSettings.setSponsorBlockEnabled(context, sponsorOn)
                }
            )
            if (sponsorOn) {
                SettingsToggleRow(
                    title = stringResource(R.string.onetube_settings_ask_before_skipping),
                    subtitle = stringResource(R.string.onetube_settings_shows_a_card_when_a_marked_part_starts),
                    checked = sponsorAsk,
                    onToggle = {
                        sponsorAsk = !sponsorAsk
                        YouTubeSettings.setSponsorAsk(context, sponsorAsk)
                    }
                )
                SettingsToggleRow(
                    title = stringResource(R.string.onetube_settings_show_a_notice_when_skipping),
                    subtitle = "A short message such as \"Skipped: Sponsor\"",
                    checked = sponsorNotice,
                    onToggle = {
                        sponsorNotice = !sponsorNotice
                        YouTubeSettings.setSponsorNotice(context, sponsorNotice)
                    }
                )
            }
            if (sponsorOn) {
                SettingsActionRow(
                    title = stringResource(R.string.onetube_settings_what_to_skip),
                    subtitle = stringResource(R.string.onetube_settings_pick_which_kinds_of_marked_segments_are_skipped),
                    value = "${YouTubeSettings.sponsorCategories.count { it.first in categories }} of ${YouTubeSettings.sponsorCategories.size}",
                    onClick = { pickingSkips = true }
                )
            }
        }

        SettingsGroupCard(title = stringResource(R.string.onetube_settings_header)) {
            SettingsToggleRow(
                title = stringResource(R.string.youtube_settings_continue_watching_on_home),
                subtitle = stringResource(R.string.youtube_settings_continue_watching_on_home_desc),
                checked = continueWatchingHome,
                onToggle = {
                    continueWatchingHome = !continueWatchingHome
                    YouTubeSettings.setContinueWatchingOnHome(context, continueWatchingHome)
                }
            )
            SettingsActionRow(
                title = stringResource(R.string.nutube_card_size),
                subtitle = stringResource(R.string.nutube_card_size_desc),
                value = cardSizeChoices().first { it.value == cardSize }.title,
                onClick = { pickingCardSize = true }
            )
        }

        SettingsGroupCard(
            title = stringResource(R.string.onetube_settings_tabs),
            subtitle = stringResource(R.string.onetube_settings_choose_which_tabs_show_along_the_top_of)
        ) {
            SettingsToggleRow(
                title = stringResource(R.string.onetube_settings_open_on_the_last_tab_used),
                subtitle = stringResource(R.string.onetube_settings_off_the_page_always_opens_on_the_first),
                checked = rememberTab,
                onToggle = {
                    rememberTab = !rememberTab
                    YouTubeSettings.setRememberLastTab(context, rememberTab)
                }
            )
            SettingsActionRow(
                title = stringResource(R.string.onetube_settings_change_the_order),
                subtitle = stringResource(R.string.onetube_settings_pick_a_tab_then_move_it_up_or),
                onClick = { reordering = true }
            )
            if (reordering) {
                // A Nuvio dialog over the page, not rows in the middle of the scrolling settings.
                TabOrderEditor(
                    order = tabOrder,
                    hidden = hiddenTabs,
                    onChange = {
                        tabOrder = it
                        YouTubeSettings.setTabOrder(context, it)
                    },
                    onDone = { reordering = false }
                )
            }
            SettingsActionRow(
                title = stringResource(R.string.onetube_settings_shown_tabs),
                subtitle = stringResource(R.string.onetube_settings_pick_which_tabs_show_along_the_top),
                value = "${tabOrder.count { it.name !in hiddenTabs }} of ${tabOrder.size}",
                onClick = { pickingTabs = true }
            )
        }

        SettingsGroupCard(
            title = stringResource(R.string.onetube_settings_feeds),
            subtitle = stringResource(R.string.onetube_settings_leave_things_out_of_the_onetube_page_history)
        ) {
            SettingsToggleRow(
                title = stringResource(R.string.onetube_settings_hide_shorts),
                subtitle = stringResource(R.string.onetube_settings_short_vertical_videos),
                checked = hideShorts,
                onToggle = {
                    hideShorts = !hideShorts
                    YouTubeSettings.setHideShorts(context, hideShorts)
                }
            )
            SettingsToggleRow(
                title = stringResource(R.string.onetube_settings_hide_watched_videos),
                subtitle = stringResource(R.string.onetube_settings_videos_you_ve_mostly_watched_on_this_device),
                checked = hideWatched,
                onToggle = {
                    hideWatched = !hideWatched
                    YouTubeSettings.setHideWatched(context, hideWatched)
                }
            )
            SettingsToggleRow(
                title = stringResource(R.string.onetube_settings_hide_upcoming_videos),
                subtitle = stringResource(R.string.onetube_settings_premieres_and_streams_that_haven_t_started_which),
                checked = hideUpcoming,
                onToggle = {
                    hideUpcoming = !hideUpcoming
                    YouTubeSettings.setHideUpcoming(context, hideUpcoming)
                }
            )
        }

        SettingsGroupCard(
            title = stringResource(R.string.onetube_settings_hidden_words_and_channels),
            subtitle = stringResource(R.string.onetube_settings_videos_with_these_words_in_the_title_or)
        ) {
            // The keyboard only opens once you choose to type, not when you scroll past the field.
            if (!addingWord) {
                SettingsActionRow(
                    title = stringResource(R.string.onetube_settings_add_a_word_or_phrase),
                    subtitle = stringResource(R.string.onetube_settings_press_ok_to_type_one),
                    onClick = { addingWord = true }
                )
            } else {
                val wordFocus = remember { FocusRequester() }
                val keyboard = LocalSoftwareKeyboardController.current
                LaunchedEffect(Unit) {
                    runCatching { wordFocus.requestFocus() }
                    keyboard?.show()
                }
                // Back puts the box away without adding anything.
                BackHandler {
                    newWord = ""
                    addingWord = false
                }
                OutlinedTextField(
                    value = newWord,
                    onValueChange = { newWord = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.onetube_settings_type_a_word_or_phrase_then_press_done)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        YouTubeSettings.addHiddenKeyword(context, newWord)
                        hiddenWords = YouTubeSettings.hiddenKeywords(context)
                        newWord = ""
                        addingWord = false
                        keyboard?.hide()
                    }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = Color.White,
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = Color.Gray,
                        focusedLabelColor = Color.White,
                        unfocusedLabelColor = Color.Gray
                    ),
                    modifier = Modifier.fillMaxWidth().padding(vertical = NuvioTheme.spacing.xs).focusRequester(wordFocus)
                )
            }
            hiddenWords.forEach { word ->
                SettingsActionRow(
                    title = word,
                    subtitle = stringResource(R.string.onetube_settings_press_ok_to_stop_hiding_this_word),
                    onClick = {
                        YouTubeSettings.removeHiddenKeyword(context, word)
                        hiddenWords = YouTubeSettings.hiddenKeywords(context)
                    }
                )
            }
            hiddenChannels.forEach { (id, name) ->
                SettingsActionRow(
                    title = name,
                    subtitle = stringResource(R.string.onetube_settings_hidden_channel_press_ok_to_show_it_again),
                    onClick = {
                        YouTubeSettings.unhideChannel(context, id)
                        hiddenChannels = YouTubeSettings.hiddenChannels(context)
                    }
                )
            }
            if (hiddenWords.isEmpty() && hiddenChannels.isEmpty()) {
                Text(
                    text = stringResource(R.string.onetube_settings_nothing_hidden_yet_hide_a_channel_from_the),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextSecondary,
                    modifier = Modifier.padding(vertical = NuvioTheme.spacing.sm)
                )
            }
        }

        SettingsGroupCard(
            title = stringResource(R.string.onetube_settings_dearrow),
            subtitle = stringResource(R.string.onetube_settings_community_written_titles_and_thumbnails_in_place_of)
        ) {
            SettingsToggleRow(
                title = stringResource(R.string.onetube_settings_better_titles),
                subtitle = stringResource(R.string.onetube_settings_plain_titles_where_the_community_has_written_one),
                checked = deTitles,
                onToggle = {
                    deTitles = !deTitles
                    YouTubeSettings.setDeArrowTitles(context, deTitles)
                }
            )
            SettingsToggleRow(
                title = stringResource(R.string.onetube_settings_better_thumbnails),
                subtitle = stringResource(R.string.onetube_settings_thumbnails_picked_from_the_video_itself),
                checked = deThumbs,
                onToggle = {
                    deThumbs = !deThumbs
                    YouTubeSettings.setDeArrowThumbnails(context, deThumbs)
                }
            )
        }
    }

    if (pickingTabs) {
        SettingsMultiChoiceDialog(
            title = stringResource(R.string.onetube_settings_shown_tabs),
            subtitle = stringResource(R.string.onetube_settings_at_least_one_tab_has_to_stay_on),
            options = tabOrder.map { tab ->
                SettingsPickerOption(tab, stringResource(tab.titleRes), description = if (tab.needsSignIn) "Needs a signed-in account" else null)
            },
            selectedValues = tabOrder.filter { it.name !in hiddenTabs },
            onValuesSelected = { shown ->
                if (shown.isNotEmpty()) {
                    tabOrder.forEach { YouTubeSettings.setTabVisible(context, it, it in shown) }
                    hiddenTabs = YouTubeSettings.hiddenTabs(context)
                }
                pickingTabs = false
            },
            onDismiss = { pickingTabs = false }
        )
    }

    if (pickingSkips) {
        SettingsMultiChoiceDialog(
            title = stringResource(R.string.onetube_settings_what_to_skip),
            options = YouTubeSettings.sponsorCategories.map { (key, label) -> SettingsPickerOption(key, label) },
            selectedValues = YouTubeSettings.sponsorCategories.map { it.first }.filter { it in categories },
            onValuesSelected = { keys ->
                YouTubeSettings.sponsorCategories.forEach { (key, _) -> YouTubeSettings.setSponsorCategory(context, key, key in keys) }
                categories = YouTubeSettings.sponsorCategoriesOn(context)
                pickingSkips = false
            },
            onDismiss = { pickingSkips = false }
        )
    }

    if (pickingCardSize) {
        SettingsSingleChoiceDialog(
            title = stringResource(R.string.nutube_card_size),
            subtitle = stringResource(R.string.nutube_card_size_desc),
            options = cardSizeChoices(),
            selectedValue = cardSize,
            onOptionSelected = { width ->
                cardSize = width
                YouTubeSettings.setCardSizeDp(context, width)
                pickingCardSize = false
            },
            onDismiss = { pickingCardSize = false }
        )
    }

    if (showContentRegion) {
        SettingsSingleChoiceDialog(
            title = stringResource(R.string.onetube_settings_content_region),
            subtitle = stringResource(R.string.onetube_settings_which_country_s_videos_appear_in_news_and),
            options = contentRegionChoices(),
            selectedValue = contentRegion,
            onOptionSelected = { region ->
                contentRegion = region
                YouTubeSettings.setContentRegion(context, region)
                YouTubeContentRegion.apply(context)
                showContentRegion = false
            },
            onDismiss = { showContentRegion = false }
        )
    }
}

/** Nuvio's six poster widths (Settings > Layout), plus "Same as Home" to follow the Continue Watching row. */
@Composable
private fun cardSizeChoices(): List<SettingsPickerOption<Int>> = listOf(
    SettingsPickerOption(0, stringResource(R.string.nutube_card_size_home)),
    SettingsPickerOption(104, stringResource(R.string.layout_preset_compact)),
    SettingsPickerOption(112, stringResource(R.string.layout_preset_dense)),
    SettingsPickerOption(120, stringResource(R.string.layout_preset_standard)),
    SettingsPickerOption(126, stringResource(R.string.layout_preset_balanced)),
    SettingsPickerOption(134, stringResource(R.string.layout_preset_comfort)),
    SettingsPickerOption(140, stringResource(R.string.layout_preset_large))
)

private fun contentRegionChoices(): List<SettingsPickerOption<String>> =
    (listOf(SettingsPickerOption("", "Automatic (device)")) +
        Locale.getISOCountries()
            .map { code ->
                SettingsPickerOption(code, runCatching {
                    Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.getDefault())
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: code)
            })
        .sortedBy { it.title }

private fun contentRegionLabel(region: String): String =
    if (region.isBlank()) "Automatic"
    else runCatching {
        Locale.Builder().setRegion(region).build().getDisplayCountry(Locale.getDefault())
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: region
