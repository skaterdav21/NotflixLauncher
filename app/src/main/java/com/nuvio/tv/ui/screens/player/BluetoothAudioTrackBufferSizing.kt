package com.nuvio.tv.ui.screens.player

import androidx.media3.exoplayer.audio.DefaultAudioSink

/**
 * Gives Bluetooth PCM output more scheduling headroom on high-bitrate sources.
 *
 * Bluetooth is selected through a PCM-only AudioCapabilities instance, so this provider is
 * installed only for the Bluetooth sink. Other routes continue using Media3's default sizing.
 */
internal object BluetoothAudioTrackBufferSizing {
    const val BUFFER_MULTIPLIER = 2

    fun createProvider(
        delegate: DefaultAudioSink.AudioTrackBufferSizeProvider =
            DefaultAudioSink.AudioTrackBufferSizeProvider.DEFAULT
    ): DefaultAudioSink.AudioTrackBufferSizeProvider =
        DefaultAudioSink.AudioTrackBufferSizeProvider {
                minBufferSizeInBytes,
                encoding,
                outputMode,
                pcmFrameSize,
                sampleRate,
                bitrate,
                maxAudioTrackPlaybackSpeed ->
            val defaultSize = delegate.getBufferSizeInBytes(
                minBufferSizeInBytes,
                encoding,
                outputMode,
                pcmFrameSize,
                sampleRate,
                bitrate,
                maxAudioTrackPlaybackSpeed
            )
            // Double the ordinary Media3 allocation while preserving the platform minimum.
            (maxOf(minBufferSizeInBytes, defaultSize).toLong() * BUFFER_MULTIPLIER)
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt()
        }
}
