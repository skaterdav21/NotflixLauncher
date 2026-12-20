package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.audio.DefaultAudioSink
import org.junit.Assert.assertEquals
import org.junit.Test

class BluetoothAudioTrackBufferSizingTest {

    @Test
    fun bluetoothPcm_doublesMedia3BufferSize() {
        val provider = BluetoothAudioTrackBufferSizing.createProvider(
            DefaultAudioSink.AudioTrackBufferSizeProvider { _, _, _, _, _, _, _ -> 96_000 }
        )

        val actual = provider.getBufferSizeInBytes(
            7_680,
            C.ENCODING_PCM_16BIT,
            DefaultAudioSink.OUTPUT_MODE_PCM,
            4,
            48_000,
            Format.NO_VALUE,
            1.0
        )

        assertEquals(192_000, actual)
    }

    @Test
    fun bluetoothPcm_preservesPlatformMinimumBeforeScaling() {
        val provider = BluetoothAudioTrackBufferSizing.createProvider(
            DefaultAudioSink.AudioTrackBufferSizeProvider { _, _, _, _, _, _, _ -> 4_096 }
        )

        val actual = provider.getBufferSizeInBytes(
            8_192,
            C.ENCODING_PCM_16BIT,
            DefaultAudioSink.OUTPUT_MODE_PCM,
            4,
            48_000,
            Format.NO_VALUE,
            1.0
        )

        assertEquals(16_384, actual)
    }
}
