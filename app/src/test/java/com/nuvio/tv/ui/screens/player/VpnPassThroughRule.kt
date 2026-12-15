package com.nuvio.tv.ui.screens.player

import com.nuvio.vpn.android.VpnHttpClient
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import okhttp3.OkHttpClient
import org.junit.rules.ExternalResource

/** Host tests have no app VPN layer, so [VpnHttpClient.wrap] hands each call straight to the client it wraps. */
class VpnPassThroughRule : ExternalResource() {
    override fun before() {
        mockkStatic(VpnHttpClient::class)
        every { VpnHttpClient.wrap(any()) } answers {
            val client = firstArg<OkHttpClient>()
            mockk<VpnHttpClient> { every { newCall(any()) } answers { client.newCall(firstArg()) } }
        }
    }

    override fun after() = unmockkStatic(VpnHttpClient::class)
}
