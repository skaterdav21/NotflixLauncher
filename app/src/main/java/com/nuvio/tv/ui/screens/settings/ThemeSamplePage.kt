// theme-check: off: a page for us, in test builds only; its words are never translated
package com.nuvio.tv.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.NUVIO_TAB_LIFT_ROOM
import com.nuvio.tv.ui.components.NUVIO_ROUND_ICON
import com.nuvio.tv.ui.components.NuvioActionButton
import com.nuvio.tv.ui.components.NuvioButtonLook
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.NuvioGroupHeading
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.components.NuvioMessage
import com.nuvio.tv.ui.components.NuvioOverlayButton
import com.nuvio.tv.ui.components.NuvioPageTop
import com.nuvio.tv.ui.components.NuvioRoundButton
import com.nuvio.tv.ui.components.NuvioSectionHeading
import com.nuvio.tv.ui.components.NuvioSubTab
import com.nuvio.tv.ui.components.NuvioSwitch
import com.nuvio.tv.ui.components.NuvioTab
import com.nuvio.tv.ui.components.NuvioTile
import com.nuvio.tv.ui.components.nuvioFieldLook
import com.nuvio.tv.ui.components.nuvioRowLook
import com.nuvio.tv.ui.components.nuvioTileLook
import com.nuvio.tv.ui.components.pageBackground
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.theme.NuvioComponents
import com.nuvio.tv.ui.theme.NuvioSkins
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.SkinPreview
import com.nuvio.tv.ui.theme.SkinSpec

/**
 * Every shared part in every theme, at rest and highlighted (docs/THEMES.md): Settings › Debug, in test builds. A theme
 * is looked at here first; nothing chosen here changes the app's own theme.
 */
@Composable
internal fun ThemeSamplePage(
    onBack: () -> Unit,
    start: AppSkin = NuvioTheme.skin.id,
    /** A theme's values that are not in the app yet (a trial). */
    spec: (AppSkin) -> SkinSpec = NuvioSkins::spec
) {
    var id by rememberSaveable { mutableStateOf(start) }
    BackHandler(onBack = onBack)
    SkinPreview(id, spec(id)) {
        LazyColumn(
            Modifier.fillMaxSize().pageBackground(),
            contentPadding = PaddingValues(NuvioTheme.spacing.xl),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
        ) {
            item(key = "top") {
                NuvioPageTop(
                    "Theme samples", subtitle = "The parts every page is made of",
                    leading = { NuvioTab("Back", false, onBack) },
                    actions = { AppSkin.entries.forEach { NuvioTab(it.name.lowercase().replaceFirstChar(Char::uppercase), it == id, { id = it }) } }
                )
            }
            controls()
            tiles()
            rows()
            rest()
        }
    }
}

@Composable
private fun Strip(content: @Composable RowScope.() -> Unit) = Row(
    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = NUVIO_TAB_LIFT_ROOM, vertical = NuvioTheme.spacing.sm),
    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
    verticalAlignment = Alignment.CenterVertically,
    content = content
)

private fun LazyListScope.controls() {
    item(key = "tabs") {
        Column {
            NuvioSectionHeading("Tabs")
            Strip {
                NuvioTab("Saved", true, {})
                NuvioTab("Cloud", false, {})
                NuvioTab("A tab with a long name", false, {})
            }
            Strip {
                NuvioSubTab("Upcoming", true, {})
                NuvioSubTab("Recently aired", false, {})
            }
        }
    }
    item(key = "buttons") {
        Column {
            NuvioSectionHeading("Buttons")
            Strip {
                NuvioActionButton("Play", {}, icon = Icons.Default.PlayArrow)
                NuvioActionButton("On", {}, selected = true)
                NuvioActionButton("Save", {}, primary = true)
                NuvioActionButton("Off", {}, enabled = false)
                NuvioRoundButton(Icons.Default.Settings, "Settings", {})
                NuvioRoundButton(Icons.Default.Settings, "Settings on", {}, selected = true)
            }
            NuvioGroupHeading("Over artwork")
            Strip {
                NuvioOverlayButton({}) { Icon(Icons.Default.Settings, "Over artwork", Modifier.size(NUVIO_ROUND_ICON)) }
                NuvioOverlayButton({}, bold = true) { Icon(Icons.Default.PlayArrow, "Over artwork, bold", Modifier.size(NUVIO_ROUND_ICON)) }
            }
            NuvioGroupHeading("Drawn only: at rest, highlighted, chosen")
            Strip {
                NuvioButtonLook("Guide", false)
                NuvioButtonLook("Guide", true)
                NuvioButtonLook("Guide", false, selected = true)
            }
        }
    }
}

