package com.nuvio.tv.youtube

import androidx.media3.common.C
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Links YouTube refuses (HTTP 403) stay refused: asking for them again, or for the same video's other qualities, only
 * keeps the sound away for seconds. The error comes at once instead, and [HttpStreamRecovery] gets new links.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object RefusedLinksPolicy : DefaultLoadErrorHandlingPolicy() {
    private const val REFUSED = 403

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (loadErrorInfo.exception.mediaHttpStatus() == REFUSED) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)

    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo
    ): LoadErrorHandlingPolicy.FallbackSelection? =
        if (loadErrorInfo.exception.mediaHttpStatus() == REFUSED) null else super.getFallbackSelectionFor(fallbackOptions, loadErrorInfo)
}
