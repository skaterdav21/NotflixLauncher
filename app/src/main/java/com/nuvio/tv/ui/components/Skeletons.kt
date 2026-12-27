package com.nuvio.tv.ui.components

import com.nuvio.tv.mobile.MOBILE_DETAIL_NAME_ROOM
import com.nuvio.tv.mobile.mobileDetailPictureHeight
import com.nuvio.tv.mobile.mobileDp
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.theme.faded
import androidx.compose.runtime.mutableFloatStateOf
import com.nuvio.tv.core.performance.PerformanceMode
import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items

@Composable
fun StreamsSkeletonList(
    modifier: Modifier = Modifier,
    showAddonLogo: Boolean = true,
    itemCount: Int = 6
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(NuvioTheme.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
        contentPadding = PaddingValues(vertical = NuvioTheme.spacing.sm)
    ) {
        items(itemCount) {
            StreamCardSkeleton(showAddonLogo = showAddonLogo, shimmerBrush = rememberShimmerBrush())
        }
    }
}

@Composable
fun StreamCardSkeleton(
    modifier: Modifier = Modifier,
    showAddonLogo: Boolean = true,
    shimmerBrush: Brush = rememberShimmerBrush()
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .skinCard(RoundedCornerShape(NuvioTheme.radii.xl), NuvioTheme.colors.BackgroundElevated)
            .padding(NuvioTheme.spacing.lg)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
            ) {
                SkeletonBar(width = 180.dp, height = NuvioTheme.spacing.lg, brush = shimmerBrush, cornerRadius = 10.dp)
                SkeletonBar(width = 140.dp, height = NuvioTheme.spacing.md, brush = shimmerBrush, cornerRadius = 10.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                    SkeletonBar(width = 64.dp, height = NuvioTheme.spacing.lg, brush = shimmerBrush, cornerRadius = 10.dp)
                    SkeletonBar(width = 52.dp, height = NuvioTheme.spacing.lg, brush = shimmerBrush, cornerRadius = 10.dp)
                }
            }

            if (showAddonLogo) {
                Column(
                    horizontalAlignment = Alignment.End
                ) {
                    Box(
                        modifier = Modifier
                            .size(NuvioTheme.spacing.xxl)
                            .clip(RoundedCornerShape(NuvioTheme.radii.sm))
                            .background(shimmerBrush)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    SkeletonBar(width = 64.dp, height = 10.dp, brush = shimmerBrush, cornerRadius = NuvioTheme.spacing.sm)
                }
            }
        }
    }
}

@Composable
fun MetaDetailsSkeleton(backdropAware: Boolean = false) {
    val shimmer = rememberSkeletonShimmer(backdropAware = backdropAware)
    val episodeCardColor = if (backdropAware) {
        NuvioTheme.colors.BackgroundCard.faded(0.40f)
    } else {
        NuvioTheme.colors.BackgroundCard
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (backdropAware) Color.Transparent else NuvioTheme.colors.Background)
    ) {
        if (backdropAware && !rememberIsMobileView()) { // An upright phone has its page's own shading
            BackdropLoadingScrim()
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                MetaHeroSkeleton(shimmer = shimmer)
            }

            item {
                SeasonTabsSkeleton(shimmer = shimmer)
            }

            item {
                EpisodesRowSkeleton(
                    shimmer = shimmer,
                    cardColor = episodeCardColor
                )
            }

            item {
                CastSectionSkeleton(shimmer = shimmer)
            }

            item {
                CompanyLogosSkeleton(titleWidth = 140.dp, shimmer = shimmer)
            }

            item {
                CompanyLogosSkeleton(titleWidth = 110.dp, shimmer = shimmer)
            }
        }
    }
}

@Composable
private fun BackdropLoadingScrim() {
    val backgroundColor = NuvioTheme.colors.Background

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundColor.copy(alpha = 0.20f))
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        backgroundColor.copy(alpha = 0.96f),
                        backgroundColor.copy(alpha = 0.84f),
                        backgroundColor.copy(alpha = 0.56f),
                        Color.Transparent
                    )
                )
            )
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        backgroundColor.copy(alpha = 0.08f),
                        Color.Transparent,
                        backgroundColor.copy(alpha = 0.90f)
                    )
                )
            )
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(540.dp)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        backgroundColor.copy(alpha = 0.12f),
                        Color.Transparent,
                        backgroundColor.copy(alpha = 0.42f)
                    )
                )
            )
    )
}

