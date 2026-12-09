package com.nuvio.vpn.android;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

/**
 * Home-network addresses the VPN's Full app mode should reach directly (the recordings network
 * folder). The list is stored here so the VPN side can read it; the routing itself is not yet
 * wired to it.
 */
public final class VpnHomeBypass {
    private static final String PREFS = "vpn_home_bypass";
    private static final String KEY = "hosts";

    private VpnHomeBypass() {}

    public static void set(Context context, List<String> hosts) {
        StringBuilder joined = new StringBuilder();
        for (String host : hosts) {
            if (host == null || host.isBlank()) continue;
            if (joined.length() > 0) joined.append('\n');
            joined.append(host.trim());
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY, joined.toString()).apply();
    }

    public static List<String> hosts(Context context) {
        String raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "");
        List<String> out = new ArrayList<>();
        for (String line : raw.split("\n")) if (!line.isBlank()) out.add(line);
        return out;
    }
}
