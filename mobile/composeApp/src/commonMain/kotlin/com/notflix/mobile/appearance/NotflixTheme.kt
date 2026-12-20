package com.notflix.mobile.appearance

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.notflix.mobile.shell.NotflixOpenScreens
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.core.ui.LocalAppTheme
import com.nuvio.app.core.ui.LocalNuvioThemeTokens
import com.nuvio.app.core.ui.LocalNuvioTypeScale
import com.nuvio.app.core.ui.LocalThemePalette
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.NuvioTypeScale
import com.nuvio.app.core.ui.SkeletonAnimationProvider
import com.nuvio.app.core.ui.ThemeColorPalette
import com.nuvio.app.core.ui.defaultNuvioThemeTokens
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_bebas_neue_regular
import nuvio.composeapp.generated.resources.notflix_inter_variable
import org.jetbrains.compose.resources.Font

/** Notflix tokens. Same values as NotflixVisualSpec on the TV app. */
object NotflixColors {
    /** The theme colour the user picked (red by default); see [NotflixAccent]. */
    val Accent: Color get() = NotflixAccent.color
    val Background: Color get() = NotflixAccent.background
    val Surface: Color get() = NotflixAccent.surface
    val Card: Color get() = NotflixAccent.card
    val Text = Color(0xFFF4F4F5)
    val Secondary = Color(0xFFC4C4CC)
    val Divider: Color get() = NotflixAccent.divider
}

internal val NotflixPalette: ThemeColorPalette get() = ThemeColorPalette(
    secondary = NotflixColors.Accent,
    secondaryVariant = NotflixAccent.dark,
    accentGradient = listOf(NotflixColors.Accent),
    nativeAccentHex = NotflixAccent.hex(),
    onSecondary = Color.White,
    onSecondaryVariant = Color.White,
    focusRing = NotflixColors.Accent,
    focusBackground = Color(0xFF2A2A31),
    background = NotflixColors.Background,
    backgroundElevated = NotflixColors.Surface,
    backgroundCard = NotflixColors.Card,
)

private val NotflixColorScheme get() = darkColorScheme(
    primary = NotflixColors.Accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF2A2A31),
    onPrimaryContainer = NotflixColors.Text,
    secondary = NotflixAccent.dark,
    onSecondary = Color.White,
    background = NotflixColors.Background,
    onBackground = NotflixColors.Text,
    surface = NotflixColors.Surface,
    onSurface = NotflixColors.Text,
    surfaceVariant = NotflixColors.Card,
    onSurfaceVariant = NotflixColors.Secondary,
    outline = NotflixColors.Divider,
    error = Color(0xFFFF6B6B),
    onError = Color.Black,
)

/** True while the Notflix look is on. False everywhere under the Nuvio appearance. */
val LocalNotflixAppearance = staticCompositionLocalOf { false }

val isNotflixAppearance: Boolean
    @Composable
    @ReadOnlyComposable
    get() = LocalNotflixAppearance.current

/** Bebas Neue: brand and titles (remembered so poster cards never reallocate FontFamily). */
val NotflixBrandFont: FontFamily
    @Composable
    get() {
        val regular = Font(Res.font.notflix_bebas_neue_regular, FontWeight.Normal)
        return remember(regular) { FontFamily(regular) }
    }

/** Inter: everything that is read (remembered so theme recompositions never reallocate FontFamily). */
val NotflixBodyFont: FontFamily
    @Composable
    get() {
        val normal = Font(
            resource = Res.font.notflix_inter_variable,
            weight = FontWeight.Normal,
            variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.Normal.weight)),
        )
        val medium = Font(
            resource = Res.font.notflix_inter_variable,
            weight = FontWeight.Medium,
            variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.Medium.weight)),
        )
        val semiBold = Font(
            resource = Res.font.notflix_inter_variable,
            weight = FontWeight.SemiBold,
            variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.SemiBold.weight)),
        )
        val bold = Font(
            resource = Res.font.notflix_inter_variable,
            weight = FontWeight.Bold,
            variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.Bold.weight)),
        )
        return remember(normal, medium, semiBold, bold) {
            FontFamily(normal, medium, semiBold, bold)
        }
    }

