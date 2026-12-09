package com.nuvio.vpn.android;

import java.net.URI;

/** Small, bounded facts for the Multiview playback report. Nothing here changes routing. */
public final class VpnPlaybackDiagnostics {
    private VpnPlaybackDiagnostics() {}

    /** The app's CPU use for the report. Empty when it can't be read. */
    public static String appCpuSample() {
        return "";
    }

    /** How a stream at [url] is routed under the current protection mode, for the report. */
    public static String playbackSample(String url) {
        try {
            return VpnPlaybackProtection.playbackRoute(URI.create(url), VpnPlaybackProtection.settings().getMode()).name();
        } catch (Exception unknown) {
            return "?";
        }
    }
}
