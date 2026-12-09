package com.nuvio.tv.ui.screens.match

import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.core.match.MatchCard
import com.nuvio.tv.core.match.MatchPhase
import com.nuvio.tv.core.match.MatchSnapshot
import com.nuvio.tv.core.qr.QrCodeGenerator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Red = Color(0xFFE50914)
private val Muted = Color(0xFFB3B3B3)

@Composable
fun NotflixMatchScreen(
    onBackPress: () -> Unit,
    viewModel: NotflixMatchViewModel = hiltViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    BackHandler { onBackPress() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(Color(0xFF2A0306), Color.Black), radius = 1400f))
    ) {
        when (val state = ui) {
            MatchUi.Loading -> Message(stringResource(R.string.notflix_match_loading))
            MatchUi.NoNetwork -> Message(stringResource(R.string.notflix_match_no_network))
            MatchUi.Empty -> Message(stringResource(R.string.notflix_match_empty))
            is MatchUi.Ready -> when (state.room.phase) {
                MatchPhase.LOBBY, MatchPhase.ENDED -> Lobby(state, onStart = viewModel::start)
                MatchPhase.VOTING -> Voting(state)
                MatchPhase.MATCH -> state.room.matchIndex?.let { state.deck.getOrNull(it) }?.let { card ->
                    MatchMoment(
                        card = card,
                        onPlay = { onBackPress(); viewModel.play(card) },
                        onKeep = viewModel::keepLooking,
                    )
                }
                MatchPhase.RESULTS -> Results(
                    state = state,
                    onPlay = { card -> onBackPress(); viewModel.play(card) },
                    onKeep = viewModel::keepLooking,
                    onExit = onBackPress,
                )
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, fontSize = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(64.dp))
    }
}

