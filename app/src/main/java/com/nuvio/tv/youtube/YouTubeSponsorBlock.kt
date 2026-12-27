package com.nuvio.tv.youtube

import com.nuvio.tv.ui.theme.NuvioTheme
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.mobile.mobileTap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import com.nuvio.tv.ui.components.SkinPanelKind
import com.nuvio.tv.ui.components.skinPanel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

/**
 * Skips the parts of a YouTube video that SponsorBlock's community has marked (sponsors, intros and
 * so on). One per playback: it fetches the video's segments once, then [onPosition] is told where
 * playback is and either jumps past a segment you've chosen to skip, or, if you'd rather be asked,
 * puts up a card ([SponsorBlockUi]) that skips when you press OK.
 */
class SponsorBlockSession(context: Context, private val videoId: String) {
    private companion object {
        const val TAG = "SponsorBlock"
        /** Don't jump for a sliver at the very end of a segment. */
        const val MIN_REMAINING_MS = 400L
        /** How long the Highlight is offered after a video starts. */
        const val HIGHLIGHT_OFFER_MS = 15_000L
        /** A Highlight this close to where you are isn't worth a jump. */
        const val HIGHLIGHT_MIN_MS = 5_000L
        val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "yt-sponsorblock").apply { isDaemon = true } }
    }

    private val app = context.applicationContext
    private val enabled = YouTubeSettings.sponsorBlockEnabled(app)

    @Volatile private var segments: List<SponsorSegment> = emptyList()
    /** Where the video's Highlight is, if it has one and you want it offered. */
    @Volatile private var highlightMs: Long? = null
    private val skipped = HashSet<Long>()
    private val askFor = NuTubeSponsorChoices.askCategories(app)
    /** The Highlight is offered for the first few seconds you watch, then left alone. */
    private var highlightOfferUntilMs = -1L
    private var highlightDone = false

    init {
        SponsorBlockUi.clear()
        if (enabled) {
            val categories = YouTubeSettings.sponsorCategoriesOn(app).toMutableSet()
            if (NuTubeSponsorChoices.offerHighlight(app)) categories += NuTubeSponsorChoices.HIGHLIGHT
            if (categories.isNotEmpty()) {
                worker.execute {
                    runCatching {
                        GlobalPreferences.instance(app)
                        val found = YouTubeServiceManager.instance().mediaItemService
                            .getSponsorSegments(videoId, categories).orEmpty()
                            .filter { it.action == null || it.action == SponsorSegment.ACTION_SKIP || it.action == "poi" }
                            .sortedBy { it.startMs }
                        // A Highlight is one point in the video (SponsorBlock sends it as a segment that starts where it ends).
                        val (points, parts) = found.partition { it.category == NuTubeSponsorChoices.HIGHLIGHT }
                        segments = parts
                        highlightMs = points.firstOrNull()?.startMs?.takeIf { it > HIGHLIGHT_MIN_MS }
                        Log.i(TAG, "$videoId: ${parts.size} segment(s), highlight=${highlightMs}")
                    }.onFailure { Log.w(TAG, "couldn't load segments for $videoId", it) }
                }
            }
        }
    }

    /**
     * Called as playback moves. If [positionMs] is inside a segment you've chosen to skip, [seek] jumps to its
     * end, or, for a kind you've chosen to be asked about, a card is shown until you press OK or the segment passes.
     * Each segment is skipped once, so rewinding into one to watch it isn't fought. In the first seconds of a video
     * with a Highlight, the card offers to jump to it instead.
     */
    fun onPosition(positionMs: Long, seek: (Long) -> Unit) {
        val hit = segments.firstOrNull {
            positionMs >= it.startMs && positionMs < it.endMs - MIN_REMAINING_MS && it.startMs !in skipped
        }
        if (hit != null && hit.category in askFor) {
            SponsorBlockUi.show(SponsorBlockUi.Prompt(labelOf(hit), highlight = false)) {
                skipped += hit.startMs
                SponsorBlockUi.clear()
                seek(hit.endMs)
            }
            return
        }
        if (hit != null) {
            SponsorBlockUi.clear()
            skipped += hit.startMs
            if (YouTubeSettings.sponsorNotice(app)) {
                val label = labelOf(hit)
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(app, app.getString(R.string.nutube_sb_skipped, label), Toast.LENGTH_SHORT).show()
                }
            }
            seek(hit.endMs)
            return
        }
        val highlight = highlightMs
        if (highlight != null && !highlightDone) {
            if (highlightOfferUntilMs < 0) highlightOfferUntilMs = positionMs + HIGHLIGHT_OFFER_MS
            if (positionMs < highlightOfferUntilMs && positionMs < highlight - HIGHLIGHT_MIN_MS) {
                SponsorBlockUi.show(SponsorBlockUi.Prompt(labelOf(NuTubeSponsorChoices.HIGHLIGHT), highlight = true)) {
                    highlightDone = true
                    SponsorBlockUi.clear()
                    seek(highlight)
                }
                return
            }
            highlightDone = true
        }
        SponsorBlockUi.clear()
    }

    private fun labelOf(segment: SponsorSegment) = labelOf(segment.category.orEmpty())
    private fun labelOf(category: String) = app.getString(NuTubeSponsorChoices.labelRes(category))
}

/** What the "ask me first" card is showing, and what pressing OK on it does. */
object SponsorBlockUi {
    /** What the card says: skip a [label] segment, or jump to the video's Highlight. */
    data class Prompt(val label: String, val highlight: Boolean)

    private val _label = MutableStateFlow<Prompt?>(null)
    val label: StateFlow<Prompt?> = _label.asStateFlow()

    @Volatile private var accept: (() -> Unit)? = null

    fun show(prompt: Prompt, onAccept: () -> Unit) {
        accept = onAccept
        if (_label.value != prompt) _label.value = prompt
    }

    fun clear() {
        if (accept == null && _label.value == null) return
        accept = null
        _label.value = null
    }

    val isShowing: Boolean get() = _label.value != null

    /** Skips the segment on screen. Returns whether there was one. */
    fun accept(): Boolean {
        val action = accept ?: return false
        action()
        return true
    }
}

/** The card that asks whether to skip a marked segment; OK on the remote says yes. */
@Composable
fun BoxScope.SponsorSkipCard() {
    val label by SponsorBlockUi.label.collectAsState()
    val prompt = label ?: return
    Column(
        Modifier
            .align(Alignment.BottomStart)
            .padding(start = 32.dp, bottom = 110.dp)
            .skinPanel(RoundedCornerShape(NuvioTheme.radii.md), border = null, kind = SkinPanelKind.OVER_VIDEO)
            .mobileTap(onClick = { SponsorBlockUi.accept() })
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(if (prompt.highlight) stringResource(R.string.nutube_sb_jump_prompt) else stringResource(R.string.nutube_skip_prompt, prompt.label), color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextPrimary, style = androidx.tv.material3.MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        if (com.nuvio.tv.mobile.keyHintsShown) Text(stringResource(R.string.nutube_press_ok), color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextSecondary, style = androidx.tv.material3.MaterialTheme.typography.labelMedium)
    }
}
