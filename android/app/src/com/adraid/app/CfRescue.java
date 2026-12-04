package com.adraid.app;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "Cloudflare rescue": some ISPs can't reach certain Cloudflare IPs (e.g. the
 * cimanow watch gate on 188.114.96.6), while every Cloudflare IP can serve any
 * Cloudflare site. If all Cloudflare IPs in a DNS answer are dead, swap them
 * for one that answers. Pure Java so it can be tested off-device.
 */
final class CfRescue {
    interface SocketProtector { void protect(Socket s); }

    /** Cloudflare's published IPv4 ranges (base, prefix length). */
    private static final long[][] RANGES = {
            {ip(173, 245, 48, 0), 20}, {ip(103, 21, 244, 0), 22}, {ip(103, 22, 200, 0), 22},
            {ip(103, 31, 4, 0), 22}, {ip(141, 101, 64, 0), 18}, {ip(108, 162, 192, 0), 18},
            {ip(190, 93, 240, 0), 20}, {ip(188, 114, 96, 0), 20}, {ip(197, 234, 240, 0), 22},
            {ip(198, 41, 128, 0), 17}, {ip(162, 158, 0, 0), 15}, {ip(104, 16, 0, 0), 13},
            {ip(104, 24, 0, 0), 14}, {ip(172, 64, 0, 0), 13}, {ip(131, 0, 72, 0), 22},
    };
    /** Free-plan proxy IPs known to serve shared-plan sites. */
    private static final byte[][] CANDIDATES = {
            {(byte) 172, 67, 73, (byte) 241}, {104, 26, 10, (byte) 137}, {104, 26, 11, (byte) 137},
            {104, 21, 32, 1}, {(byte) 172, 67, (byte) 128, 1},
    };
    private static final long TTL_MS = 10 * 60 * 1000;
    private static final ConcurrentHashMap<Long, long[]> cache = new ConcurrentHashMap<>(); // ip -> {alive, time}

    static volatile int rescued;
    private final SocketProtector protector;

    CfRescue(SocketProtector protector) { this.protector = protector; }

    private static long ip(int a, int b, int c, int d) { return ((long) a << 24) | (b << 16) | (c << 8) | d; }

    private static long ipOf(byte[] b, int o) {
        return ((long) (b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16) | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
    }

    static boolean isCloudflare(long ip) {
        for (long[] r : RANGES) {
            long mask = (0xffffffffL << (32 - r[1])) & 0xffffffffL;
            if ((ip & mask) == r[0]) return true;
        }
        return false;
    }

    boolean alive(byte[] b, int o) {
        long key = ipOf(b, o);
        long[] c = cache.get(key);
        long now = System.currentTimeMillis();
        if (c != null && now - c[1] < TTL_MS) return c[0] == 1;
        boolean ok = false;
        try (Socket s = new Socket()) {
            if (protector != null) protector.protect(s);
            s.connect(new InetSocketAddress(java.net.InetAddress.getByAddress(new byte[]{b[o], b[o + 1], b[o + 2], b[o + 3]}), 443), 1500);
            ok = true;
        } catch (Exception ignored) {}
        cache.put(key, new long[]{ok ? 1 : 0, now});
        return ok;
    }

    private static int skipName(byte[] m, int p) {
        while (p < m.length) {
            int len = m[p] & 0xff;
            if ((len & 0xc0) == 0xc0) return p + 2;
            if (len == 0) return p + 1;
            p += 1 + len;
        }
        return -1;
    }

    /** Rewrites dead Cloudflare A records in a DNS response in place. Returns true if changed. */
    boolean fix(byte[] m) {
        try {
            if (m.length < 12 || (m[3] & 0x0f) != 0) return false;
            int qd = Dns.u16(m, 4), an = Dns.u16(m, 6);
            if (an == 0) return false;
            int p = 12;
            for (int i = 0; i < qd; i++) { p = skipName(m, p); if (p < 0) return false; p += 4; }
            int[] cfOffsets = new int[an];
            int cfCount = 0;
            boolean anyAlive = false;
            for (int i = 0; i < an && p >= 0 && p + 10 <= m.length; i++) {
                p = skipName(m, p);
                if (p < 0 || p + 10 > m.length) return false;
                int type = Dns.u16(m, p), rdlen = Dns.u16(m, p + 8);
                int rd = p + 10;
                if (type == 1 && rdlen == 4 && rd + 4 <= m.length && isCloudflare(ipOf(m, rd))) {
                    cfOffsets[cfCount++] = rd;
                    if (!anyAlive && alive(m, rd)) anyAlive = true;
                }
                p = rd + rdlen;
            }
            if (cfCount == 0 || anyAlive) return false;
            byte[] good = null;
            for (byte[] c : CANDIDATES) if (alive(c, 0)) { good = c; break; }
            if (good == null) return false;
            for (int i = 0; i < cfCount; i++) System.arraycopy(good, 0, m, cfOffsets[i], 4);
            rescued++;
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
