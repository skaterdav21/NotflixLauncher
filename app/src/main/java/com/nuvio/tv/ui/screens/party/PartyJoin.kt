package com.nuvio.tv.ui.screens.party

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.core.party.ActiveParty
import com.nuvio.tv.core.party.PARTY_CODE_LENGTH
import com.nuvio.tv.core.party.PartyError
import com.nuvio.tv.core.party.PartyPreview
import com.nuvio.tv.core.party.PartyRepository
import com.nuvio.tv.core.party.isValidPartyCode
import com.nuvio.tv.core.party.normalizePartyCode
import com.nuvio.tv.core.party.partyErrorOf
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Entering a party code: looks the party up once the code is complete, and joins it. Used by [PartyScreen] and [PartyDrawerContent]. */
@Stable
internal class PartyJoinState(
    private val repository: PartyRepository,
    private val scope: CoroutineScope,
    initialCode: String,
    private val onJoined: (ActiveParty) -> Unit,
) {
    val firstKeyFocusRequester = FocusRequester()
    val submitFocusRequester = FocusRequester()
    val shake = Animatable(0f)

    private val prefilledCode = normalizePartyCode(initialCode).take(PARTY_CODE_LENGTH).takeIf { isValidPartyCode(initialCode) }
    var code by mutableStateOf(if (prefilledCode != null) "" else normalizePartyCode(initialCode).take(PARTY_CODE_LENGTH))
        private set
    var error by mutableStateOf<PartyError?>(null)
        private set
    var preview by mutableStateOf<PartyPreview?>(null)
        private set
    var previewing by mutableStateOf(false)
        private set
    private var previewJob: Job? = null

    /** Why this profile can't join any party, if it can't. */
    var blockedError by mutableStateOf<PartyError?>(null)
        internal set

    val canSubmit: Boolean
        get() = isValidPartyCode(code) && error !in setOf(PartyError.NotFound, PartyError.Removed, PartyError.RateLimited)

    /** Types a code that came with a link, then puts the highlight on the keypad. */
    suspend fun start() {
        if (prefilledCode != null) {
            delay(250)
            prefilledCode.indices.forEach { index ->
                delay(60)
                code = prefilledCode.take(index + 1)
            }
            lookUp(prefilledCode)
        }
        firstKeyFocusRequester.requestFocusAfterFrames()
    }

    fun submit() {
        if (!isValidPartyCode(code) || repository.state.value.busy || blockedError != null) return
        scope.launch {
            error = null
            val result = repository.join(code)
            val joinedParty = repository.state.value.party
            if (result == null && joinedParty != null) onJoined(joinedParty) else reject(result ?: PartyError.Network)
        }
    }

    fun changeCode(value: String) {
        if (repository.state.value.busy || value == code) return
        code = value
        error = null
        preview = null
        previewJob?.cancel()
        previewing = false
        if (isValidPartyCode(value)) lookUp(value)
    }

    private fun lookUp(target: String) {
        previewJob?.cancel()
        previewing = true
        previewJob = scope.launch {
            val result = repository.preview(target)
            previewing = false
            val failure = partyErrorOf(result.error)
            when {
                failure == null && result.media != null -> {
                    preview = result
                    if (result.isFull) error = PartyError.Full
                    submitFocusRequester.requestFocusAfterFrames()
                }
                failure != null && failure != PartyError.Network -> reject(failure)
            }
        }
    }

    private suspend fun reject(result: PartyError) {
        error = result
        shake.animateTo(
            targetValue = 0f,
            animationSpec = keyframes {
                durationMillis = 420
                -14f at 60
                12f at 120
                -8f at 180
                6f at 240
                -3f at 300
            },
        )
    }
}

@Composable
internal fun rememberPartyJoinState(
    repository: PartyRepository,
    initialCode: String,
    onJoined: (ActiveParty) -> Unit,
): PartyJoinState {
    val scope = rememberCoroutineScope()
    val currentOnJoined by rememberUpdatedState(onJoined)
    val available by repository.available.collectAsStateWithLifecycle()
    val canUse by repository.canUse.collectAsStateWithLifecycle()
    val blocked = when {
        !available -> PartyError.Unavailable
        !canUse -> PartyError.SignInRequired
        else -> null
    }
    val join = remember { PartyJoinState(repository, scope, initialCode) { currentOnJoined(it) }.apply { blockedError = blocked } }
    LaunchedEffect(blocked) {
        join.blockedError = blocked
        if (blocked == null) join.start()
    }
    return join
}

@Composable
internal fun PartyJoinKeypad(join: PartyJoinState, busy: Boolean, modifier: Modifier = Modifier, keyHeight: Dp = 44.dp) {
    CodeKeypad(
        enabled = join.blockedError == null,
        canSubmit = join.canSubmit,
        busy = busy || join.previewing,
        onKey = { character -> if (join.code.length < PARTY_CODE_LENGTH) join.changeCode(join.code + character) },
        onDelete = { join.changeCode(join.code.dropLast(1)) },
        onSubmit = join::submit,
        firstKeyFocusRequester = join.firstKeyFocusRequester,
        submitFocusRequester = join.submitFocusRequester,
        modifier = modifier,
        keyHeight = keyHeight,
    )
}
