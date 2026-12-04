package com.adraid.app;

/** Minimal DNS / IPv4 / UDP packet helpers for the DNS-only tunnel. */
final class Dns {
    private Dns() {}

    static final class Question {
        String name;
        int type;
        int end; // offset just past the question section
    }

    static int u16(byte[] b, int o) { return ((b[o] & 0xff) << 8) | (b[o + 1] & 0xff); }

    /** Parses the first question of a DNS query, or null if malformed. */
    static Question parse(byte[] dns) {
        if (dns.length < 17 || u16(dns, 4) < 1) return null;
        StringBuilder sb = new StringBuilder();
        int p = 12;
        while (p < dns.length) {
            int len = dns[p] & 0xff;
            if (len == 0) { p++; break; }
            if ((len & 0xc0) != 0 || p + 1 + len > dns.length) return null; // no compression in questions
            if (sb.length() > 0) sb.append('.');
            for (int i = 0; i < len; i++) sb.append((char) (dns[p + 1 + i] & 0xff));
            p += 1 + len;
        }
        if (p + 4 > dns.length) return null;
        Question q = new Question();
        q.name = sb.toString();
        q.type = u16(dns, p);
        q.end = p + 4;
        return q;
    }

    /** Answer for a blocked name: 0.0.0.0 / :: for A / AAAA, empty for other types. */
    static byte[] blockedAnswer(byte[] query, Question q) {
        int rdlen = q.type == 1 ? 4 : q.type == 28 ? 16 : 0;
        int answerLen = rdlen > 0 ? 12 + rdlen : 0;
        byte[] r = new byte[q.end + answerLen];
        System.arraycopy(query, 0, r, 0, q.end);
        r[2] = (byte) (0x80 | (query[2] & 0x79)); // QR=1, keep opcode + RD
        r[3] = (byte) 0x80;                         // RA=1, NOERROR
        r[4] = 0; r[5] = 1;                         // QDCOUNT
        r[6] = 0; r[7] = (byte) (rdlen > 0 ? 1 : 0); // ANCOUNT
        r[8] = r[9] = r[10] = r[11] = 0;            // NSCOUNT, ARCOUNT
        if (rdlen > 0) {
            int p = q.end;
            r[p++] = (byte) 0xc0; r[p++] = 12;          // name -> question
            r[p++] = 0; r[p++] = (byte) q.type;         // type
            r[p++] = 0; r[p++] = 1;                     // class IN
            r[p++] = 0; r[p++] = 0; r[p++] = 0x01; r[p++] = 0x2c; // TTL 300
            r[p++] = 0; r[p++] = (byte) rdlen;          // rdata all zeros
        }
        return r;
    }

    /** Wraps a UDP payload in an IPv4 packet. */
    static byte[] ipv4Udp(byte[] payload, byte[] srcIp, int srcPort, byte[] dstIp, int dstPort) {
        int total = 28 + payload.length;
        byte[] p = new byte[total];
        p[0] = 0x45;
        p[2] = (byte) (total >> 8); p[3] = (byte) total;
        p[6] = 0x40; // don't fragment
        p[8] = 64;   // TTL
        p[9] = 17;   // UDP
        System.arraycopy(srcIp, 0, p, 12, 4);
        System.arraycopy(dstIp, 0, p, 16, 4);
        int sum = 0;
        for (int i = 0; i < 20; i += 2) sum += u16(p, i);
        while ((sum >> 16) != 0) sum = (sum & 0xffff) + (sum >> 16);
        sum = ~sum & 0xffff;
        p[10] = (byte) (sum >> 8); p[11] = (byte) sum;
        p[20] = (byte) (srcPort >> 8); p[21] = (byte) srcPort;
        p[22] = (byte) (dstPort >> 8); p[23] = (byte) dstPort;
        int udpLen = 8 + payload.length;
        p[24] = (byte) (udpLen >> 8); p[25] = (byte) udpLen;
        // UDP checksum 0 = "not computed", valid for IPv4
        System.arraycopy(payload, 0, p, 28, payload.length);
        return p;
    }
}
