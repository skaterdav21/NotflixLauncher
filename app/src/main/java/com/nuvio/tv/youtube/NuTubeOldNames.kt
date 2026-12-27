package com.nuvio.tv.youtube

import android.content.Context
import android.content.SharedPreferences

/**
 * What nuTube saved on people's devices under its old name, moved to the new one so an update keeps their YouTube
 * sign-ins, "Not interested" videos and Button Mapper buttons. The only place the old name may appear; delete this file
 * once nobody updates from before 1.2.6.
 */
internal object NuTubeOldNames {
    private const val TAG = "onetube"
    private const val NOT_INTERESTED_PREFS = "onetube_not_interested"

    /** The nuTube page's id in saved Button Mapper buttons. */
    const val PAGE_ID = "ONETUBE"

    /** Renames the saved sign-in sets ("blob_<part>...") and the one [activeKey] points at. Does nothing once done. */
    fun moveAccounts(p: SharedPreferences, activeKey: String) {
        val old = p.all.filterKeys { it.startsWith("blob_$TAG") }
        val active = p.getString(activeKey, null)?.takeIf { it.startsWith(TAG) }
        if (old.isEmpty() && active == null) return
        val ed = p.edit()
        for ((key, blob) in old) {
            val moved = key.replaceFirst(TAG, AccountScope.NUTUBE.tag)
            if (!p.contains(moved)) ed.putString(moved, blob as? String)
            ed.remove(key)
        }
        if (active != null) ed.putString(activeKey, active.replaceFirst(TAG, AccountScope.NUTUBE.tag))
        ed.apply()
    }

    /** Moves the "Not interested" videos into [to] under [key]. Does nothing once done. */
    fun moveNotInterested(context: Context, to: SharedPreferences, key: String) {
        val from = context.getSharedPreferences(NOT_INTERESTED_PREFS, Context.MODE_PRIVATE)
        val ids = from.getString(key, null) ?: return
        if (!to.contains(key)) to.edit().putString(key, ids).apply()
        from.edit().clear().apply()
    }
}
