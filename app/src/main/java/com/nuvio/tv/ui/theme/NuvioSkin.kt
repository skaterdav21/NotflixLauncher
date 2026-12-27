// theme-check: off: the table of each theme's own colours
package com.nuvio.tv.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.domain.model.ThemeChoice

/*
 * Themes (docs/THEMES.md): everything that differs between Classic, Glass, Material and any later theme is in a
 * [NuvioSkin]. Screens never ask which theme is on: they read the tokens (NuvioTheme.colors) and draw with the shared
 * pieces in ui/components/, which read the skin.
 *
 * A theme is written as a [SkinSpec], plain values only, at the end of this file. [NuvioSkins.of] works it out for the
 * accent picked in Settings. A new theme is one more [SkinSpec], and an AppSkin.
 */

/** What a floating panel (dialog, menu, drawer, side menu) is made of; null in a [NuvioSkin] = the plain card. */
@Immutable
data class SkinPanel(
    /** Fill while nothing blurred is behind it: dark enough to read on anything. */
    val fill: Brush,
    /** Tint over the blurred copy of the page. */
    val fillOverFrost: Brush,
    /** Fill of a panel that stays on screen over a moving page (the side menu's pill), never blurred. */
    val fillResting: Brush,
    /** Fill of a panel that is part of a page (Settings' frame). */
    val fillInPage: Brush,
    /** The edge. */
    val rim: Brush,
    /** Light falling on the panel, over its fill; null: none. */
    val sheen: Brush? = null,
    /** Take one blurred copy of the page when the panel opens (never live; off in Performance Mode). */
    val frost: Boolean = false
)

/** Fill and ink of a highlighted entry whose text changes colour with it (menus, the side menu). */
@Immutable
data class SkinNavEntry(val fill: Color, val content: Color)

/** The redesigned Live TV pages' greys ([com.nuvio.tv.livetv.mui.Mui]). */
@Immutable
data class SkinPageColors(val card: Color, val raised: Color, val focus: Color, val line: Color, val track: Color)

/** Corners, rings, growth and inner room of the shared parts (ui/components/Nuvio*.kt). Left out: Nuvio's own, as in Classic. */
@Immutable
data class SkinParts(
    /** Buttons and tabs; [NuvioRadiusTokens.full]: round ends. */
    val controlCorner: Dp = NuvioRadii.tokens.full,
    /** Rows of a list. */
    val rowCorner: Dp = NuvioRadii.tokens.md,
    val fieldCorner: Dp = NuvioRadii.tokens.md,
    /** Buttons and cards over artwork (Home's top bar). */
    val overlayCorner: Dp = 10.dp,
    /** The small outlined marks beside a title (its age rating, "Ended"). */
    val badgeCorner: Dp = 6.dp,
    /** Dialogs and menus. */
    val dialogCorner: Dp = NuvioRadii.tokens.xl,
    /** The ring round a highlighted tile. */
    val tileRing: Dp = NuvioComponents.tokens.posterCard.focusedBorderWidth,
    /** How much a highlighted tile and a highlighted button grow, at most; 1: not at all. */
    val tileLift: Float = NuvioComponents.tokens.posterCard.focusedScale,
    val buttonLift: Float = 1.1f,
    /** The room between a dialog's or a menu's edge and what is in it. */
    val panelRoom: Dp = NuvioSpacing.tokens.xl,
    /** Between the rows of a menu. */
    val menuGap: Dp = NuvioSpacing.tokens.md
)