@Composable
private fun Header(subtitle: String) {
    Text("NOTFLIX MATCH", color = Red, fontSize = 40.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
    Spacer(Modifier.height(6.dp))
    Text(subtitle, color = Muted, fontSize = 18.sp)
}

@Composable
private fun Qr(url: String, size: Int) {
    val bitmap = remember(url) { QrCodeGenerator.generate(url, 512).asImageBitmap() }
    Image(bitmap, contentDescription = null, modifier = Modifier.size(size.dp))
}

@Composable
private fun Lobby(state: MatchUi.Ready, onStart: () -> Unit) {
    val focus = remember { FocusRequester() }
    val people = state.room.members.filter { it.active }
    LaunchedEffect(people.isNotEmpty()) { if (people.isNotEmpty()) runCatching { focus.requestFocus() } }
    Row(Modifier.fillMaxSize().padding(horizontal = 72.dp, vertical = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Header(stringResource(R.string.notflix_match_subtitle))
            Spacer(Modifier.height(36.dp))
            if (people.isEmpty()) {
                Text(stringResource(R.string.notflix_match_nobody), color = Color.White, fontSize = 20.sp)
            } else {
                People(state.room, showProgress = false)
            }
            Spacer(Modifier.height(36.dp))
            Button(
                onClick = onStart,
                enabled = people.isNotEmpty(),
                colors = ButtonDefaults.colors(containerColor = Red, contentColor = Color.White, focusedContainerColor = Color.White, focusedContentColor = Color.Black),
                modifier = Modifier.focusRequester(focus),
            ) {
                Text(stringResource(R.string.notflix_match_start), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(340.dp)) {
            Qr(state.url, 280)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.notflix_match_scan), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.notflix_match_open_url, state.url), color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.notflix_match_same_wifi), color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun People(room: MatchSnapshot, showProgress: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        room.members.filter { it.active }.forEach { m ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(Red), contentAlignment = Alignment.Center) {
                    Text(m.name.take(1).uppercase(), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(m.name, color = Color.White, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (showProgress) {
                        val fraction = if (room.deckSize == 0) 0f else m.voted.toFloat() / room.deckSize
                        Box(Modifier.padding(top = 6.dp).width(320.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x33FFFFFF))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Red))
                        }
                        Text(stringResource(R.string.notflix_match_voted, m.voted, room.deckSize), color = Muted, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Voting(state: MatchUi.Ready) {
    val pulse by rememberInfiniteTransition(label = "voting").animateFloat(
        0.45f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "votingAlpha"
    )
    Row(Modifier.fillMaxSize().padding(horizontal = 72.dp, vertical = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Header(stringResource(R.string.notflix_match_subtitle))
            Spacer(Modifier.height(28.dp))
            Text(stringResource(R.string.notflix_match_voting), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.graphicsLayer { alpha = pulse })
            Spacer(Modifier.height(28.dp))
            People(state.room, showProgress = true)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(220.dp)) {
            Qr(state.url, 170)
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.notflix_match_scan), color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun MatchMoment(card: MatchCard, onPlay: () -> Unit, onKeep: () -> Unit) {
    val context = LocalContext.current
    val word = remember(card.id) { Animatable(0f) }
    val poster = remember(card.id) { Animatable(0f) }
    val focus = remember { FocusRequester() }
    val glow by rememberInfiniteTransition(label = "matchGlow").animateFloat(
        0.55f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "glow"
    )
    // The Notflix intro sound gives the «¡pam!»; released when the moment leaves the screen.
    DisposableEffect(card.id) {
        val player = runCatching { MediaPlayer.create(context, R.raw.notflix_intro_v1) }.getOrNull()
        runCatching { player?.setOnCompletionListener { it.release() }; player?.start() }
        onDispose { runCatching { player?.release() } }
    }
    LaunchedEffect(card.id) {
        launch { word.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow)) }
        delay(180)
        poster.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow))
        runCatching { focus.requestFocus() }
    }
    Box(Modifier.fillMaxSize()) {
        AsyncImage(card.backdrop ?: card.poster, null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.28f * poster.value })
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Red.copy(alpha = 0.55f * glow), Color.Transparent), radius = 900f)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
        Row(Modifier.fillMaxSize().padding(horizontal = 96.dp, vertical = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(card.poster?.replace("w342", "w500"), null, contentScale = ContentScale.Crop,
                modifier = Modifier
                    .height(420.dp)
                    .aspectRatio(2f / 3f)
                    .graphicsLayer {
                        val s = 0.4f + 0.6f * poster.value
                        scaleX = s; scaleY = s; alpha = poster.value.coerceIn(0f, 1f); rotationZ = (1f - poster.value) * -8f
                    }
                    .clip(RoundedCornerShape(16.dp))
                    .border(3.dp, Red.copy(alpha = glow), RoundedCornerShape(16.dp)))
            Spacer(Modifier.width(64.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.notflix_match_web_match), color = Color.White, fontSize = 84.sp, fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 4.sp, maxLines = 1, softWrap = false,
                    modifier = Modifier.graphicsLayer {
                        val s = 3f - 2f * word.value
                        scaleX = s; scaleY = s; alpha = word.value.coerceIn(0f, 1f)
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                    })
                Text(card.title, color = Color.White, fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                card.year?.let { Text(it, color = Muted, fontSize = 18.sp) }
                Spacer(Modifier.height(28.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Button(onClick = onPlay, modifier = Modifier.focusRequester(focus),
                        colors = ButtonDefaults.colors(containerColor = Color.White, contentColor = Color.Black, focusedContainerColor = Red, focusedContentColor = Color.White)) {
                        Text("▶  " + stringResource(R.string.notflix_match_play), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(onClick = onKeep,
                        colors = ButtonDefaults.colors(containerColor = Color(0x55FFFFFF), contentColor = Color.White, focusedContainerColor = Color.White, focusedContentColor = Color.Black)) {
                        Text(stringResource(R.string.notflix_match_keep), fontSize = 18.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Results(state: MatchUi.Ready, onPlay: (MatchCard) -> Unit, onKeep: () -> Unit, onExit: () -> Unit) {
    val focus = remember { FocusRequester() }
    val cards = state.room.results.mapNotNull { i -> state.deck.getOrNull(i)?.let { i to it } }
    LaunchedEffect(cards.size) { runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxSize().padding(horizontal = 72.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Header(stringResource(if (cards.isEmpty()) R.string.notflix_match_no_results else R.string.notflix_match_results))
        Spacer(Modifier.height(32.dp))
        if (cards.isEmpty()) {
            Button(onClick = onExit, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.notflix_match_exit)) }
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            cards.forEachIndexed { pos, (index, card) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Card(
                        onClick = { onPlay(card) },
                        modifier = Modifier.width(150.dp).aspectRatio(2f / 3f).let { if (pos == 0) it.focusRequester(focus) else it },
                        border = CardDefaults.border(focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Red))),
                        scale = CardDefaults.scale(focusedScale = 1.08f),
                    ) {
                        AsyncImage(card.poster, card.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("♥ ${state.room.likes[index] ?: 0}", color = Red, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(card.title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(170.dp), textAlign = TextAlign.Center)
                }
            }
        }
        Spacer(Modifier.height(28.dp))
        Button(onClick = onKeep) { Text(stringResource(R.string.notflix_match_keep)) }
    }
}