@Composable
private fun MetaHeroSkeleton(shimmer: SkeletonShimmer) {
    val upright = rememberIsMobileView()
    val side = mobileDp(NuvioTheme.spacing.xxxl, NuvioTheme.spacing.lg)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (upright) Modifier.padding(top = mobileDetailPictureHeight() - MOBILE_DETAIL_NAME_ROOM) else Modifier.height(540.dp)),
        verticalArrangement = Arrangement.Bottom
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = side, end = side, bottom = NuvioTheme.spacing.lg),
            verticalArrangement = Arrangement.Bottom,
            horizontalAlignment = if (upright) Alignment.CenterHorizontally else Alignment.Start
        ) {
            ShimmerBar(
                width = 0.4f,
                height = 100.dp,
                shimmer = shimmer,
                cornerRadius = NuvioTheme.spacing.md
            )

            if (upright) {
                MobileHeroLinesSkeleton(shimmer)
                return@Column
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.lg))

            Row(
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShimmerPill(width = 100.dp, height = NuvioTheme.spacing.xxxl, shimmer = shimmer)
                Box(
                    modifier = Modifier
                        .size(NuvioTheme.spacing.xxxl)
                        .clip(CircleShape)
                        .shimmerBackground(shimmer)
                )
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.lg))

            ShimmerBar(width = 0.5f, height = 14.dp, shimmer = shimmer, cornerRadius = 10.dp)
            Spacer(modifier = Modifier.height(10.dp))
            ShimmerBar(width = 0.6f, height = NuvioTheme.spacing.lg, shimmer = shimmer, cornerRadius = 10.dp)
            Spacer(modifier = Modifier.height(6.dp))
            ShimmerBar(width = 0.55f, height = NuvioTheme.spacing.lg, shimmer = shimmer, cornerRadius = 10.dp)

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.md))

            Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                ShimmerBar(width = 96.dp, height = 14.dp, shimmer = shimmer, cornerRadius = 10.dp)
                ShimmerBar(width = 72.dp, height = 14.dp, shimmer = shimmer, cornerRadius = 10.dp)
                ShimmerBar(width = 84.dp, height = 14.dp, shimmer = shimmer, cornerRadius = 10.dp)
                ShimmerBar(width = 64.dp, height = 14.dp, shimmer = shimmer, cornerRadius = 10.dp)
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))

            Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                ShimmerBar(width = 72.dp, height = NuvioTheme.spacing.md, shimmer = shimmer, cornerRadius = 10.dp)
                ShimmerBar(width = NuvioTheme.spacing.huge, height = NuvioTheme.spacing.md, shimmer = shimmer, cornerRadius = 10.dp)
            }
        }
    }
}

/** What comes under the logo on an upright phone ([com.nuvio.tv.mobile.MobileDetailHero]): facts, Play, four buttons, the story. */
@Composable
private fun MobileHeroLinesSkeleton(shimmer: SkeletonShimmer) {
    val line = 14.dp
    Spacer(Modifier.height(NuvioTheme.spacing.md))
    ShimmerBar(width = 0.6f, height = line, shimmer = shimmer, cornerRadius = 10.dp)
    Spacer(Modifier.height(NuvioTheme.spacing.lg))
    ShimmerBar(width = 1f, height = NuvioTheme.spacing.xxxl, shimmer = shimmer, cornerRadius = NuvioTheme.radii.full)
    Row(Modifier.fillMaxWidth().padding(vertical = NuvioTheme.spacing.xl), horizontalArrangement = Arrangement.SpaceAround) {
        repeat(4) { ShimmerBar(width = 56.dp, height = NuvioTheme.spacing.xxl, shimmer = shimmer, cornerRadius = 10.dp) }
    }
    listOf(1f, 1f, 0.7f).forEach { width ->
        Box(Modifier.fillMaxWidth()) { ShimmerBar(width = width, height = line, shimmer = shimmer, cornerRadius = 10.dp) }
        Spacer(Modifier.height(NuvioTheme.spacing.sm))
    }
}

@Composable
private fun SeasonTabsSkeleton(shimmer: SkeletonShimmer) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = NuvioTheme.spacing.xxxl, vertical = NuvioTheme.spacing.xl),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        items(5) {
            ShimmerPill(width = 96.dp, height = 36.dp, shimmer = shimmer)
        }
    }
}

@Composable
private fun EpisodesRowSkeleton(
    shimmer: SkeletonShimmer,
    cardColor: Color
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = NuvioTheme.spacing.xxxl, vertical = NuvioTheme.spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
    ) {
        items(5) {
            Column(
                modifier = Modifier
                    .width(280.dp)
                    .clip(RoundedCornerShape(NuvioTheme.radii.md))
                    .background(cardColor)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(158.dp)
                        .clip(RoundedCornerShape(topStart = NuvioTheme.spacing.md, topEnd = NuvioTheme.spacing.md))
                        .shimmerBackground(shimmer)
                )
                Column(modifier = Modifier.padding(NuvioTheme.spacing.md)) {
                    ShimmerBar(width = 160.dp, height = 14.dp, shimmer = shimmer, cornerRadius = 10.dp)
                    Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
                    ShimmerBar(width = 120.dp, height = NuvioTheme.spacing.md, shimmer = shimmer, cornerRadius = 10.dp)
                }
            }
        }
    }
}

@Composable
private fun CastSectionSkeleton(shimmer: SkeletonShimmer) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = NuvioTheme.spacing.sm)
    ) {
        Box(modifier = Modifier.padding(horizontal = NuvioTheme.spacing.xxxl)) {
            ShimmerBar(width = 120.dp, height = 20.dp, shimmer = shimmer, cornerRadius = 10.dp)
        }

        Spacer(modifier = Modifier.height(NuvioTheme.spacing.md))

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = NuvioTheme.spacing.xxxl, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
        ) {
            items(7) {
                Column(
                    modifier = Modifier.width(120.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .shimmerBackground(shimmer)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    ShimmerBar(width = 90.dp, height = NuvioTheme.spacing.md, shimmer = shimmer, cornerRadius = 10.dp)
                    Spacer(modifier = Modifier.height(6.dp))
                    ShimmerBar(width = 70.dp, height = 10.dp, shimmer = shimmer, cornerRadius = 10.dp)
                }
            }
        }
    }
}

