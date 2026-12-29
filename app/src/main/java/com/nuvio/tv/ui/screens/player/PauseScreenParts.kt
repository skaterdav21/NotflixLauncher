package com.nuvio.tv.ui.screens.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.MetaCastMember
import com.nuvio.tv.domain.model.TraktCommentReview
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.contentTextDirection
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

private const val REVIEW_ROTATE_MS = 7_000L
private const val REVIEW_FADE_MS = 350
private const val MAX_CAST = 8
private val STAR_COLOR = Color(0xFFF5C518)

/** One Trakt review at a time. The card's height is fixed so the screen doesn't move when the review changes. */
@Composable
internal fun PauseReviewCard(reviews: List<TraktCommentReview>, modifier: Modifier = Modifier) {
    if (reviews.isEmpty()) return
    var index by remember(reviews) { mutableIntStateOf(0) }
    LaunchedEffect(reviews) {
        while (reviews.size > 1) {
            delay(REVIEW_ROTATE_MS)
            index = (index + 1) % reviews.size
        }
    }

    Row(
        modifier = modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .height(84.dp)
            .clip(RoundedCornerShape(NuvioTheme.radii.md))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val context = LocalContext.current
        AsyncImage(
            model = remember(context) { ImageRequest.Builder(context).data(R.raw.mdblist_trakt).build() },
            contentDescription = stringResource(R.string.cd_trakt_logo),
            modifier = Modifier.size(24.dp),
            contentScale = ContentScale.Fit
        )
        Spacer(modifier = Modifier.width(14.dp))
        Crossfade(
            targetState = reviews[index.coerceIn(reviews.indices)],
            animationSpec = tween(REVIEW_FADE_MS),
            modifier = Modifier.weight(1f),
            label = "pauseReview"
        ) { review ->
            PauseReview(review)
        }
        if (reviews.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.Bottom)
                    .padding(start = 12.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                repeat(reviews.size) { dot ->
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .background(Color.White.copy(alpha = if (dot == index) 0.9f else 0.3f), CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun PauseReview(review: TraktCommentReview) {
    Column {
        Text(
            text = review.comment,
            style = MaterialTheme.typography.bodyMedium.copy(textDirection = review.comment.contentTextDirection()),
            color = Color.White.copy(alpha = 0.88f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = review.authorDisplayName,
                style = MaterialTheme.typography.labelMedium,
                color = NuvioTheme.colors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            review.rating?.let { rating ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = STAR_COLOR,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = stringResource(R.string.detail_comments_badge_rating, rating),
                        style = MaterialTheme.typography.labelMedium,
                        color = NuvioTheme.colors.TextSecondary
                    )
                }
            }
            if (review.likes > 0) {
                Text(
                    text = stringResource(R.string.detail_comments_likes, review.likes),
                    style = MaterialTheme.typography.labelMedium,
                    color = NuvioTheme.colors.TextTertiary
                )
            }
        }
    }
}

/** Round photos with name and role. Not focusable: on a remote every key belongs to the pause screen itself. */
@Composable
internal fun PauseCastRow(
    cast: List<MetaCastMember>,
    onCastSelected: (MetaCastMember) -> Unit,
    modifier: Modifier = Modifier
) {
    val people = remember(cast) { pauseCastOrder(mergePauseCast(cast)).take(MAX_CAST) }
    LazyRow(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(people) { member ->
            Column(
                modifier = Modifier
                    .width(88.dp)
                    .pointerInput(member) { detectTapGestures(onTap = { onCastSelected(member) }) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PauseCastPhoto(member)
                Text(
                    text = member.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Text(
                    text = member.character.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = NuvioTheme.colors.TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PauseCastPhoto(member: MetaCastMember) {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(Color(0xFF2A2A2A)),
        contentAlignment = Alignment.Center
    ) {
        // The initial sits under the photo, so a missing or broken photo still looks finished.
        Text(
            text = member.name.trim().take(1).uppercase(),
            style = MaterialTheme.typography.titleLarge,
            color = NuvioTheme.colors.TextSecondary
        )
        if (!member.photo.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(member.photo)
                    .crossfade(true)
                    .build(),
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter
            )
        }
    }
}

/** Where the video stopped. */
@Composable
internal fun PauseProgress(timeline: StateFlow<PlaybackTimelineState>, modifier: Modifier = Modifier) {
    val position by timeline.collectAsState()
    if (position.isLive || position.duration <= 0L) return
    val fraction = (position.currentPosition.toFloat() / position.duration).coerceIn(0f, 1f)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(4.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.25f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .background(NuvioTheme.colors.Secondary)
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = "${formatTime(position.currentPosition)} / ${formatTime(position.duration)}",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.85f)
        )
    }
}

private val CREW_ROLES = setOf("director", "writer", "creator")

/** Actors first: the list arrives with directors and writers in front of them. */
internal fun pauseCastOrder(people: List<MetaCastMember>): List<MetaCastMember> =
    people.sortedBy { person ->
        val roles = person.character.orEmpty().split(" / ").map { it.trim().lowercase() }
        roles.all { it in CREW_ROLES }
    }