private fun LazyListScope.tiles() = item(key = "tiles") {
    val poster = NuvioComponents.tokens.posterCard
    Column {
        NuvioSectionHeading("Tiles", subtitle = "The last one is drawn highlighted")
        Strip {
            repeat(2) { n -> NuvioTile({}, Modifier.size(poster.width, poster.height)) { Words("Poster ${n + 1}") } }
            NuvioTile({}, Modifier.size(poster.height, poster.width)) { Words("Wide") }
            Box(
                Modifier.size(poster.height, poster.width)
                    .nuvioTileLook(true, RoundedCornerShape(poster.cornerRadius), NuvioTheme.colors.BackgroundCard)
            ) { Words("Highlighted") }
        }
    }
}

@Composable
private fun Words(text: String) =
    Text(text, Modifier.padding(NuvioTheme.spacing.md), color = NuvioTheme.colors.TextPrimary, style = MaterialTheme.typography.bodyMedium)

private fun LazyListScope.rows() = item(key = "rows") {
    Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
        NuvioSectionHeading("Rows")
        SampleRow("At rest", focused = false, on = false)
        SampleRow("Highlighted", focused = true, on = true)
        SampleRow("Chosen", focused = false, on = true, chosen = true)
        NuvioGroupHeading("Text boxes")
        for (focused in listOf(false, true)) Box(Modifier.fillMaxWidth().nuvioFieldLook(focused).padding(NuvioTheme.spacing.md)) {
            Text(if (focused) "Typing here" else "Search", color = NuvioTheme.colors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SampleRow(text: String, focused: Boolean, on: Boolean, chosen: Boolean = false) = Row(
    Modifier.fillMaxWidth()
        .then(if (chosen) Modifier.nuvioRowLook(focused, rest = NuvioTheme.colors.BackgroundCard) else Modifier.nuvioRowLook(focused))
        .padding(NuvioTheme.spacing.md),
    verticalAlignment = Alignment.CenterVertically
) {
    Column(Modifier.weight(1f)) {
        Text(text, color = NuvioTheme.colors.TextPrimary, style = MaterialTheme.typography.bodyLarge)
        Text("Second line", color = NuvioTheme.colors.TextSecondary, style = MaterialTheme.typography.bodySmall)
        Text("Third line", color = NuvioTheme.colors.TextTertiary, style = MaterialTheme.typography.bodySmall)
    }
    NuvioSwitch(on)
}

private fun LazyListScope.rest() {
    item(key = "windows") {
        var open by remember { mutableStateOf<String?>(null) }
        Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
            NuvioSectionHeading("Panels, menus and dialogs")
            Box(Modifier.fillMaxWidth().skinPanel(RoundedCornerShape(NuvioTheme.radii.xl)).padding(NuvioTheme.spacing.xl)) { Words("A panel") }
            Strip {
                NuvioActionButton("Open a menu", { open = "menu" })
                NuvioActionButton("Open a dialog", { open = "dialog" })
            }
        }
        when (open) {
            "menu" -> NuvioMenuDialog("A menu", { open = null }, subtitle = "What it is about", suppressFirstKeyUp = false) {
                NuvioMenuRow("Watch now", { open = null })
                NuvioMenuRow("Sort by", { open = null }, value = "Name")
                NuvioMenuRow("Hide", { open = null }, description = "One short line under it")
            }
            "dialog" -> NuvioDialog({ open = null }, "A dialog", subtitle = "It asks one thing.", suppressFirstKeyUp = false) {
                Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                    NuvioActionButton("Yes", { open = null }, primary = true)
                    NuvioActionButton("No", { open = null })
                }
            }
        }
    }
    item(key = "nothing") {
        Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
            NuvioSectionHeading("Empty and loading")
            NuvioMessage("Nothing here yet", "What to do about it.", Modifier.fillMaxWidth(), action = "Retry")
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LoadingIndicator(size = 32.dp) }
        }
    }
}
