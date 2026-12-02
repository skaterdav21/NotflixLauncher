package com.notflix.mobile.detail

/** No HTML reader in this build (as the TV's Play Store build): the Wikipedia block is not offered. */
internal actual object NotflixWikipediaHtml {
    actual val available: Boolean = false

    actual fun parse(
        payload: String, identity: WikipediaIdentity, entityId: String, language: String, articleUrl: String, fetchedAt: Long,
    ): WikipediaExtract? = null
}
