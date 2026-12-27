package com.nuvio.tv.livetv.ui

import android.content.Context
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import com.nuvio.tv.R
import com.nuvio.tv.core.util.KnownText
import com.nuvio.tv.core.util.withAppLocale
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.serialization.SerializationException

/** What a failure means to the person looking at the screen. */
internal enum class PlainErrorKind { OWN_WORDS, OFFLINE, TIMEOUT, REFUSED, UNKNOWN }

/**
 * [error] in words a person can use, for every page that shows a failure. Our own messages ("Navidrome isn't
 * connected.") are shown in the app's language; a network failure says so; anything else (exception text, codes,
 * JSON) is replaced by [fallback], what the page was doing ("Couldn't load your music.").
 */
internal fun plainError(context: Context, error: Throwable?, fallback: String): String = when (plainErrorKind(error)) {
    PlainErrorKind.OWN_WORDS -> KnownText.of(context, error?.message.orEmpty())
    PlainErrorKind.OFFLINE -> context.withAppLocale().getString(R.string.iptv_calendar_ui_check_your_connection_and_try_again)
    PlainErrorKind.TIMEOUT -> context.withAppLocale().getString(R.string.account_error_connection_timeout)
    PlainErrorKind.REFUSED -> context.withAppLocale().getString(R.string.account_error_connection_refused)
    PlainErrorKind.UNKNOWN -> fallback
}

internal fun plainErrorKind(error: Throwable?): PlainErrorKind {
    if (error == null) return PlainErrorKind.UNKNOWN
    if (canCarryOwnWords(error) && isPlainSentence(error.message)) return PlainErrorKind.OWN_WORDS
    var cause: Throwable? = error
    var depth = 0
    while (cause != null && depth++ < 8) {
        when (cause) {
            is java.net.UnknownHostException, is java.net.NoRouteToHostException -> return PlainErrorKind.OFFLINE
            is java.io.InterruptedIOException, is TimeoutCancellationException -> return PlainErrorKind.TIMEOUT
            is java.net.SocketException, is javax.net.ssl.SSLException, is java.net.ProtocolException,
            is java.io.EOFException, is HttpDataSource.InvalidResponseCodeException -> return PlainErrorKind.REFUSED
        }
        cause = cause.cause
    }
    return PlainErrorKind.UNKNOWN
}

/**
 * A saved problem (a recording's, a playlist's last error) in words a person can use, or null when it says nothing
 * a person can use. It may have been saved as exception text, which stays as it is: it is matched by its words.
 */
internal fun plainProblem(context: Context, problem: String?): String? {
    if (problem.isNullOrBlank()) return null
    val shown = KnownText.of(context, problem)
    if (KnownText.match(problem) != null) {
        // "The connection dropped (…)" with exception text between the brackets: without the brackets.
        val clean = if (TECHNICAL.containsMatchIn(shown)) shown.replace(IN_BRACKETS, "") else shown
        if (!TECHNICAL.containsMatchIn(clean)) return clean
    } else if (isPlainSentence(problem)) return shown
    val words = problem.lowercase()
    val id = when {
        OFFLINE_WORDS.any { it in words } -> R.string.iptv_calendar_ui_check_your_connection_and_try_again
        TIMEOUT_WORDS.any { it in words } -> R.string.account_error_connection_timeout
        REFUSED_WORDS.any { it in words } -> R.string.account_error_connection_refused
        else -> return null
    }
    return context.withAppLocale().getString(id)
}

private val IN_BRACKETS = Regex("""\s*[(（].*[)）]""", RegexOption.DOT_MATCHES_ALL)
private val OFFLINE_WORDS = listOf("unable to resolve host", "unknownhost", "no address associated", "network is unreachable", "noroutetohost")
private val TIMEOUT_WORDS = listOf("timeout", "timed out")
private val REFUSED_WORDS = listOf("failed to connect", "connectexception", "socketexception", "connection", "unexpected end of stream", "ssl", "http ")

/** The kinds of exception we throw with a written message; the platform's and libraries' own say technical things. */
private fun canCarryOwnWords(error: Throwable): Boolean = when (error) {
    is SerializationException, is PlaybackException, is HttpDataSource.HttpDataSourceException,
    is TimeoutCancellationException -> false
    else -> {
        val type: Class<*> = error.javaClass
        type == IllegalStateException::class.java || type == IllegalArgumentException::class.java ||
            type == java.io.IOException::class.java || type == RuntimeException::class.java ||
            type == Exception::class.java || PLATFORM.none { type.name.startsWith(it) }
    }
}

private val PLATFORM = listOf("java.", "javax.", "kotlin.", "android.", "org.json.")

/** A written sentence, rather than a code, a class name, JSON or a web page. */
internal fun isPlainSentence(message: String?): Boolean {
    val text = message?.trim().orEmpty()
    if (text.isEmpty() || text.length > 240 || text.first().isLowerCase()) return false
    // Languages without spaces between words write a sentence as one run.
    if (text.none { it.isWhitespace() || it.code > 0x0900 }) return false
    return !TECHNICAL.containsMatchIn(text)
}

private val TECHNICAL = Regex(
    """[{}<>\n]|Exception|Throwable|\w\(\)|^HTTP(/\d)?\s|HTTP \d{3} \S|\b(java|kotlin|android|androidx|okhttp3|com)\.[a-z]|\berrno\b|ERROR_CODE|Unable to resolve host|Failed to connect""",
)
