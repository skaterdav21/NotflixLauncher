@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.ui.theme.faded
import com.nuvio.tv.ui.components.skinFocusFill
import com.nuvio.tv.ui.theme.NuvioTheme

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.RawRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.R
import com.nuvio.tv.core.cloud.PremiumizeCloudLibraryPosterUrl
import com.nuvio.tv.core.cloud.TorboxCloudLibraryPosterUrl
import com.nuvio.tv.core.cloud.cloudLibraryDisplayArtworkUrl
import com.nuvio.tv.ui.appearance.NotflixVisualSpec as Spec
import com.nuvio.tv.ui.appearance.NotflixWordmark
import com.nuvio.tv.updater.NotflixUpdateSource
import com.nuvio.tv.ui.util.rememberRawSvgPainter
import com.nuvio.tv.ui.util.spokenHeading
import com.nuvio.tv.ui.components.NuvioRowCard
import com.nuvio.tv.ui.components.SkinPanelKind
import com.nuvio.tv.ui.components.skinPanel

private const val NuvioRepositoryUrl = "https://github.com/NuvioMedia/NuvioTV"
private const val NuvioPlusIptvRepositoryUrl = "https://github.com/homelessbrian/NuvioPlusIPTV"
private const val M3HomeUrl = "https://github.com/saranshma/m3-home"
private const val GlassioUrl = "https://github.com/mohammadmrh12/glassio"
private const val TmdbUrl = "https://www.themoviedb.org"
private const val TraktUrl = "https://trakt.tv"
private const val SimklUrl = "https://simkl.com"
private const val PremiumizeUrl = "https://www.premiumize.me"
private const val TorboxUrl = "https://torbox.app"
private const val MdbListUrl = "https://mdblist.com"
private const val IntroDbUrl = "https://introdb.app/"
private const val ImdbDatasetsUrl = "https://developer.imdb.com/non-commercial-datasets/"
private const val ApacheLicenseUrl = "https://www.apache.org/licenses/LICENSE-2.0"
private const val SherpaOnnxUrl = "https://github.com/k2-fsa/sherpa-onnx"
private const val HazeLicenseUrl = "https://github.com/chrisbanes/haze/blob/1.7.2/LICENSE"
private const val LibMpvAndroidUrl = "https://github.com/jarnedemeulemeester/libmpv-android"

private sealed interface LicenseLogo {
    data class Drawable(@param:DrawableRes val resId: Int) : LicenseLogo
    data class Raw(@param:RawRes val resId: Int) : LicenseLogo
    data class Url(val url: String) : LicenseLogo
}

private data class LicenseAttributionItem(
    val title: String,
    val body: String,
    /** Null means the attribution has no link to open; the row then renders as plain text. */
    val url: String?,
    val logo: LicenseLogo? = null
)

