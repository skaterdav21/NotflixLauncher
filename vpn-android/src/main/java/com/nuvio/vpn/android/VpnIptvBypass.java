package com.nuvio.vpn.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.VpnService;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URI;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.net.SocketFactory;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Response;

/**
 * Fork: "Live TV outside the VPN". Per-device choice to let the IPTV provider's traffic (channels,
 * guide, On Demand, catch-up) skip the app's VPN, for providers that turn VPN addresses away.
 * Everything else keeps following the VPN setting.
 *
 * The provider's servers are learned as the app uses them: Live TV and On Demand register every
 * address they open (and where those redirect to), and requests to those addresses then connect
 * directly in every VPN mode. In the HTTP modes that means no playback proxy; in Full app mode the
 * connection is marked as outside the tunnel (Android lets the app that owns the VPN do that).
 */
public final class VpnIptvBypass {
    private static final String PREFS = "nuvio_vpn_home_bypass";
    private static final String ENABLED = "iptv_outside_vpn";
    private static final int MAX_HOSTS = 512;

    private static final Set<String> hosts = ConcurrentHashMap.newKeySet();
    private static final Map<OkHttpClient, OkHttpClient> outsideClients = new WeakHashMap<>();
    private static volatile Boolean on;

    /** Only its protect() is used, which needs nothing from a running service. */
    private static volatile VpnService marker;

    private VpnIptvBypass() { }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized boolean enabled(Context context) {
        try {
            boolean value = prefs(context).getBoolean(ENABLED, false);
            on = value;
            return value;
        } catch (RuntimeException unavailable) { return false; }
    }

    /** Called on a worker. Persists, then has every VPN client and open player pick the change up. */
    public static boolean setEnabled(Context context, boolean value) {
        synchronized (VpnIptvBypass.class) {
            try {
                SharedPreferences prefs = prefs(context);
                boolean previous = prefs.getBoolean(ENABLED, false);
                if (previous == value) { on = value; return true; }
                if (!prefs.edit().putBoolean(ENABLED, value).commit()) {
                    prefs.edit().putBoolean(ENABLED, previous).commit();
                    return false;
                }
                on = value;
            } catch (RuntimeException unavailable) { return false; }
        }
        VpnHttpClient.invalidate();
        VpnPlaybackProtection.publishSelectionChange();
        return true;
    }

    /** The saved choice, read once from the app's preferences. Off until the app has started. */
    static boolean isOn() {
        Boolean value = on;
        if (value != null) return value;
        try { return enabled(VpnPlaybackProtection.application()); }
        catch (IOException | RuntimeException notStarted) { return false; }
    }

    /** Remember the server of an IPTV address (a URL or a bare host). Does nothing while the setting is off. */
    public static void register(String address) {
        if (address == null || !isOn()) return;
        String host = hostOf(address);
        if (host == null || host.isEmpty()) return;
        if (hosts.size() >= MAX_HOSTS && !hosts.contains(host)) hosts.clear();
        hosts.add(host);
    }

    static boolean covers(String host) {
        return host != null && isOn() && hosts.contains(host.toLowerCase(Locale.ROOT));
    }

    static boolean covers(URI uri) { return uri != null && covers(uri.getHost()); }

    static boolean coversUrl(String address) {
        if (address == null || !isOn()) return false;
        return covers(hostOf(address));
    }

    private static String hostOf(String address) {
        String text = address.trim();
        if (!text.contains("://")) return text.toLowerCase(Locale.ROOT);
        HttpUrl parsed = HttpUrl.parse(text);
        if (parsed != null) return parsed.host().toLowerCase(Locale.ROOT);
        try {
            String host = new URI(text).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (Exception unparsable) { return null; }
    }

    /**
     * [baseline] with its own TLS, headers and timeouts, connecting directly: no playback proxy,
     * and its sockets outside a Full app tunnel. Redirects it follows are remembered as IPTV too,
     * so the follow-up requests (stream segments on another server) skip the VPN as well.
     */
    static synchronized OkHttpClient outside(OkHttpClient baseline) {
        OkHttpClient client = outsideClients.get(baseline);
        if (client != null) return client;
        OkHttpClient.Builder builder = baseline.newBuilder()
                .proxy(Proxy.NO_PROXY)
                .socketFactory(socketFactory(baseline.socketFactory()));
        builder.networkInterceptors().add(chain -> {
            Response response = chain.proceed(chain.request());
            if (response.isRedirect()) {
                String location = response.header("Location");
                if (location != null) {
                    HttpUrl next = chain.request().url().resolve(location);
                    if (next != null) register(next.host());
                }
            }
            return response;
        });
        client = builder.build();
        outsideClients.put(baseline, client);
        return client;
    }

    static synchronized void invalidate() {
        for (OkHttpClient client : outsideClients.values()) client.connectionPool().evictAll();
        outsideClients.clear();
    }

    /**
     * For an IPTV client the VPN wrapper doesn't carry (On Demand's catalog and title lookups): its
     * sockets skip a Full app tunnel while the setting is on. In the HTTP modes it already goes direct.
     */
    public static SocketFactory socketFactoryWhenOn(SocketFactory base) {
        SocketFactory outside = socketFactory(base);
        return new SocketFactory() {
            private SocketFactory pick() { return isOn() ? outside : base; }
            @Override public Socket createSocket() throws IOException { return pick().createSocket(); }
            @Override public Socket createSocket(String host, int port) throws IOException { return pick().createSocket(host, port); }
            @Override public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
                return pick().createSocket(host, port, localHost, localPort);
            }
            @Override public Socket createSocket(InetAddress host, int port) throws IOException { return pick().createSocket(host, port); }
            @Override public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
                return pick().createSocket(address, port, localAddress, localPort);
            }
        };
    }

    /** Sockets marked outside the app's VPN. With no VPN of ours running the mark is refused and nothing changes. */
    static SocketFactory socketFactory(SocketFactory base) {
        return new SocketFactory() {
            @Override public Socket createSocket() throws IOException { return outsideSocket(base.createSocket(), null); }
            @Override public Socket createSocket(String host, int port) throws IOException {
                Socket socket = outsideSocket(base.createSocket(), null);
                socket.connect(new InetSocketAddress(host, port));
                return socket;
            }
            @Override public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
                Socket socket = outsideSocket(base.createSocket(), new InetSocketAddress(localHost, localPort));
                socket.connect(new InetSocketAddress(host, port));
                return socket;
            }
            @Override public Socket createSocket(InetAddress host, int port) throws IOException {
                Socket socket = outsideSocket(base.createSocket(), null);
                socket.connect(new InetSocketAddress(host, port));
                return socket;
            }
            @Override public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
                Socket socket = outsideSocket(base.createSocket(), new InetSocketAddress(localAddress, localPort));
                socket.connect(new InetSocketAddress(address, port));
                return socket;
            }
        };
    }

    /** The socket needs to exist on the system side before it can be marked, so it is bound first. */
    private static Socket outsideSocket(Socket socket, InetSocketAddress local) {
        try {
            socket.bind(local);
            VpnService service = marker;
            if (service == null) {
                service = new VpnService();
                marker = service;
            }
            service.protect(socket);
        } catch (IOException | RuntimeException refused) {
            // Not ours to mark (no Full app VPN running): the connection goes out as it always did.
        }
        return socket;
    }

    /** For tests: forget the learned servers and the cached setting. */
    static void resetForTest() {
        hosts.clear();
        on = null;
        invalidate();
    }

    static Set<String> hostsForTest() { return Collections.unmodifiableSet(hosts); }
}