/** One theme, worked out for one colour theme. Everything left out is as in Classic. */
@Immutable
class NuvioSkin(
    val id: AppSkin,
    /** The colour theme as this theme draws it. */
    val palette: ThemeColorPalette,
    val border: Color = NuvioPrimitives.neutral750,
    /** Less important text; lighter where the surfaces are. */
    val textSecondary: Color = NuvioPrimitives.neutral400,
    val textTertiary: Color = NuvioPrimitives.neutral550,
    /** Rows and tiles set into a card; null: the page's background colour. */
    val inset: Color? = null,
    /** Settings rows have no fill of their own, and light up in the highlight colour. */
    val softRows: Boolean = false,
    val panel: SkinPanel? = null,
    /** How dark the page gets behind the quick access panel. */
    val drawerScrim: Float = 0.65f,
    /** Corners of the quick access panel. */
    val drawerCorner: Dp = NuvioRadii.tokens.xl,
    /** The highlighted entry of a menu, and the page you are on in the side menu. Null: Classic's colours. */
    val navFocus: SkinNavEntry? = null,
    val navSelected: SkinNavEntry? = null,
    /** The classic side menu floats over the page as one long pill, instead of standing beside it on a bar. */
    val sideMenuPill: Boolean = false,
    /** Icons of the closed side menu; null: Classic's grey. */
    val navIcon: Color? = null,
    /** Buttons over artwork (the top bar's). */
    val overlayButton: Color = Color.Black.copy(alpha = 0.35f),
    /** Their icons and text (the clock's too), the line round them, and a button set into one (Now Playing's controls). */
    val overlayInk: Color = Color.White,
    val overlayEdge: Color = Color.White.copy(alpha = 0.12f),
    val overlayRaised: Color = Color.White.copy(alpha = 0.08f),
    /** Light edge on tabs and small buttons; null: none. */
    val controlRim: Color? = null,
    /** The ring on a highlighted button or row, which also lights up in the highlight colour; null: the accent ring only. */
    val controlFocusRing: Color? = null,
    /** Null: the redesigned pages' own greys. */
    val pages: SkinPageColors? = null,
    /** A highlighted card or poster also glows in the ring's colour. */
    val glow: Boolean = false,
    /** The tab you are on is outlined, with its name in the accent colour, instead of filled. */
    val outlinedTabs: Boolean = false,
    /** Live TV and Sports light their page with what is highlighted: the show's blurred picture, the teams' colours. */
    val litPages: Boolean = false,
    /** Light in the page's background; null: one colour. */
    val pageLight: SkinPageLight? = null,
    /** The font of titles and headings; null: the one picked in Settings. */
    val headings: FontFamily? = null,
    val parts: SkinParts = SkinParts()
) {
    /** What a page is painted with. */
    fun page(background: Color): Brush = pageLight?.brush(background) ?: SolidColor(background)
}

/** A font a theme can put on its headings, by name: the ones in the app. */
enum class SkinFont(val family: FontFamily) { ROBOTO_FLEX(RobotoFlexFamily) }

/** The colours a theme puts in place of the colour theme's; null keeps its own. */
@Immutable
data class SkinPaletteSpec(
    val accent: SkinTone? = null,
    val accent2: SkinTone? = null,
    /** Text on the accent. */
    val onAccent: SkinTone? = null,
    /** [SkinTone.Ring] keeps the colour theme's gradient, lightened; any other is one colour. */
    val ring: SkinTone? = null,
    val highlight: SkinTone? = null,
    val background: SkinTone? = null,
    /** Panels, menus and dialogs. */
    val panel: SkinTone? = null,
    val card: SkinTone? = null,
    /** A card on a card. */
    val raised: SkinTone? = null,
    val field: SkinTone? = null,
    val playerOverlay: SkinTone? = null
)

/** [SkinPanel] as values. */
@Immutable
data class SkinPanelSpec(
    val fill: SkinPaint,
    val fillOverFrost: SkinPaint = fill,
    val fillResting: SkinPaint = fill,
    val fillInPage: SkinPaint = fill,
    val rim: SkinPaint = SkinPaint(SkinTone.Fixed(Color.Transparent)),
    val sheen: SkinPaint? = null,
    val frost: Boolean = false
)

@Immutable
data class SkinNavSpec(val fill: SkinTone, val content: SkinTone)

@Immutable
data class SkinPagesSpec(val card: SkinTone, val raised: SkinTone, val focus: SkinTone, val line: SkinTone, val track: SkinTone)

