package com.nuvio.tv.livetv.sync

import com.nuvio.vpn.android.VpnBackup
import org.json.JSONObject

/**
 * Keeps a device with no VPNs from emptying the other devices' list when VPN sync is turned on, from whichever side.
 * Removing the last VPN on a device that already shared its list still removes it everywhere.
 */
internal object VpnListGuard {
    /**
     * [merged] with the VPN list of the one side that has VPNs, when the other side's empty one isn't a removal:
     * [turningOn] (VPN sync was just switched on), or [base] (what both last agreed on) had no VPNs.
     */
    fun keep(merged: JSONObject, base: JSONObject?, local: JSONObject, remote: JSONObject, turningOn: Boolean): JSONObject {
        val here = hasVpns(local)
        if (here == hasVpns(remote) || hasVpns(merged)) return merged
        if (!turningOn && hasVpns(base)) return merged
        return merged.put(VpnBackup.KEY, (if (here) local else remote).get(VpnBackup.KEY))
    }

    private fun hasVpns(data: JSONObject?): Boolean = runCatching {
        JSONObject(data?.optJSONObject(VpnBackup.KEY)?.optString("v").orEmpty()).getJSONArray("profiles").length() > 0
    }.getOrDefault(false)
}