@Composable
fun LicensesAttributionsScreen(
    onBackPress: () -> Unit
) {
    BackHandler { onBackPress() }

    val firstFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocusRequester.requestFocus() }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = NuvioTheme.spacing.xxxl, vertical = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(36.dp)
    ) {
        LicensesAttributionsBrandPanel(
            modifier = Modifier
                .weight(0.42f)
                .fillMaxHeight()
        )

        LicensesAttributionsDetailsPanel(
            firstFocusRequester = firstFocusRequester,
            modifier = Modifier
                .weight(0.58f)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun LicensesAttributionsBrandPanel(
    modifier: Modifier = Modifier
) {
    val notflix = notflixSettingsActive()
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center
    ) {
        if (notflix) {
            // M54: the Notflix flavour keeps the same information with its own faces.
            NotflixWordmark(height = 26.dp)
            Spacer(modifier = Modifier.height(NuvioTheme.spacing.md))
            Text(
                text = stringResource(R.string.licenses_attributions_title),
                color = Spec.Text,
                fontFamily = Spec.BrandFont,
                fontSize = 46.sp,
                lineHeight = 50.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
            Text(
                text = stringResource(R.string.licenses_attributions_subtitle),
                color = Spec.Secondary,
                fontFamily = Spec.BodyFont,
                fontSize = 15.sp,
                lineHeight = 20.sp
            )
            return@Column
        }
        Text(
            text = stringResource(R.string.licenses_attributions_title),
            style = MaterialTheme.typography.headlineLarge,
            color = NuvioTheme.colors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.spokenHeading()
        )
        Spacer(modifier = Modifier.height(NuvioTheme.spacing.md))
        Text(
            text = stringResource(R.string.licenses_attributions_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = NuvioTheme.colors.TextSecondary
        )
    }
}

@Composable
private fun LicensesAttributionsDetailsPanel(
    firstFocusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val notflix = notflixSettingsActive()
    val panelModifier = if (notflix) {
        // Flat panel: no rounded card, no border, the rows carry the structure.
        modifier
    } else {
        modifier
            .skinPanel(RoundedCornerShape(SettingsSecondaryCardRadius), NuvioTheme.colors.BackgroundElevated.copy(alpha = 0.35f), NuvioTheme.colors.Border.faded(0.5f), kind = SkinPanelKind.IN_PAGE)
    }

    Column(
        modifier = panelModifier
            .padding(if (notflix) 0.dp else 20.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .settingsArrowRoom(scrollState)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
            ) {
                AttributionSection(
                    title = stringResource(R.string.licenses_attributions_section_app)
                ) {
                    if (notflix) {
                        // M54: Notflix itself first, then the upstream credit its GPL-3.0 licence requires.
                        val notflixItem = notflixAppLicenseItem()
                        AttributionDetailRow(
                            item = notflixItem,
                            modifier = if (notflixItem.url != null) {
                                Modifier.focusRequester(firstFocusRequester)
                            } else {
                                Modifier
                            }
                        )
                        AttributionDetailRow(
                            item = nuvioCreditItem(),
                            modifier = if (notflixItem.url == null) {
                                Modifier.focusRequester(firstFocusRequester)
                            } else {
                                Modifier
                            }
                        )
                    }
                    AttributionDetailRow(
                        item = nuvioPlusIptvLicenseItem(),
                        modifier = if (notflix) Modifier else Modifier.focusRequester(firstFocusRequester)
                    )
                    AttributionDetailRow(item = nuvioLicenseItem())
                    AttributionDetailRow(item = glassioLicenseItem())
                    AttributionDetailRow(item = m3HomeLicenseItem())
                }

                AttributionSection(
                    title = stringResource(R.string.licenses_attributions_section_data)
                ) {
                    dataAttributionItems().forEach { item ->
                        AttributionDetailRow(item = item)
                    }
                }

                AttributionSection(
                    title = stringResource(R.string.licenses_attributions_section_playback)
                ) {
                    playbackLicenseItems().forEach { item ->
                        AttributionDetailRow(item = item)
                    }
                }

                AttributionSection(
                    title = stringResource(R.string.licenses_attributions_section_ui)
                ) {
                    AttributionDetailRow(
                        item = LicenseAttributionItem(
                            title = stringResource(R.string.licenses_attributions_haze_title),
                            body = stringResource(R.string.licenses_attributions_haze_body),
                            url = HazeLicenseUrl
                        )
                    )
                }
            }
            SettingsVerticalScrollIndicators(state = scrollState)
        }
    }
}

@Composable
private fun AttributionSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val notflix = notflixSettingsActive()
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
    ) {
        if (notflix) {
            Text(
                text = title,
                color = Spec.Secondary,
                fontFamily = Spec.BodyFont,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold
            )
        } else {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = NuvioTheme.colors.TextSecondary,
                fontWeight = FontWeight.Bold
            )
        }
        content()
    }
}

