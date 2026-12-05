package com.adraid.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Local "VPN" that only captures DNS. Every app's DNS lookups go to a fake
 * server inside the tunnel; ad domains get 0.0.0.0, everything else is
 * forwarded to the real DNS server. No other traffic touches the tunnel.
 */
public class AdRaidVpnService extends VpnService implements Runnable {
    static final String ACTION_START = "com.adraid.app.START";
    static final String ACTION_STOP = "com.adraid.app.STOP";
    private static final String TAG = "AdRaid";
    private static final String CHANNEL = "adraid";
    private static final String VPN_ADDR = "10.111.222.1";
    private static final byte[] DNS_IP = {10, 111, (byte) 222, 2};
    private static final String DNS_ADDR = "10.111.222.2";

    static volatile boolean running;
    static volatile String lastError;
    static final AtomicInteger queries = new AtomicInteger();
    static final AtomicInteger blocked = new AtomicInteger();
    /** One line of the request log the app shows (newest first, one per domain). */
    static final class Entry {
        final String name;
        boolean blocked;
        int hits;
        long time;
        Entry(String name) { this.name = name; }
    }
    static final LinkedList<Entry> log = new LinkedList<>();
    static volatile int logVersion;
    private static final int LOG_MAX = 200;

    private ParcelFileDescriptor tun;
    private FileOutputStream out;
    private Thread thread;
    private ExecutorService pool;
    private volatile List<InetAddress> upstreams = new ArrayList<>();
    private ConnectivityManager.NetworkCallback netCallback;
    private final CfRescue rescue = new CfRescue(s -> protect(s));

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopVpn();
            stopSelf();
            return START_NOT_STICKY;
        }
        startVpn();
        return START_STICKY;
    }

    private synchronized void startVpn() {
        if (running) return;
        lastError = null;
        goForeground();
        new Thread(() -> {
            Blocklist.load(this);
            if (Blocklist.isStale(this)) {
                try { Blocklist.download(this); } catch (IOException e) { Log.w(TAG, "list download failed", e); }
            }
        }, "AdRaid-list").start();

        watchNetwork();
        Builder b = new Builder()
                .setSession("AdRaid")
                .addAddress(VPN_ADDR, 24)
                .addDnsServer(DNS_ADDR)
                .addRoute(DNS_ADDR, 32)
                .setBlocking(true)
                .setConfigureIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        try { b.addDisallowedApplication(getPackageName()); } catch (Exception ignored) {}
        if (Build.VERSION.SDK_INT >= 29) b.setMetered(false);
        try {
            tun = b.establish();
        } catch (Exception e) {
            lastError = "establish: " + e.getMessage();
        }
        if (tun == null) {
            if (lastError == null) lastError = "VPN permission missing";
            stopVpn();
            stopSelf();
            return;
        }
        out = new FileOutputStream(tun.getFileDescriptor());
        pool = Executors.newFixedThreadPool(8);
        running = true;
        thread = new Thread(this, "AdRaid-tun");
        thread.start();
    }

    private void goForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        Notification.Builder nb;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "AdRaid", NotificationManager.IMPORTANCE_LOW));
            nb = new Notification.Builder(this, CHANNEL);
        } else {
            nb = new Notification.Builder(this);
        }
        Intent stop = new Intent(this, AdRaidVpnService.class).setAction(ACTION_STOP);
        Notification n = nb.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("AdRaid شغال 🪳💨")
                .setContentText("بيرش الإعلانات في كل التطبيقات")
                .setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .addAction(new Notification.Action.Builder(null, "وقّف",
                        PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_IMMUTABLE)).build())
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED);
            else startForeground(1, n);
        } catch (Exception e) {
            // The VPN keeps the service alive anyway; the notification is a nicety.
            Log.w(TAG, "startForeground failed", e);
        }
    }

    /** Tracks the real network's DNS servers (our own app bypasses the tunnel). */
    private void watchNetwork() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        setUpstreams(null);
        try {
            Network active = cm.getActiveNetwork();
            if (active != null) setUpstreams(cm.getLinkProperties(active));
        } catch (Exception ignored) {}
        netCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onLinkPropertiesChanged(Network network, LinkProperties lp) { setUpstreams(lp); }
            @Override public void onLost(Network network) { setUpstreams(null); }
        };
        try { cm.registerDefaultNetworkCallback(netCallback); } catch (Exception ignored) {}
    }

    private void setUpstreams(LinkProperties lp) {
        List<InetAddress> list = new ArrayList<>();
        if (lp != null) {
            for (InetAddress a : lp.getDnsServers()) {
                if (!a.getHostAddress().startsWith("10.111.222.")) list.add(a);
            }
        }
        try {
            list.add(InetAddress.getByAddress(new byte[]{1, 1, 1, 1}));
            list.add(InetAddress.getByAddress(new byte[]{8, 8, 8, 8}));
        } catch (Exception ignored) {}
        upstreams = list;
    }

    @Override
    public void run() {
        byte[] buf = new byte[32767];
        try (FileInputStream in = new FileInputStream(tun.getFileDescriptor())) {
            while (running) {
                int n = in.read(buf);
                if (n <= 0) continue;
                handle(Arrays.copyOf(buf, n));
            }
        } catch (IOException e) {
            if (running) { lastError = "tunnel: " + e.getMessage(); Log.w(TAG, "tunnel closed", e); }
        }
    }

    private void handle(byte[] p) {
        if (p.length < 28 || (p[0] >> 4 & 0xf) != 4 || p[9] != 17) return;
        int ihl = (p[0] & 0xf) * 4;
        if (p.length < ihl + 8 || Dns.u16(p, ihl + 2) != 53) return;
        final byte[] clientIp = Arrays.copyOfRange(p, 12, 16);
        final int clientPort = Dns.u16(p, ihl);
        final byte[] query = Arrays.copyOfRange(p, ihl + 8, p.length);
        Dns.Question q = Dns.parse(query);
        queries.incrementAndGet();
        boolean isBlocked = q != null && Blocklist.isBlocked(q.name);
        if (q != null && !q.name.isEmpty()) record(q.name.toLowerCase(java.util.Locale.ROOT), isBlocked);
        if (isBlocked) {
            blocked.incrementAndGet();
            write(Dns.ipv4Udp(Dns.blockedAnswer(query, q), DNS_IP, 53, clientIp, clientPort));
            return;
        }
        ExecutorService ex = pool;
        if (ex == null) return;
        try {
            ex.execute(() -> forward(query, clientIp, clientPort));
        } catch (Exception ignored) {}
    }

    private static void record(String name, boolean isBlocked) {
        synchronized (log) {
            Entry e = null;
            for (java.util.Iterator<Entry> it = log.iterator(); it.hasNext(); ) {
                Entry x = it.next();
                if (x.name.equals(name)) { e = x; it.remove(); break; }
            }
            if (e == null) e = new Entry(name);
            e.blocked = isBlocked;
            e.hits++;
            e.time = System.currentTimeMillis();
            log.addFirst(e);
            while (log.size() > LOG_MAX) log.removeLast();
            logVersion++;
        }
    }

    private void forward(byte[] query, byte[] clientIp, int clientPort) {
        for (InetAddress server : upstreams) {
            try (DatagramSocket s = new DatagramSocket()) {
                protect(s);
                s.setSoTimeout(3000);
                s.send(new DatagramPacket(query, query.length, server, 53));
                byte[] buf = new byte[4096];
                DatagramPacket resp = new DatagramPacket(buf, buf.length);
                s.receive(resp);
                byte[] answer = Arrays.copyOf(buf, resp.getLength());
                rescue.fix(answer); // swap Cloudflare IPs this network can't reach
                write(Dns.ipv4Udp(answer, DNS_IP, 53, clientIp, clientPort));
                return;
            } catch (IOException ignored) {
                // try the next server
            }
        }
    }

    private void write(byte[] packet) {
        FileOutputStream o = out;
        if (o == null) return;
        synchronized (this) {
            try { o.write(packet); } catch (IOException ignored) {}
        }
    }

    private synchronized void stopVpn() {
        running = false;
        if (netCallback != null) {
            try { getSystemService(ConnectivityManager.class).unregisterNetworkCallback(netCallback); } catch (Exception ignored) {}
            netCallback = null;
        }
        if (pool != null) { pool.shutdownNow(); pool = null; }
        try { if (tun != null) tun.close(); } catch (IOException ignored) {}
        tun = null;
        out = null;
        if (thread != null) { thread.interrupt(); thread = null; }
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
    }

    @Override
    public void onRevoke() {
        stopVpn();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        stopVpn();
        super.onDestroy();
    }
}