/** A theme as plain values. What each one does is said at the same name in [NuvioSkin]; left out: Classic's. */
@Immutable
data class SkinSpec(
    val palette: SkinPaletteSpec = SkinPaletteSpec(),
    val border: SkinTone = SkinTone.Fixed(NuvioPrimitives.neutral750),
    val textSecondary: SkinTone = SkinTone.Fixed(NuvioPrimitives.neutral400),
    val textTertiary: SkinTone = SkinTone.Fixed(NuvioPrimitives.neutral550),
    val inset: SkinTone? = null,
    val softRows: Boolean = false,
    val panel: SkinPanelSpec? = null,
    val drawerScrim: Float = 0.65f,
    val drawerCorner: Dp = NuvioRadii.tokens.xl,
    val navFocus: SkinNavSpec? = null,
    val navSelected: SkinNavSpec? = null,
    val sideMenuPill: Boolean = false,
    val navIcon: SkinTone? = null,
    val overlayButton: SkinTone = SkinTone.Fixed(Color.Black.copy(alpha = 0.35f)),
    val overlayInk: SkinTone = SkinTone.Fixed(Color.White),
    val overlayEdge: SkinTone = SkinTone.Fixed(Color.White.copy(alpha = 0.12f)),
    val overlayRaised: SkinTone = SkinTone.Fixed(Color.White.copy(alpha = 0.08f)),
    val controlRim: SkinTone? = null,
    val controlFocusRing: SkinTone? = null,
    val pages: SkinPagesSpec? = null,
    val glow: Boolean = false,
    val outlinedTabs: Boolean = false,
    val litPages: Boolean = false,
    val pageLight: SkinPageLight? = null,
    val headings: SkinFont? = null,
    val parts: SkinParts = SkinParts()
)

object NuvioSkins {
    /** Every theme's values. */
    fun spec(id: AppSkin): SkinSpec = when (id) {
        AppSkin.CLASSIC -> CLASSIC
        AppSkin.GLASS -> GLASS
        AppSkin.MATERIAL -> MATERIAL
    }

    fun of(id: AppSkin, palette: ThemeColorPalette): NuvioSkin = resolve(id, spec(id), palette)

    fun classic(palette: ThemeColorPalette) = of(AppSkin.CLASSIC, palette)

    fun of(choice: ThemeChoice, base: ThemeColorPalette): NuvioSkin = when (choice) {
        is MyTheme -> resolve(AppSkin.CLASSIC, choice.theme.spec, base, checked = true)
        else -> of(choice as? AppSkin ?: AppSkin.CLASSIC, base)
    }

    /** [spec] worked out for one colour theme. [checked]: someone else's theme, whose colours are moved until they can be read. */
    fun resolve(id: AppSkin, spec: SkinSpec, base: ThemeColorPalette, checked: Boolean = false): NuvioSkin {
        val mixer = SkinToneMixer(base)
        fun SkinTone.color() = mixer.color(this)
        val picked = if (spec.palette == SkinPaletteSpec()) base else palette(spec.palette, base, mixer)
        val palette = if (checked) picked.readable() else picked
        val on = if (checked) ReadableOn(palette) else null
        fun SkinPaint.brush() = mixer.brush(this) { on?.surface(it) ?: it }
        fun SkinNavSpec.entry(stands: Boolean) = SkinNavEntry(fill.color(), content.color()).let { on?.entry(it, stands) ?: it }
        val overlay = spec.overlayButton.color()
        return NuvioSkin(
            id = id,
            palette = palette,
            border = spec.border.color(),
            textSecondary = spec.textSecondary.color().let { on?.text(it) ?: it },
            textTertiary = spec.textTertiary.color().let { on?.quietText(it) ?: it },
            inset = spec.inset?.color()?.let { on?.surface(it) ?: it },
            softRows = spec.softRows,
            panel = spec.panel?.run {
                SkinPanel(fill.brush(), fillOverFrost.brush(), fillResting.brush(), fillInPage.brush(), mixer.brush(rim), sheen?.let { mixer.brush(it) }, frost)
            },
            drawerScrim = spec.drawerScrim,
            drawerCorner = spec.drawerCorner,
            navFocus = spec.navFocus?.entry(stands = true),
            navSelected = spec.navSelected?.entry(stands = false),
            sideMenuPill = spec.sideMenuPill,
            navIcon = spec.navIcon?.color(),
            overlayButton = overlay,
            overlayInk = spec.overlayInk.color().let { on?.ink(it, overlay) ?: it },
            overlayEdge = spec.overlayEdge.color(),
            overlayRaised = spec.overlayRaised.color(),
            controlRim = spec.controlRim?.color(),
            controlFocusRing = spec.controlFocusRing?.color()?.let { on?.ring(it) ?: it },
            pages = spec.pages?.run {
                fun SkinTone.surface() = color().let { on?.surface(it) ?: it }
                SkinPageColors(card.surface(), raised.surface(), focus.surface(), line.color(), track.color())
            },
            glow = spec.glow,
            outlinedTabs = spec.outlinedTabs,
            litPages = spec.litPages,
            pageLight = spec.pageLight?.let { light -> on?.let { light.copy(light = it.surface(light.light)) } ?: light },
            headings = spec.headings?.family,
            parts = spec.parts
        )
    }

