package com.nuvio.tv.ui.screens.player

import android.os.Build
import android.util.Log

/**
 * Green borders on the right and bottom of 4K video with mpv's direct MediaCodec decoding on the Google TV Streamer.
 *
 * Its decoder hands mpv a 4096x2176 buffer for a 3840x2160 picture, and mpv's `vo=gpu` maps the whole buffer as the
 * picture, so the padding shows as green (mpv-player/mpv#19008, open; reported on this device). Copy-back decoding
 * and software decoding don't do it, and smaller videos fit their buffers. So on this device, a video wider than
 * [WIDE_FRAME] that is decoded direct switches to copy-back for that file, and the next smaller file goes back to
 * direct.
 */
internal class MpvWideFrameDirectFix(private val setHwdec: (String) -> Unit) {
    private var switched = false

    /** mpv has reported the width of the current file's video. [direct] is whether you've chosen direct decoding. */
    fun onVideoWidth(width: Long, direct: Boolean, directValue: String) {
        if (!AFFECTED || width <= 0) return
        val wide = width > WIDE_FRAME
        when {
            wide && direct && !switched -> {
                Log.i(TAG, "${width}px video on ${Build.MODEL}: copy-back decoding for this file")
                switched = true
                setHwdec(COPY_BACK)
            }
            !wide && switched -> {
                switched = false
                if (direct) setHwdec(directValue)
            }
        }
    }

    /** The decode mode was changed in the player: it takes over from this. */
    fun reset() {
        switched = false
    }

    companion object {
        const val PROPERTY = "video-params/w"
        private const val TAG = "MpvWideFrame"
        private const val WIDE_FRAME = 2560
        private const val COPY_BACK = "mediacodec-copy"
        /** The Google TV Streamer (MediaTek, PowerVR GE9215), the device of the reports. */
        val AFFECTED: Boolean =
            Build.MODEL.equals("Google TV Streamer", ignoreCase = true) || Build.DEVICE.equals("kirkwood", ignoreCase = true)
    }
}