private val NotflixRippleConfig = RippleConfiguration(color = Color.White)

private fun notflixTypography(body: FontFamily, brand: FontFamily): Typography {
    return Typography(
        // Page titles carry the brand face; Bebas has no lowercase, so it reads as a title, not as text.
        displayLarge = TextStyle(
            fontFamily = brand,
            fontSize = NuvioTokens.Type.pageDisplay * 1.15f,
            lineHeight = NuvioTokens.LineHeight.pageDisplay * 1.1f,
            letterSpacing = 0.5.sp,
        ),
        headlineLarge = TextStyle(
            fontFamily = brand,
            fontSize = NuvioTokens.Type.headline * 1.15f,
            lineHeight = NuvioTokens.LineHeight.headline * 1.1f,
            letterSpacing = 0.5.sp,
        ),
        titleLarge = TextStyle(
            fontFamily = body,
            fontSize = NuvioTokens.Type.titleSm,
            lineHeight = NuvioTokens.LineHeight.materialTitleLarge,
            fontWeight = FontWeight.Bold,
        ),
        titleMedium = TextStyle(
            fontFamily = body,
            fontSize = NuvioTokens.Type.bodyLg,
            lineHeight = NuvioTokens.LineHeight.bodyMd,
            fontWeight = FontWeight.SemiBold,
        ),
        bodyLarge = TextStyle(
            fontFamily = body,
            fontSize = NuvioTokens.Type.bodyApp,
            lineHeight = NuvioTokens.LineHeight.bodyApp,
            fontWeight = FontWeight.Normal,
        ),
        bodyMedium = TextStyle(
            fontFamily = body,
            fontSize = NuvioTokens.Type.bodyMd,
            lineHeight = NuvioTokens.LineHeight.bodyMd,
            fontWeight = FontWeight.Normal,
        ),
        labelLarge = TextStyle(
            fontFamily = body,
            fontSize = NuvioTokens.Type.bodyMd,
            lineHeight = NuvioTokens.LineHeight.bodySm,
            fontWeight = FontWeight.SemiBold,
        ),
        labelMedium = TextStyle(
            fontFamily = body,
            fontSize = NuvioTokens.Type.labelSm,
            lineHeight = NuvioTokens.LineHeight.labelXs,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = NuvioTokens.LetterSpacing.label,
        ),
    )
}

private fun notflixTypeScale(body: FontFamily, brand: FontFamily): NuvioTypeScale {
    fun text(size: androidx.compose.ui.unit.TextUnit, line: androidx.compose.ui.unit.TextUnit, weight: FontWeight) =
        TextStyle(fontFamily = body, fontSize = size, lineHeight = line, fontWeight = weight)
    return NuvioTypeScale(
        labelXs = text(NuvioTokens.Type.labelXs, NuvioTokens.LineHeight.labelXs, FontWeight.SemiBold),
        labelSm = text(NuvioTokens.Type.labelSm, NuvioTokens.LineHeight.labelSm, FontWeight.SemiBold),
        bodySm = text(NuvioTokens.Type.bodySm, NuvioTokens.LineHeight.bodySm, FontWeight.Normal),
        bodyMd = text(NuvioTokens.Type.bodyMd, NuvioTokens.LineHeight.bodyMd, FontWeight.Normal),
        bodyLg = text(NuvioTokens.Type.bodyLg, NuvioTokens.LineHeight.bodyLg, FontWeight.Normal),
        titleSm = text(NuvioTokens.Type.titleSm, NuvioTokens.LineHeight.titleSm, FontWeight.Bold),
        titleMd = text(NuvioTokens.Type.titleMd, NuvioTokens.LineHeight.titleMd, FontWeight.Bold),
        titleLg = text(NuvioTokens.Type.titleLg, NuvioTokens.LineHeight.titleLg, FontWeight.Bold),
        displaySm = TextStyle(
            fontFamily = brand,
            fontSize = NuvioTokens.Type.displaySm * 1.15f,
            lineHeight = NuvioTokens.LineHeight.displaySm * 1.1f,
            letterSpacing = 0.5.sp,
        ),
        displayMd = TextStyle(
            fontFamily = brand,
            fontSize = NuvioTokens.Type.displayMd * 1.15f,
            lineHeight = NuvioTokens.LineHeight.displayMd * 1.1f,
            letterSpacing = 0.5.sp,
        ),
    )
}