@Composable
private fun AttributionDetailRow(
    item: LicenseAttributionItem,
    modifier: Modifier = Modifier
) {
    if (notflixSettingsActive()) {
        NotflixAttributionDetailRow(item = item, modifier = modifier)
        return
    }
    val context = LocalContext.current

    NuvioRowCard(
        onClick = {
            item.url?.let { url ->
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp),
        shape = RoundedCornerShape(SettingsSecondaryCardRadius),
        fill = NuvioTheme.colors.Inset,
        focusFill = skinFocusFill(NuvioTheme.colors.Inset) // theme-check: ok: Classic gains the ring only
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Top
        ) {
            item.logo?.let { logo ->
                AttributionLogo(logo = logo)
                Spacer(modifier = Modifier.width(14.dp))
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = NuvioTheme.colors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary
                )
                item.url?.let { url ->
                    Text(
                        text = url,
                        style = MaterialTheme.typography.labelSmall,
                        color = NuvioTheme.colors.Primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (item.url != null) {
                Spacer(modifier = Modifier.width(NuvioTheme.spacing.md))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    tint = NuvioTheme.colors.TextTertiary,
                    modifier = Modifier
                        .padding(top = NuvioTheme.spacing.xxs)
                        .size(18.dp)
                )
            }
        }
    }
}

/**
 * M54: flat Notflix attribution row. Focus inverts it (white fill, black text) with a 2 dp border
 * and a 3 dp gap, like the rest of the Notflix panels. A row with no link is not focusable.
 */
@Composable
private fun NotflixAttributionDetailRow(
    item: LicenseAttributionItem,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val url = item.url
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(2.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
            .focusProperties { canFocus = url != null }
            .onFocusChanged { focused = it.isFocused }
            .border(2.dp, if (focused) Spec.Text else Color.Transparent, shape)
            .padding(3.dp)
            .background(if (focused) Spec.Text else Spec.Surface, shape)
            .clickable(enabled = url != null, role = Role.Button) {
                url?.let { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
            }
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            item.logo?.let { logo ->
                AttributionLogo(logo = logo)
                Spacer(modifier = Modifier.width(14.dp))
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
            ) {
                Text(
                    text = item.title,
                    color = if (focused) Spec.Background else Spec.Text,
                    fontFamily = Spec.BodyFont,
                    fontSize = 17.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.body,
                    color = if (focused) Spec.InvertedSecondary else Spec.Secondary,
                    fontFamily = Spec.BodyFont,
                    fontSize = 14.sp,
                    lineHeight = 19.sp
                )
                url?.let {
                    Text(
                        text = it,
                        color = if (focused) Spec.Background else Spec.Accent,
                        fontFamily = Spec.BodyFont,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (url != null) {
                Spacer(modifier = Modifier.width(NuvioTheme.spacing.md))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    tint = if (focused) Spec.Background else Spec.Secondary,
                    modifier = Modifier
                        .padding(top = NuvioTheme.spacing.xxs)
                        .size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun AttributionLogo(
    logo: LicenseLogo
) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(NuvioTheme.radii.md))
            .background(Color(0xFF24272E)),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = when (logo) {
                is LicenseLogo.Drawable -> painterResource(id = logo.resId)
                is LicenseLogo.Raw -> rememberRawSvgPainter(rawIconRes = logo.resId, targetSize = NuvioTheme.spacing.xxxl)
                is LicenseLogo.Url -> rememberUrlSvgPainter(url = logo.url)
            },
            contentDescription = null,
            modifier = Modifier.size(38.dp),
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
private fun rememberUrlSvgPainter(url: String): Painter {
    val context = LocalContext.current
    val density = LocalDensity.current
    val sizePx = with(density) { NuvioTheme.spacing.xxxl.roundToPx() }
    val request = remember(url, context, sizePx) {
        ImageRequest.Builder(context)
            .data(url)
            .size(sizePx)
            .crossfade(false)
            .build()
    }
    return rememberAsyncImagePainter(model = request)
}

@Composable
private fun nuvioPlusIptvLicenseItem() = LicenseAttributionItem(
    title = stringResource(R.string.licenses_attributions_nuvio_plus_iptv_title),
    body = stringResource(R.string.licenses_attributions_nuvio_plus_iptv_body),
    url = NuvioPlusIptvRepositoryUrl
)

@Composable
private fun glassioLicenseItem() = LicenseAttributionItem(
    title = stringResource(R.string.licenses_attributions_glassio_title),
    body = stringResource(R.string.licenses_attributions_glassio_body),
    url = GlassioUrl
)

@Composable
private fun m3HomeLicenseItem() = LicenseAttributionItem(
    title = stringResource(R.string.licenses_attributions_m3home_title),
    body = stringResource(R.string.licenses_attributions_m3home_body),
    url = M3HomeUrl
)

@Composable
private fun nuvioLicenseItem() = LicenseAttributionItem(
    title = stringResource(R.string.licenses_attributions_nuvio_title),
    body = stringResource(R.string.licenses_attributions_nuvio_body),
    url = NuvioRepositoryUrl
)

/** M54: Notflix first; the link only exists once the public repository is published. */
@Composable
private fun notflixAppLicenseItem() = LicenseAttributionItem(
    title = stringResource(R.string.notflix_licenses_notflix_title),
    body = stringResource(R.string.notflix_licenses_notflix_body),
    url = NotflixUpdateSource.notflixRepository()?.url
)

/** M54: the upstream credit its GPL-3.0 licence requires, with the repository it already had. */
@Composable
private fun nuvioCreditItem() = LicenseAttributionItem(
    title = stringResource(R.string.notflix_licenses_nuvio_title),
    body = stringResource(R.string.licenses_attributions_nuvio_body),
    url = NuvioRepositoryUrl
)

@Composable
private fun dataAttributionItems() = listOf(
    LicenseAttributionItem(
        title = "SponsorBlock",  // theme-check: ok: a name
        body = stringResource(R.string.media_sponsorblock_credit),
        url = "https://sponsor.ajay.app/"
    ),
    LicenseAttributionItem(
        title = "DeArrow",  // theme-check: ok: a name
        body = stringResource(R.string.media_dearrow_credit),
        url = "https://dearrow.ajay.app/"
    ),
    LicenseAttributionItem(
        title = stringResource(R.string.licenses_attributions_tmdb_title),
        body = stringResource(R.string.licenses_attributions_tmdb_body),
        url = TmdbUrl,
        logo = LicenseLogo.Drawable(R.drawable.rating_tmdb)
    ),
    LicenseAttributionItem(
        title = stringResource(R.string.licenses_attributions_trakt_title),
        body = stringResource(R.string.licenses_attributions_trakt_body),
        url = TraktUrl,
        logo = LicenseLogo.Raw(R.raw.trakt_tv_favicon)
    ),
    LicenseAttributionItem(
        title = stringResource(R.string.licenses_attributions_simkl_title),
        body = stringResource(R.string.licenses_attributions_simkl_body),
        url = SimklUrl,
        logo = LicenseLogo.Raw(R.raw.simkl_tv_glyph)
    ),
    LicenseAttributionItem(
        title = stringResource(R.string.licenses_attributions_premiumize_title),
        body = stringResource(R.string.licenses_attributions_premiumize_body),
        url = PremiumizeUrl,
        logo = LicenseLogo.Url(PremiumizeCloudLibraryPosterUrl)
    ),
    LicenseAttributionItem(
        title = stringResource(R.string.licenses_attributions_torbox_title),
        body = stringResource(R.string.licenses_attributions_torbox_body),
        url = TorboxUrl,
        logo = cloudLibraryDisplayArtworkUrl(TorboxCloudLibraryPosterUrl)?.let(LicenseLogo::Url)
    ),
    LicenseAttributionItem(
        title = stringResource(R.string.licenses_attributions_mdblist_title),
        body = stringResource(R.string.licenses_attributions_mdblist_body),
        url = MdbListUrl,
        logo = LicenseLogo.Raw(R.raw.mdblist_logo)
    ),
    LicenseAttributionItem(
        title = stringResource(R.string.licenses_attributions_introdb_title),
        body = stringResource(R.string.licenses_attributions_introdb_body),
        url = IntroDbUrl,
        logo = LicenseLogo.Drawable(R.drawable.introdb_favicon)
    ),
    LicenseAttributionItem(
        title = stringResource(R.string.licenses_attributions_imdb_title),
        body = stringResource(R.string.licenses_attributions_imdb_body),
        url = ImdbDatasetsUrl
    )
)

@Composable
private fun playbackLicenseItems() = listOf(
    LicenseAttributionItem(
        title = "Nuvio One",  // theme-check: ok: a name
        body = stringResource(R.string.media_one_credit),
        url = "https://github.com/zoga2o3-ops/Nuvio-One"
    ),
    LicenseAttributionItem(
        title = "BitChord",  // theme-check: ok: a name
        body = stringResource(R.string.media_bitchord_credit),
        url = "https://github.com/kushagrasinghx/BitChord"
    ),
    LicenseAttributionItem(
        title = "SmartTube / MediaServiceCore",  // theme-check: ok: a name
        body = stringResource(R.string.media_smarttube_credit),
        url = "https://github.com/yuliskov/MediaServiceCore"
    ),
    LicenseAttributionItem(
        title = "Schibsted Grotesk",  // theme-check: ok: a name
        body = stringResource(R.string.media_music_font_credit),
        url = "https://github.com/schibsted/schibsted-grotesk"
    ),
    LicenseAttributionItem(
        title = stringResource(R.string.licenses_attributions_exoplayer_title),
        body = stringResource(R.string.licenses_attributions_exoplayer_body),
        url = ApacheLicenseUrl
    ),
    LicenseAttributionItem(
        title = stringResource(R.string.licenses_attributions_libmpv_title),
        body = stringResource(R.string.licenses_attributions_libmpv_body),
        url = LibMpvAndroidUrl
    ),
    LicenseAttributionItem(
        title = stringResource(R.string.licenses_attributions_audio_sync_title),
        body = stringResource(R.string.licenses_attributions_audio_sync_body),
        url = SherpaOnnxUrl
    )
)
