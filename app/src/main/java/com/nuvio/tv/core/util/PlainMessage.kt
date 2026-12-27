package com.nuvio.tv.core.util

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.plainProblem

/** What a server puts beside its status code; HTTP/2 servers send nothing at all. */
private val HTTP_PHRASES = setOf(
    "bad request", "unauthorized", "forbidden", "not found", "request timeout", "too many requests",
    "internal server error", "server error", "bad gateway", "service unavailable", "gateway timeout"
)

/** The words the shared error page explains itself, with a possible fix (see ErrorState). */
private val EXPLAINED = listOf(
    "Unable to resolve host", "Failed to connect", "timed out", "CLEARTEXT communication",
    "could not reach the addon server", "connection to the addon failed", "insecure HTTP connection",
    "returned no metadata for this id", "metadata was not found"
)

private val RAW = listOf("Unable to resolve host", "Failed to connect", "CLEARTEXT communication")

/** A request's [message] in words a person can use; never blank, exception text or a bare status. */
internal fun plainMessage(context: Context, message: String?, fallback: String? = null): String {
    val text = message?.trim().orEmpty()
    if (text.lowercase() in HTTP_PHRASES) return context.withAppLocale().getString(R.string.account_error_connection_refused)
    return plainProblem(context, text) ?: longSentence(text) ?: fallback ?: context.withAppLocale().getString(R.string.error_generic)
}

/** [message] for the shared error page: what it can explain stays, exception text goes (blank: it says something went wrong). */
internal fun plainStateMessage(context: Context, message: String): String {
    val text = message.trim()
    explainedReason(text)?.let { return it }
    if (text.lowercase() in HTTP_PHRASES) return plainMessage(context, text)
    return plainProblem(context, text) ?: longSentence(text).orEmpty()
}

/** [text] when the error page explains it; exception text without its details ("Failed to connect to /10.0.0.2:443"). */
internal fun explainedReason(text: String): String? = when {
    RAW.any { text.startsWith(it, ignoreCase = true) } -> text.substringBefore(':')
    EXPLAINED.any { text.contains(it, ignoreCase = true) } -> text
    else -> null
}

/** The list of add-ons that were tried is ours too, however long it gets. */
private fun longSentence(text: String): String? =
    text.takeIf { it.length > 240 && it.none { char -> char in "{}<>\n" } && "Exception" !in it }
