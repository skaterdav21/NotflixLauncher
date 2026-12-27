package com.nuvio.tv.livetv.home

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsCatalog

/**
 * What a Sports home row shows ([HomeLiveRow.source]): "" every sport, "sport:<SPORT>", "league:<league id>",
 * or several of those at once (issue #108): "mix:" then the picks, comma-separated
 * ("mix:league:soccer/ger.1,league:soccer/uefa.champions,sport:BASKETBALL").
 */
internal object SportsRowSource {
    private const val MIX = "mix:"
    private const val SPORT = "sport:"
    private const val LEAGUE = "league:"

    /** The single picks a row is made of: none for every sport. */
    fun parts(source: String): List<String> = when {
        source.isBlank() -> emptyList()
        source.startsWith(MIX) -> source.removePrefix(MIX).split(',').filter { it.isNotBlank() }
        else -> listOf(source)
    }

    /** One pick stays a plain "sport:" or "league:" row; none is every sport. */
    fun of(picks: List<String>): String = when (picks.size) {
        0 -> ""
        1 -> picks.single()
        else -> MIX + picks.joinToString(",")
    }

    fun isMix(source: String) = source.startsWith(MIX)

    /** Whether a game of [leagueId] belongs in the row. */
    fun matches(source: String, leagueId: String): Boolean {
        val picks = parts(source)
        if (picks.isEmpty()) return true
        val sport by lazy { SportsCatalog.league(leagueId)?.sport?.name }
        return picks.any { p ->
            when {
                p.startsWith(LEAGUE) -> leagueId == p.removePrefix(LEAGUE)
                p.startsWith(SPORT) -> sport == p.removePrefix(SPORT)
                else -> false
            }
        }
    }

    /** One pick's own name: the league's or the sport's. */
    fun name(pick: String): String? = when {
        pick.startsWith(LEAGUE) -> SportsCatalog.league(pick.removePrefix(LEAGUE))?.name
        pick.startsWith(SPORT) -> Sport.entries.firstOrNull { it.name == pick.removePrefix(SPORT) }?.label
        else -> null
    }

    /** A mixed row's name: "Live Now: Bundesliga + 2 more". */
    fun mixTitle(ctx: Context, source: String): String {
        val names = parts(source).mapNotNull(::name)
        return when (names.size) {
            0 -> ctx.getString(R.string.home_rows_sports_title)
            1 -> ctx.getString(R.string.home_rows_sports_one_title, names.single())
            else -> ctx.getString(R.string.home_rows_sports_mix_title, names.first(), names.size - 1)
        }
    }
}

/** Tick any mix of sports and leagues for one row (Nuvio's tick-box list). Nothing ticked is every sport. */
@Composable
internal fun SportsRowMixDialog(
    choices: List<SportsRowChoice>,
    current: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val ordered = choices.filter { !it.isLeague } + choices.filter { it.isLeague }
    com.nuvio.tv.ui.screens.settings.SettingsMultiChoiceDialog(
        title = stringResource(R.string.home_rows_pick_sports_several),
        subtitle = stringResource(R.string.home_rows_pick_sports_several_hint),
        options = ordered.map { c -> com.nuvio.tv.ui.screens.settings.SettingsPickerOption(value = c.source, title = "${c.icon}  ${c.name}") },
        selectedValues = SportsRowSource.parts(current),
        onValuesSelected = { picked ->
            // In the list's order (sports, then leagues), so the row's name starts with the first one listed.
            onPick(SportsRowSource.of(ordered.map { it.source }.filter { it in picked }))
            onDismiss()
        },
        onDismiss = onDismiss
    )
}