@Composable
private fun CompanyLogosSkeleton(
    titleWidth: Dp,
    shimmer: SkeletonShimmer
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = NuvioTheme.spacing.sm)
    ) {
        Box(modifier = Modifier.padding(horizontal = NuvioTheme.spacing.xxxl)) {
            ShimmerBar(width = titleWidth, height = 20.dp, shimmer = shimmer, cornerRadius = 10.dp)
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = NuvioTheme.spacing.xxxl, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
        ) {
            items(6) {
                Box(
                    modifier = Modifier
                        .width(140.dp)
                        .height(NuvioTheme.spacing.huge)
                        .clip(RoundedCornerShape(NuvioTheme.radii.md))
                        .shimmerBackground(shimmer)
                )
            }
        }
    }
}

@Composable
fun SkeletonBar(
    width: Dp,
    height: Dp,
    brush: Brush,
    cornerRadius: Dp = NuvioTheme.spacing.sm
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(cornerRadius))
            .background(brush)
    )
}

@Composable
fun SkeletonBar(
    width: Float,
    height: Dp,
    brush: Brush,
    cornerRadius: Dp = NuvioTheme.spacing.sm
) {
    Box(
        modifier = Modifier
            .fillMaxWidth(width)
            .height(height)
            .clip(RoundedCornerShape(cornerRadius))
            .background(brush)
    )
}


@Composable
private fun skeletonShimmerColors(backdropAware: Boolean): List<Color> =
    if (backdropAware) {
        listOf(
            NuvioTheme.colors.TextPrimary.copy(alpha = 0.08f),
            NuvioTheme.colors.TextPrimary.copy(alpha = 0.20f),
            NuvioTheme.colors.TextPrimary.copy(alpha = 0.08f)
        )
    } else {
        listOf(
            NuvioTheme.colors.SurfaceVariant.faded(0.30f),
            NuvioTheme.colors.SurfaceVariant.faded(0.60f),
            NuvioTheme.colors.SurfaceVariant.faded(0.30f)
        )
    }

/** Where the sweep rests when Performance Mode keeps placeholders still. */
private const val STILL_SHIMMER_AT = 750f

@Stable
class SkeletonShimmer internal constructor(
    private val colors: List<Color>,
    private val translate: State<Float>
) {
    val brush: Brush by derivedStateOf {
        val offset = translate.value
        Brush.linearGradient(
            colors = colors,
            start = Offset(offset - 1000f, 0f),
            end = Offset(offset, 0f)
        )
    }
}

@Composable
fun rememberSkeletonShimmer(backdropAware: Boolean = false): SkeletonShimmer {
    val colors = skeletonShimmerColors(backdropAware)
    if (PerformanceMode.active.value) return remember(colors) { SkeletonShimmer(colors, mutableFloatStateOf(STILL_SHIMMER_AT)) }
    val transition = rememberInfiniteTransition(label = "shimmer")
    val translate = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing)
        ),
        label = "shimmer_translate"
    )
    return remember(colors, translate) { SkeletonShimmer(colors, translate) }
}

fun Modifier.shimmerBackground(shimmer: SkeletonShimmer): Modifier =
    drawBehind { drawRect(shimmer.brush) }

@Composable
private fun ShimmerBar(
    width: Dp,
    height: Dp,
    shimmer: SkeletonShimmer,
    cornerRadius: Dp = NuvioTheme.spacing.sm
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(cornerRadius))
            .shimmerBackground(shimmer)
    )
}

@Composable
private fun ShimmerBar(
    width: Float,
    height: Dp,
    shimmer: SkeletonShimmer,
    cornerRadius: Dp = NuvioTheme.spacing.sm
) {
    Box(
        modifier = Modifier
            .fillMaxWidth(width)
            .height(height)
            .clip(RoundedCornerShape(cornerRadius))
            .shimmerBackground(shimmer)
    )
}

@Composable
private fun ShimmerPill(
    width: Dp,
    height: Dp,
    shimmer: SkeletonShimmer
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(NuvioTheme.spacing.xxl))
            .shimmerBackground(shimmer)
    )
}

@Composable
fun rememberShimmerBrush(backdropAware: Boolean = false): Brush {
    if (PerformanceMode.active.value) return rememberSkeletonShimmer(backdropAware).brush
    val shimmerColors = skeletonShimmerColors(backdropAware)
    val transition = rememberInfiniteTransition(label = "shimmer")
    val translate by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing)
        ),
        label = "shimmer_translate"
    )

    return Brush.linearGradient(
        colors = shimmerColors,
        start = Offset(translate - 1000f, 0f),
        end = Offset(translate, 0f)
    )
}
