package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream

/**
 * Groups links by add-on, add-ons in the order the user set them (add-ons not in that list keep
 * the order their links arrived in), then by provider inside each add-on.
 */
internal fun groupStreamsByProvider(streams: List<Stream>, addonOrder: List<String> = emptyList()): List<Stream> {
    val rank = addonOrder.withIndex().associate { it.value to it.index }
    return streams.groupBy { it.addonName }.entries
        .sortedBy { rank[it.key] ?: Int.MAX_VALUE }
        .flatMap { providerOrder(it.value) }
}

private fun providerOrder(addonStreams: List<Stream>): List<Stream> =
    run {
        addonStreams.groupBy { it.pluginSourceName?.takeIf(String::isNotBlank) ?: it.addonName }
            .entries.sortedBy { it.key.lowercase() }
            .flatMap { it.value }
    }

internal fun streamProviderHeader(stream: Stream, previous: Stream? = null): String? =
    stream.pluginSourceName?.takeIf {
        it.isNotBlank() && it != stream.addonName &&
            (previous?.addonName != stream.addonName || previous.pluginSourceName != it)
    }
