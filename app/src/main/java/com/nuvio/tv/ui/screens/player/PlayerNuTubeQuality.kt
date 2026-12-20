package com.nuvio.tv.ui.screens.player

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import kotlin.math.roundToInt

/** One choice in nuTube's quality menu: a picture height and frame rate ("1080p60"). */
internal data class NuTubeQuality(val height: Int, val fps: Int) {
    val label: String get() = if (fps > 30) "${height}p$fps" else "${height}p"
}

/**
 * nuTube's video quality, as SmartTube offers it: Auto, or a fixed height that is kept for every video until changed.
 * The choice is stored per device; [NuTubeQualityHook] applies it to each new video.
 */
internal object NuTubeQualityChoice {
    private const val PREFS = "nutube_quality"
    private const val HEIGHT = "height"

    /** The chosen height, or 0 for Auto. */
    fun height(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(HEIGHT, 0)

    fun save(context: Context, height: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(HEIGHT, height).apply()
    }

    /** The qualities the current video offers, best first. */
    fun available(player: Player): List<NuTubeQuality> =
        player.currentTracks.groups.asSequence()
            .filter { it.type == C.TRACK_TYPE_VIDEO }
            .flatMap { group -> (0 until group.length).asSequence().filter { group.isTrackSupported(it) }.map { group.getTrackFormat(it) } }
            .filter { it.height > 0 }
            .map { NuTubeQuality(it.height, if (it.frameRate > 0f) it.frameRate.roundToInt() else 30) }
            .distinct()
            .sortedWith(compareByDescending<NuTubeQuality> { it.height }.thenByDescending { it.fps })
            .toList()

    /** The quality playing now, or null before the first video track is chosen. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun current(player: ExoPlayer): NuTubeQuality? =
        player.videoFormat?.takeIf { it.height > 0 }
            ?.let { NuTubeQuality(it.height, if (it.frameRate > 0f) it.frameRate.roundToInt() else 30) }

    /**
     * Plays [quality], or lets the player choose (Auto) when null. A fixed height that the video doesn't have takes
     * the nearest one below it (or the lowest), and prefers the format already playing (VP9, AV1 or H.264).
     */
    fun apply(player: Player, quality: NuTubeQuality?) {
        val params = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (quality != null) {
            val candidates = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
                .sortedByDescending { it.isSelected }
                .flatMap { group -> (0 until group.length).filter { group.isTrackSupported(it) }.map { group to it } }
            fun fpsOf(pair: Pair<Tracks.Group, Int>) = pair.first.getTrackFormat(pair.second).frameRate.roundToInt()
            fun heightOf(pair: Pair<Tracks.Group, Int>) = pair.first.getTrackFormat(pair.second).height
            val pick = candidates.firstOrNull { heightOf(it) == quality.height && (quality.fps <= 30 || fpsOf(it) == quality.fps) }
                ?: candidates.firstOrNull { heightOf(it) == quality.height }
                ?: candidates.filter { heightOf(it) in 1 until quality.height }.maxByOrNull { heightOf(it) }
                ?: candidates.filter { heightOf(it) > 0 }.minByOrNull { heightOf(it) }
            pick?.let { (group, index) -> params.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index)) }
        }
        player.trackSelectionParameters = params.build()
    }
}

/** Applies the stored quality to each nuTube video once its tracks are known. */
@Composable
private fun NuTubeQualityHook(player: ExoPlayer?) {
    val context = LocalContext.current
    DisposableEffect(player) {
        if (player == null) return@DisposableEffect onDispose { }
        var appliedFor: Any? = null
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                val height = NuTubeQualityChoice.height(context)
                val key = player.currentMediaItem?.mediaId to player.currentMediaItemIndex
                if (height <= 0 || appliedFor == key || tracks.groups.none { it.type == C.TRACK_TYPE_VIDEO }) return
                appliedFor = key
                NuTubeQualityChoice.apply(player, NuTubeQuality(height, 30))
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
}

/** nuTube's quality in the player: applies the stored choice to each video, and shows the menu while [show]. */
@Composable
internal fun NuTubeQualityHost(player: ExoPlayer?, show: Boolean, onDismiss: () -> Unit) {
    NuTubeQualityHook(player)
    if (show) {
        if (player != null) NuTubeQualityDialog(player, onDismiss) else onDismiss()
    }
}

/** nuTube's quality menu: Auto, then each quality the video offers. */
@Composable
private fun NuTubeQualityDialog(player: ExoPlayer, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val chosen = NuTubeQualityChoice.height(context)
    val playing = NuTubeQualityChoice.current(player)
    NuvioMenuDialog(
        title = stringResource(R.string.onetube_quality),
        subtitle = stringResource(R.string.onetube_quality_subtitle),
        onDismiss = onDismiss,
        suppressFirstKeyUp = false
    ) {
        NuvioMenuRow(
            stringResource(R.string.onetube_quality_auto),
            onClick = {
                NuTubeQualityChoice.save(context, 0)
                NuTubeQualityChoice.apply(player, null)
                onDismiss()
            },
            value = if (chosen <= 0) playing?.label?.let { "✓ $it" } ?: "✓" else null
        )
        NuTubeQualityChoice.available(player).forEach { quality ->
            NuvioMenuRow(
                quality.label,
                onClick = {
                    NuTubeQualityChoice.save(context, quality.height)
                    NuTubeQualityChoice.apply(player, quality)
                    onDismiss()
                },
                value = if (chosen > 0 && playing == quality) "✓" else null
            )
        }
    }
}
