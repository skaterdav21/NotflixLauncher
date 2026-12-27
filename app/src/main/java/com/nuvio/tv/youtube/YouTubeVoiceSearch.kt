package com.nuvio.tv.youtube

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme

/** A pause this long ends what you're saying. */
private const val PAUSE_MS = 2_500L

/** nuTube's voice search: [press] is the microphone button's OK. It listens once; nothing said ends it. */
@Stable
internal class YouTubeVoiceSearch(
    private val context: Context,
    private val recognizer: SpeechRecognizer,
    private val onResult: (String) -> Unit
) : RecognitionListener {
    /** Asks for the microphone permission, then calls [listen]. */
    var askPermission: () -> Unit = {}

    /** The microphone is open and waiting for words. */
    var listening by mutableStateOf(false)
        private set

    /** How loud you are, 0 to 1. */
    var level by mutableFloatStateOf(0f)
        private set

    /** What it has understood so far, for when it gives up without a final answer. */
    private var heard = ""

    /** Starts listening; while it is, ends it with what has been said so far. */
    fun press() {
        when {
            listening -> recognizer.stopListening()
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> listen()
            else -> askPermission()
        }
    }

    fun listen() {
        heard = ""
        runCatching {
            recognizer.cancel()
            recognizer.startListening(listenIntent(context))
        }.onFailure {
            finish()
            say(R.string.search_voice_unavailable)
        }
    }

    fun say(message: Int) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    fun close() {
        recognizer.setRecognitionListener(null)
        recognizer.destroy()
    }

    private fun finish() {
        listening = false
        level = 0f
    }

    override fun onReadyForSpeech(params: Bundle?) { listening = true }
    override fun onRmsChanged(rmsdB: Float) { level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f) } // Android reports about -2 to 10
    override fun onPartialResults(partialResults: Bundle?) { partialResults.words()?.let { heard = it } }
    override fun onResults(results: Bundle?) {
        finish()
        (results.words() ?: heard.takeIf { it.isNotEmpty() })?.let(onResult)
    }

    override fun onError(error: Int) {
        when (error) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { finish(); say(R.string.search_voice_mic_permission) }
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> {
                finish()
                if (heard.isNotEmpty()) onResult(heard) else say(R.string.search_voice_no_speech)
            }
            else -> { finish(); say(R.string.search_voice_failed) }
        }
    }

    override fun onBeginningOfSpeech() = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit

    private fun Bundle?.words(): String? =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * Voice search for the nuTube search box: hands the spoken words to [onResult]. Null when this device has no speech
 * recognizer (the microphone button is then left out).
 */
@Composable
internal fun rememberYouTubeVoiceSearch(onResult: (String) -> Unit): YouTubeVoiceSearch? {
    val context = LocalContext.current
    val latestOnResult = rememberUpdatedState(onResult)
    val voice = remember(context) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return@remember null
        runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
            ?.let { recognizer -> YouTubeVoiceSearch(context, recognizer) { latestOnResult.value(it) }.also(recognizer::setRecognitionListener) }
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) voice?.listen() else voice?.say(R.string.search_voice_mic_permission)
    }
    DisposableEffect(voice) {
        voice?.askPermission = { askPermission.launch(Manifest.permission.RECORD_AUDIO) }
        onDispose { voice?.close() }
    }
    return voice
}

private fun listenIntent(context: Context) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE_MS)
    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE_MS)
}

/**
 * Round the microphone button while it listens: one thin ring with a light that keeps running round it, so it shows the
 * microphone is on even in silence. It brightens with your voice.
 */
@Composable
internal fun Modifier.listeningGlow(search: YouTubeVoiceSearch): Modifier {
    if (!search.listening) return this
    val ring = NuvioTheme.colors.FocusRing
    val level = animateFloatAsState(search.level, tween(300), label = "level") // theme-check: ok (animation label)
    val turn = rememberInfiniteTransition(label = "listening") // theme-check: ok (animation label)
        .animateFloat(0f, 360f, infiniteRepeatable(tween(SHIMMER_MS, easing = LinearEasing)), label = "turn") // theme-check: ok (animation label)
    return drawWithContent {
        drawContent()
        val width = RING_WIDTH.toPx()
        val radius = (size.minDimension + width) / 2f + RING_GAP.toPx()
        val dim = ring.copy(alpha = 0.2f + 0.5f * level.value)
        rotate(turn.value) {
            drawCircle(Brush.sweepGradient(0f to dim, 0.55f to dim, 0.9f to ring, 1f to dim), radius, style = Stroke(width))
        }
    }
}

/** Once round. */
private const val SHIMMER_MS = 1_600
private val RING_GAP = 2.dp
private val RING_WIDTH = 2.dp