/**
 * The single branch at the root of the app. With the Nuvio appearance it calls [nuvio] untouched;
 * with Notflix it provides the same theme locals Nuvio's screens read, filled with Notflix values.
 */
@Composable
fun NotflixAppearanceTheme(
    nuvio: @Composable (content: @Composable () -> Unit) -> Unit,
    content: @Composable () -> Unit,
) {
    val appearance by remember {
        NotflixAppearanceRepository.ensureLoaded()
        NotflixAppearanceRepository.appearance
    }.collectAsStateWithLifecycle()

    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val account by AuthRepository.state.collectAsStateWithLifecycle()
    // Retain editors across rotation; discard them when their profile/account/appearance leaves.
    var previousContext by remember { mutableStateOf(Triple(profile, account, appearance)) }
    SideEffect {
        if (previousContext.first !== profile || previousContext.second != account || previousContext.third != appearance) {
            NotflixOpenScreens.closeAll()
            previousContext = Triple(profile, account, appearance)
        }
    }

    // Movable: switching appearance re-themes the running app instead of rebuilding it, so the
    // user stays on the screen where the switch was flipped.
    val currentContent by rememberUpdatedState(content)
    val app = remember { movableContentOf { currentContent() } }

    val fullScreenStack = remember { com.notflix.mobile.shell.NotflixFullScreenStack() }

    if (!NotflixAppearancePolicy.isNotflix(appearance)) {
        CompositionLocalProvider(
            LocalNotflixAppearance provides false,
            com.notflix.mobile.shell.LocalNotflixFullScreenStack provides fullScreenStack,
        ) {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                nuvio(app)
                // Only the priority-list screen can open with the Nuvio look (when that mode is already chosen).
                com.notflix.mobile.shell.NotflixFullScreenHost()
            }
        }
        return
    }

    val body = NotflixBodyFont
    val brand = NotflixBrandFont
    val typography = remember(body, brand) { notflixTypography(body, brand) }
    val typeScale = remember(body, brand) { notflixTypeScale(body, brand) }
    remember { NotflixAccent.ensureLoaded() }
    val accent = NotflixAccent.selected
    val palette = remember(accent) { NotflixPalette }
    val colorScheme = remember(accent) { NotflixColorScheme }
    val tokens = remember(accent) {
        defaultNuvioThemeTokens(palette, amoled = false, colorScheme = colorScheme).let {
            // Square profile pictures with soft corners, as in the approved mockup (Nuvio's are round).
            it.copy(shapes = it.shapes.copy(avatar = androidx.compose.foundation.shape.CircleShape))
        }
    }
    val rawDensity = LocalDensity.current
    val fixedDensity = remember(rawDensity.density) { Density(density = rawDensity.density, fontScale = 1f) }
    CompositionLocalProvider(
        // Same fixed font scale Nuvio's theme sets, so layouts match between appearances.
        LocalDensity provides fixedDensity,
        LocalNuvioThemeTokens provides tokens,
        LocalNuvioTypeScale provides typeScale,
        LocalRippleConfiguration provides NotflixRippleConfig,
        LocalAppTheme provides AppTheme.CRIMSON,
        LocalThemePalette provides palette,
        LocalNotflixAppearance provides true,
        com.notflix.mobile.shell.LocalNotflixFullScreenStack provides fullScreenStack,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
        ) {
            androidx.compose.foundation.layout.BoxWithConstraints(androidx.compose.ui.Modifier.fillMaxSize()) {
                val tabletScale = com.notflix.mobile.settings.notflixTabletScale(maxWidth.value.toInt())
                CompositionLocalProvider(
                    com.notflix.mobile.settings.LocalNotflixTabletScale provides tabletScale,
                ) {
                    SkeletonAnimationProvider(content = app)
                    // Notflix screens opened over the app (lists and settings with several options).
                    com.notflix.mobile.shell.NotflixFullScreenHost()
                }
            }
        }
    }
}
