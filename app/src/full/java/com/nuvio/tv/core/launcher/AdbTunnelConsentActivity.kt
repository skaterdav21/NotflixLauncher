package com.nuvio.tv.core.launcher

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle

/**
 * Shows Android's one-time "Connection request" for [AdbTunnelVpnService], then starts it. Draws nothing itself.
 * Not exported: only the setup may open the tunnel.
 */
class AdbTunnelConsentActivity : Activity() {
    override fun getResources(): android.content.res.Resources = com.nuvio.tv.core.util.LanguagePacks.attach(this, super.getResources())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val consent = runCatching { VpnService.prepare(this) }.getOrNull()
        if (consent == null) onActivityResult(REQUEST, RESULT_OK, null)
        else runCatching { startActivityForResult(consent, REQUEST) }.onFailure { finish() }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQUEST && resultCode == RESULT_OK) {
            runCatching { startService(Intent(this, AdbTunnelVpnService::class.java)) }
        } else {
            declined = true
        }
        finish()
    }

    companion object {
        private const val REQUEST = 41
        /** The user said no to the prompt during this setup run. */
        @Volatile var declined = false
    }
}