    private fun palette(spec: SkinPaletteSpec, base: ThemeColorPalette, mixer: SkinToneMixer): ThemeColorPalette {
        fun SkinTone?.or(own: Color) = if (this == null) own else mixer.color(this)
        val accent = spec.accent.or(base.secondary)
        val ring = spec.ring.or(base.focusRing)
        return base.copy(
            secondary = accent,
            secondaryVariant = spec.accent2.or(base.secondaryVariant),
            onSecondary = spec.onAccent.or(base.onSecondary),
            onSecondaryVariant = spec.onAccent.or(base.onSecondaryVariant),
            accentGradient = if (spec.accent == null) base.accentGradient else listOf(accent),
            focusRing = ring,
            focusRingGradient = when (spec.ring) {
                null -> base.focusRingGradient
                SkinTone.Ring -> base.focusRingGradient.map { it.readable() }
                else -> listOf(ring)
            },
            focusBackground = spec.highlight.or(base.focusBackground),
            background = spec.background.or(base.background),
            backgroundElevated = spec.panel.or(base.backgroundElevated),
            backgroundCard = spec.card.or(base.backgroundCard),
            surface = spec.panel.or(base.surface),
            surfaceVariant = spec.raised.or(base.surfaceVariant),
            panel = spec.panel.or(base.panel),
            field = spec.field.or(base.field),
            menu = spec.panel.or(base.menu),
            modal = spec.panel.or(base.modal),
            playerOverlay = spec.playerOverlay.or(base.playerOverlay)
        )
    }
}

// ------------------------------------------------------------------ the themes

private fun fixed(argb: Long) = SkinTone.Fixed(Color(argb))
private fun white(alpha: Float) = SkinTone.Fixed(Color.White.copy(alpha = alpha))
private fun fade(top: Long, bottom: Long) = SkinPaint(fixed(top), fixed(bottom))

private val CLASSIC = SkinSpec()

/**
 * Dark, clear glass, after Apple TV: a nearly black page with light in its corners, panels that show it blurred, a
 * soft white edge. The highlight is a white pill in lists and menus, and the accent's ring and glow on cards.
 */
