package com.nuvio.vpn.android;

import static org.junit.Assert.*;

import android.content.Context;
import com.nuvio.vpn.core.ProtectionMode;
import com.nuvio.vpn.core.StreamRoutePolicy;
import com.nuvio.vpn.core.VpnPreferences;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** Fork: "Live TV outside the VPN" (VpnIptvBypass) with the VPN on and no tunnel to reach. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class VpnIptvBypassTest {
    private static final String PROVIDER = "iptv.fixture.test";
    private static final String CDN = "cdn.fixture.test";
    private static final String OTHER = "addon.fixture.test";

    private Context context;
    private ServerSocket server;
    private Thread serving;
    private OkHttpClient baseline;

    /** A fresh settings file each time: AtomicFile can't replace an existing one on a Windows build machine. */
    private void saveSettings(VpnPreferences value) throws IOException {
        for (String name : new String[] {"vpn-settings-v2", "vpn-settings-v2.bak", "vpn-scope-v1", "vpn-scope-v1.bak"})
            new java.io.File(context.getNoBackupFilesDir(), name).delete();
        new AndroidVpnSettings(context).save(value);
    }

    @Before public void setUp() throws Exception {
        context = RuntimeEnvironment.getApplication();
        VpnIptvBypass.resetForTest();
        VpnPlaybackProtection.initialize(context);
        VpnPlaybackProtection.setActiveUserProfile(1);
        // HTTP-only protection with a profile that isn't saved: anything that needs the tunnel is refused.
        saveSettings(new VpnPreferences(ProtectionMode.HTTP_ONLY, "0f6a3c1e-2b4d-4e8f-9a7b-5c6d7e8f9a0b"));
        assertEquals(ProtectionMode.HTTP_ONLY, VpnPlaybackProtection.settings().getMode());
        server = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
        serving = new Thread(this::serve);
        serving.setDaemon(true);
        serving.start();
        // Every fixture name is this machine, so a direct connection reaches the little server.
        baseline = new OkHttpClient.Builder()
                .dns(host -> Collections.singletonList(InetAddress.getLoopbackAddress()))
                .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS)
                .build();
    }

    @After public void tearDown() throws Exception {
        server.close();
        VpnIptvBypass.setEnabled(context, false);
        saveSettings(VpnPreferences.defaults());
        VpnPlaybackProtection.settings();
        VpnIptvBypass.resetForTest();
    }

    /** "/redirect" answers 302 to the CDN name; anything else answers 200 "ok". */
    private void serve() {
        while (!server.isClosed()) {
            try (Socket socket = server.accept()) {
                BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                String first = in.readLine();
                String line;
                while ((line = in.readLine()) != null && !line.isEmpty()) { }
                String reply = first != null && first.contains("/redirect")
                        ? "HTTP/1.1 302 Found\r\nLocation: http://" + CDN + ":" + server.getLocalPort() + "/segment\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        : "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok";
                OutputStream out = socket.getOutputStream();
                out.write(reply.getBytes(StandardCharsets.US_ASCII));
                out.flush();
            } catch (IOException closed) { return; }
        }
    }

    private String url(String host, String path) { return "http://" + host + ":" + server.getLocalPort() + path; }

    private String fetch(okhttp3.Call.Factory client, String address) throws IOException {
        try (Response response = client.newCall(new Request.Builder().url(address).build()).execute()) {
            return response.code() + ":" + response.body().string();
        }
    }

    @Test public void offByDefaultAndNothingIsRemembered() {
        assertFalse(VpnIptvBypass.enabled(context));
        VpnIptvBypass.register(url(PROVIDER, "/live"));
        assertTrue(VpnIptvBypass.hostsForTest().isEmpty());
        assertFalse(VpnIptvBypass.covers(URI.create(url(PROVIDER, "/live"))));
    }

    @Test public void withTheSettingOffTheProviderStillNeedsTheVpn() {
        assertThrows(IOException.class, () -> fetch(VpnHttpClient.wrapIptv(baseline), url(PROVIDER, "/live")));
    }

    @Test public void iptvRequestsGoDirectWhileOtherRequestsStillNeedTheVpn() throws Exception {
        assertTrue(VpnIptvBypass.setEnabled(context, true));
        assertEquals("200:ok", fetch(VpnHttpClient.wrapIptv(baseline), url(PROVIDER, "/live")));
        assertTrue(VpnIptvBypass.covers(URI.create(url(PROVIDER, "/x"))));
        // The main player's ordinary client: the provider's server (learned above) goes direct too...
        assertEquals("200:ok", fetch(VpnHttpClient.wrap(baseline), url(PROVIDER, "/movie.mkv")));
        // ...but anything else still follows the VPN, which here can't be reached.
        assertThrows(IOException.class, () -> fetch(VpnHttpClient.wrap(baseline), url(OTHER, "/manifest.json")));
    }

    @Test public void aRedirectFromTheProviderIsRememberedToo() throws Exception {
        assertTrue(VpnIptvBypass.setEnabled(context, true));
        assertEquals("200:ok", fetch(VpnHttpClient.wrapIptv(baseline), url(PROVIDER, "/redirect")));
        assertTrue(VpnIptvBypass.covers(CDN));
        assertEquals("200:ok", fetch(VpnHttpClient.wrap(baseline), url(CDN, "/next-segment")));
    }

    @Test public void playbackGateAndRouteTreatTheProviderAsDirect() throws Exception {
        assertTrue(VpnIptvBypass.setEnabled(context, true));
        VpnIptvBypass.register(url(PROVIDER, "/live"));
        URI provider = URI.create(url(PROVIDER, "/live/1.ts"));
        assertEquals(StreamRoutePolicy.Route.DIRECT, VpnPlaybackProtection.playbackRoute(provider, ProtectionMode.HTTP_ONLY));
        assertEquals(StreamRoutePolicy.Route.TUNNEL,
                VpnPlaybackProtection.playbackRoute(URI.create(url(OTHER, "/a.ts")), ProtectionMode.HTTP_ONLY));
        // The profile can't connect, so only the provider's address passes the gate.
        VpnPlaybackProtection.prepare(context, provider.toString()).get(5, TimeUnit.SECONDS);
        assertThrows(Exception.class, () -> VpnPlaybackProtection.prepare(context, url(OTHER, "/a.ts")).get(5, TimeUnit.SECONDS));
    }

    @Test public void urlConnectionsToTheProviderGoDirect() throws Exception {
        assertTrue(VpnIptvBypass.setEnabled(context, true));
        VpnIptvBypass.register(PROVIDER);
        java.net.HttpURLConnection connection = VpnHttpClient.openConnection(new java.net.URL(url(PROVIDER, "/catchup.ts")), baseline);
        try { assertEquals(200, connection.getResponseCode()); }
        finally { connection.disconnect(); }
    }

    @Test public void turningItOffForgetsNothingButStopsTheBypass() throws Exception {
        assertTrue(VpnIptvBypass.setEnabled(context, true));
        VpnIptvBypass.register(PROVIDER);
        assertTrue(VpnIptvBypass.setEnabled(context, false));
        assertFalse(VpnIptvBypass.covers(PROVIDER));
        assertThrows(IOException.class, () -> fetch(VpnHttpClient.wrap(baseline), url(PROVIDER, "/live")));
    }
}
