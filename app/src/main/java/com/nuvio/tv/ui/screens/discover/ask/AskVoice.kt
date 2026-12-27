@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.discover.ask

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.nuvio.tv.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SPEECH_PAUSE_MS = 3_000L
private const val READY_FALLBACK_MS = 1_500L
private const val QUIET_CHECK_MS = 250L
private const val MIC_RISE_DB = 1f
private const val QUIET_AFTER_WORDS_MS = 4_500L
private const val QUIET_BEFORE_WORDS_MS = 9_000L
private const val LONGEST_TALK_MS = 90_000L
private const val ASK_WORDS_SHOWN = 100
private const val VOICE_TAG = "AskVoice"

internal class AskVoice(
    val available: Boolean,
    val listening: Boolean,
    val ready: Boolean,
    val words: String,
    val problem: String?,
    val start: () -> Unit,
    val more: (String) -> Unit,
    val stop: () -> Unit,
    val cancel: () -> Unit,
    val warm: () -> Unit
)

/**
 * [keepGoing] asks for one continuous session where the speech service offers it. Most TV services end
 * at the first pause; the words so far go to [onHeard], and [AskVoice.more] listens again and adds to them.
 */
@Composable
internal fun rememberAskVoice(keepGoing: Boolean = false, onHeard: (String) -> Unit): AskVoice {
    val context = LocalContext.current
    val heard by rememberUpdatedState(onHeard)
    val scope = rememberCoroutineScope()
    val available = remember(context) { SpeechRecognizer.isRecognitionAvailable(context) }
    val recognizer = remember(context, available) {
        if (available) runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull() else null
    }
    val continuous = keepGoing && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val onDevice = remember(context, continuous) {
        if (continuous && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
        } else {
            null
        }
    }
    val preferOnDevice = remember(onDevice) { booleanArrayOf(onDevice != null) }
    val activeRecognizer = { if (preferOnDevice[0]) onDevice else recognizer }
    var listening by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf("") }
    var partial by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    val times = remember { longArrayOf(0L, 0L) }
    val micFloor = remember { floatArrayOf(Float.MAX_VALUE) }
    val jobs = remember { arrayOfNulls<Job>(2) }
    val failedText = stringResource(R.string.discover_question_voice_failed)
    val micText = stringResource(R.string.discover_question_mic_permission)
    val currentWords = { joinAskWords(said, partial) }

    val listenOnce: () -> Unit = {
        micFloor[0] = Float.MAX_VALUE
        Log.d(VOICE_TAG, "listening with ${if (preferOnDevice[0]) "on-device" else "standard"} recogniser, continuous=$continuous")
        runCatching {
            activeRecognizer()?.startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SPEECH_PAUSE_MS)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, SPEECH_PAUSE_MS)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                    if (continuous && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS)
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, LONGEST_TALK_MS)
                    }
                }
            )
        }.onFailure {
            listening = false
            problem = failedText
        }
    }
    val finish: () -> Unit = {
        val text = currentWords().trim()
        listening = false
        ready = false
        runCatching { activeRecognizer()?.cancel() }
        said = ""
        partial = ""
        if (text.isNotEmpty()) { heard(text) } else { problem = failedText }
    }
    val endOfSession: () -> Unit = {
        said = currentWords()
        partial = ""
        Log.d(VOICE_TAG, "session ended after ${SystemClock.elapsedRealtime() - times[0]} ms")
        finish()
    }
    val watchForQuiet: () -> Unit = {
        jobs[1]?.cancel()
        jobs[1] = scope.launch {
            while (listening) {
                delay(QUIET_CHECK_MS)
                val now = SystemClock.elapsedRealtime()
                val stop = askVoiceShouldStop(true, currentWords().isNotBlank(), now - times[1], now - times[0] > LONGEST_TALK_MS)
                if (listening && stop) {
                    Log.d(VOICE_TAG, "stopped after ${now - times[0]} ms, quiet ${now - times[1]} ms")
                    finish()
                }
            }
        }
    }
    val listen: (String) -> Unit = { seed ->
        val now = SystemClock.elapsedRealtime()
        times[0] = now
        times[1] = now
        said = seed
        partial = ""
        problem = null
        ready = false
        jobs[0]?.cancel()
        listening = true
        Log.d(VOICE_TAG, "start")
        listenOnce()
        if (continuous) watchForQuiet()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { listen("") } else { problem = micText }
    }
    DisposableEffect(recognizer, onDevice) {
        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                Log.d(VOICE_TAG, "ready after ${SystemClock.elapsedRealtime() - times[0]} ms")
                jobs[0]?.cancel()
                jobs[0] = scope.launch {
                    delay(READY_FALLBACK_MS)
                    if (listening) ready = true
                }
            }
            override fun onBeginningOfSpeech() {
                Log.d(VOICE_TAG, "speech began after ${SystemClock.elapsedRealtime() - times[0]} ms")
                ready = true
                times[1] = SystemClock.elapsedRealtime()
            }
            override fun onRmsChanged(rmsdB: Float) {
                if (!listening || ready) return
                micFloor[0] = minOf(micFloor[0], rmsdB)
                if (askMicHears(rmsdB, micFloor[0])) {
                    Log.d(VOICE_TAG, "mic level rose after ${SystemClock.elapsedRealtime() - times[0]} ms")
                    ready = true
                }
            }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf(String::isNotBlank)?.let {
                    if (partial.isEmpty()) Log.d(VOICE_TAG, "first words after ${SystemClock.elapsedRealtime() - times[0]} ms")
                    partial = it
                    ready = true
                    times[1] = SystemClock.elapsedRealtime()
                }
            }
            override fun onError(error: Int) {
                Log.d(VOICE_TAG, "error $error")
                if (!listening) return
                if (error == SpeechRecognizer.ERROR_CLIENT) return
                if (preferOnDevice[0] && askOnDeviceGivesUp(error)) {
                    preferOnDevice[0] = false
                    listenOnce()
                    return
                }
                if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY &&
                    SystemClock.elapsedRealtime() - times[0] < BUSY_GIVE_UP_MS
                ) {
                    scope.launch {
                        delay(BUSY_RETRY_MS)
                        if (listening) listenOnce()
                    }
                    return
                }
                endOfSession()
            }
            override fun onResults(results: Bundle?) {
                if (!listening) return
                results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf(String::isNotEmpty)?.let {
                    partial = it
                    times[1] = SystemClock.elapsedRealtime()
                }
                endOfSession()
            }
            override fun onSegmentResults(segmentResults: Bundle) {
                if (!listening) return
                segmentResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf(String::isNotEmpty)?.let {
                    Log.d(VOICE_TAG, "segment after ${SystemClock.elapsedRealtime() - times[0]} ms")
                    said = joinAskWords(said, it)
                    partial = ""
                    ready = true
                    times[1] = SystemClock.elapsedRealtime()
                }
            }
            override fun onEndOfSegmentedSession() {
                Log.d(VOICE_TAG, "continuous session ended after ${SystemClock.elapsedRealtime() - times[0]} ms")
                if (listening) endOfSession()
            }
        }
        recognizer?.setRecognitionListener(listener)
        onDevice?.setRecognitionListener(listener)
        runCatching { activeRecognizer()?.cancel() }
        onDispose {
            recognizer?.setRecognitionListener(null)
            recognizer?.destroy()
            onDevice?.setRecognitionListener(null)
            onDevice?.destroy()
        }
    }
    return AskVoice(
        available = available && recognizer != null,
        listening = listening,
        ready = ready,
        words = currentWords(),
        problem = problem,
        start = {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (granted) listen("") else permission.launch(Manifest.permission.RECORD_AUDIO)
        },
        more = { seed -> listen(seed) },
        stop = { if (listening) finish() },
        cancel = {
            listening = false
            ready = false
            said = ""
            partial = ""
            runCatching { activeRecognizer()?.cancel() }
        },
        warm = { if (!listening) runCatching { activeRecognizer()?.cancel() } }
    )
}

private const val BUSY_RETRY_MS = 300L
private const val BUSY_GIVE_UP_MS = 6_000L

internal fun askMicHears(rmsdB: Float, floor: Float): Boolean = rmsdB >= floor + MIC_RISE_DB

internal fun askOnDeviceGivesUp(error: Int): Boolean = when (error) {
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
    SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
    SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT,
    SpeechRecognizer.ERROR_SERVER -> true
    else -> false
}

internal fun askWordsTail(words: String, shown: Int = ASK_WORDS_SHOWN): String =
    if (words.length <= shown) words else "…" + words.takeLast(shown).substringAfter(' ')

internal fun joinAskWords(said: String, partial: String): String =
    listOf(said, partial).filter(String::isNotBlank).joinToString(" ")

internal fun askVoiceShouldStop(keepGoing: Boolean, hasWords: Boolean, quietMs: Long, tooLong: Boolean): Boolean = when {
    !keepGoing || tooLong -> true
    hasWords -> quietMs >= QUIET_AFTER_WORDS_MS
    else -> quietMs >= QUIET_BEFORE_WORDS_MS
}