private val GLASS = run {
    val panel = fixed(0xEB121316)
    val card = white(0.09f)
    val raised = white(0.14f)
    val line = white(0.14f)
    val highlight = SkinTone.Clear(SkinTone.Mix(fixed(0xFFB4BCCB), SkinTone.Accent, 0.6f), 0.32f)
    SkinSpec(
        palette = SkinPaletteSpec(
            ring = SkinTone.Ring,
            highlight = highlight,
            panel = panel,
            card = card,
            raised = raised,
            field = fixed(0x66080A10),
            playerOverlay = fixed(0xA60A0C12)
        ),
        border = line,
        textSecondary = fixed(0xFFD6D7DB),
        textTertiary = fixed(0xFFB2B4BA),
        inset = white(0.07f),
        softRows = true,
        panel = SkinPanelSpec(
            fill = fade(0xE01E1F23, 0xED0E0F11),
            fillOverFrost = fade(0x8C17181B, 0xA60C0D0F),
            fillResting = fade(0xA61E1F23, 0xB3101113),
            fillInPage = fade(0x8C1A1B1E, 0x990E0F11),
            // Brightest at the top left, where the light falls, and again at the far corner.
            rim = SkinPaint(listOf(0f to fixed(0x99FFFFFF), 0.3f to fixed(0x40FFFFFF), 0.65f to fixed(0x29FFFFFF), 1f to fixed(0x66FFFFFF)), diagonal = true),
            sheen = SkinPaint(listOf(0f to fixed(0x29FFFFFF), 0.18f to fixed(0x0AFFFFFF), 0.35f to SkinTone.Fixed(Color.Transparent), 1f to fixed(0x0AFFFFFF)), diagonal = true),
            frost = true
        ),
        drawerScrim = 0.18f,
        drawerCorner = NuvioRadii.tokens.panel,
        navFocus = SkinNavSpec(fill = fixed(0xFAFFFFFF), content = fixed(0xFF101114)),
        navSelected = SkinNavSpec(fill = fixed(0x3DFFFFFF), content = SkinTone.Fixed(Color.White)),
        sideMenuPill = true,
        navIcon = fixed(0xE6FFFFFF),
        overlayButton = fixed(0x991A1B1E),
        controlRim = fixed(0x24FFFFFF),
        controlFocusRing = SkinTone.Ring,
        glow = true,
        outlinedTabs = true,
        litPages = true,
        pages = SkinPagesSpec(card = card, raised = raised, focus = highlight, line = line, track = fixed(0x66B4BCCB)),
        // Nearly black, a little lighter in two corners: the glass takes its colour from the artwork behind it.
        pageLight = SkinPageLight(Color(0xFF3A3C42), listOf(0f to 0.75f, 0.40f to 0.22f, 0.70f to 0.08f, 1f to 0.50f))
    )
}

/**
 * Material 3 Expressive, after m3-home (docs/THEMES.md): every colour is a tone of the accent's hue. Solid, with no
 * edges; the highlight is a filled shape in the light tone. The tones are M3Style.seed's, dark, from m3-home
 * (https://github.com/saranshma/m3-home, MIT, assets/licenses/m3_home_NOTICE.md).
 */
private val MATERIAL = run {
    val primary = SkinTone.Hue(.90f, .82f)
    val onPrimary = SkinTone.Hue(.60f, .20f)
    val primaryContainer = SkinTone.Hue(.42f, .32f)
    val surface = SkinTone.Hue(.14f, .06f)
    val surfaceContainer = SkinTone.Hue(.12f, .105f)
    val surfaceHigh = SkinTone.Hue(.10f, .15f)
    val surfaceHighest = SkinTone.Hue(.09f, .20f)
    val onSurfaceVariant = SkinTone.Hue(.10f, .78f)
    val outline = SkinTone.Hue(.06f, .58f)
    val line = SkinTone.Clear(outline, 0.35f)
    SkinSpec(
        palette = SkinPaletteSpec(
            accent = primary,
            accent2 = SkinTone.Hue(.90f, .80f, turn = 60f),
            onAccent = onPrimary,
            ring = primary,
            highlight = primaryContainer,
            background = surface,
            panel = surfaceContainer,
            card = surfaceHigh,
            raised = surfaceHighest,
            field = surfaceHigh,
            playerOverlay = SkinTone.Clear(surface, 0.85f)
        ),
        border = line,
        textSecondary = onSurfaceVariant,
        textTertiary = outline,
        inset = surfaceHigh,
        softRows = true,
        panel = SkinPanelSpec(fill = SkinPaint(surfaceContainer)),
        drawerScrim = 0.6f,
        drawerCorner = 28.dp,
        navFocus = SkinNavSpec(fill = primary, content = onPrimary),
        navSelected = SkinNavSpec(fill = SkinTone.Hue(.18f, .28f), content = SkinTone.Hue(.55f, .92f)),
        sideMenuPill = true,
        navIcon = onSurfaceVariant,
        overlayButton = SkinTone.Clear(surfaceContainer, 0.92f),
        controlFocusRing = primary,
        pages = SkinPagesSpec(card = surfaceHigh, raised = surfaceHighest, focus = primaryContainer, line = line, track = SkinTone.Clear(outline, 0.45f)),
        headings = SkinFont.ROBOTO_FLEX
    )
}
