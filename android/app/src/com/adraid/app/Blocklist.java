package com.adraid.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Ad/tracker domain set: built-in list (assets) + downloaded list + the user's
 * own block/allow lists, plus regex patterns for rotating domains.
 */
final class Blocklist {
    /**
     * HaGeZi Multi (wildcard "only domains" format): ads, trackers and malware,
     * strong on in-app ad SDKs. Every entry also covers its subdomains.
     */
    static final String REMOTE_URL = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/multi-onlydomains.txt";
    private static final String LIST_FILE = "list-hagezi-multi.txt";
    private static final String LEGACY_FILE = "hosts.txt"; // StevenBlack list from v1.0-1.2
    private static final String USER_BLOCK = "user-block.txt";
    private static final String USER_ALLOW = "user-allow.txt";
    static final long MAX_AGE_MS = 7L * 24 * 3600 * 1000;

    private static volatile Set<String> domains = Collections.emptySet();
    private static volatile Set<String> userBlock = Collections.emptySet();
    private static volatile Set<String> userAllow = Collections.emptySet();
    /** Host regexes for brands that rotate numbered domains (1xlite-11151.pro, agl006.host...). */
    private static volatile Pattern patterns;

    private Blocklist() {}

    static int size() { return domains.size() + userBlock.size(); }

    static boolean hasDownloadedList(Context c) { return new File(c.getFilesDir(), LIST_FILE).length() > 0; }

    static long downloadedAt(Context c) { return new File(c.getFilesDir(), LIST_FILE).lastModified(); }

    static boolean isStale(Context c) {
        return !hasDownloadedList(c) || System.currentTimeMillis() - downloadedAt(c) > MAX_AGE_MS;
    }

    static synchronized void load(Context c) {
        new File(c.getFilesDir(), LEGACY_FILE).delete();
        HashSet<String> set = new HashSet<>(250_000);
        try (InputStream in = c.getAssets().open("ad-domains.txt")) {
            read(new BufferedReader(new InputStreamReader(in, "UTF-8")), set);
        } catch (IOException ignored) {}
        File f = new File(c.getFilesDir(), LIST_FILE);
        if (f.exists()) {
            try (BufferedReader r = new BufferedReader(new FileReader(f))) {
                read(r, set);
            } catch (IOException ignored) {}
        }
        domains = set;
        userBlock = readUser(c, USER_BLOCK);
        userAllow = readUser(c, USER_ALLOW);

        StringBuilder re = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("ad-patterns.txt"), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                if (re.length() > 0) re.append('|');
                re.append("(?:").append(line).append(')');
            }
        } catch (IOException ignored) {}
        try {
            patterns = re.length() > 0 ? Pattern.compile(re.toString()) : null;
        } catch (RuntimeException e) {
            patterns = null;
        }
    }

    private static void read(BufferedReader r, Set<String> out) throws IOException {
        String line;
        while ((line = r.readLine()) != null) {
            int hash = line.indexOf('#');
            if (hash >= 0) line = line.substring(0, hash);
            line = line.trim();
            if (line.isEmpty()) continue;
            String[] parts = line.split("\\s+");
            // hosts format "0.0.0.0 domain" or plain "domain"
            String d = parts.length >= 2 ? parts[1] : parts[0];
            d = d.toLowerCase(Locale.ROOT);
            if (d.startsWith("*.")) d = d.substring(2);
            if (d.indexOf('.') < 0 || d.equals("localhost") || d.equals("0.0.0.0") || d.endsWith(".localdomain")) continue;
            out.add(d);
        }
    }

    private static Set<String> readUser(Context c, String file) {
        HashSet<String> set = new HashSet<>();
        File f = new File(c.getFilesDir(), file);
        if (f.exists()) {
            try (BufferedReader r = new BufferedReader(new FileReader(f))) {
                read(r, set);
            } catch (IOException ignored) {}
        }
        return set;
    }

    private static void writeUser(Context c, String file, Set<String> set) {
        List<String> sorted = new ArrayList<>(set);
        Collections.sort(sorted);
        StringBuilder sb = new StringBuilder();
        for (String d : sorted) sb.append(d).append('\n');
        try (OutputStream out = new FileOutputStream(new File(c.getFilesDir(), file))) {
            out.write(sb.toString().getBytes("UTF-8"));
        } catch (IOException ignored) {}
    }

    /** The user says: block this domain (and its subdomains). */
    static synchronized void userBlock(Context c, String d) {
        HashSet<String> b = new HashSet<>(userBlock), a = new HashSet<>(userAllow);
        b.add(d);
        a.remove(d);
        userBlock = b;
        userAllow = a;
        writeUser(c, USER_BLOCK, b);
        writeUser(c, USER_ALLOW, a);
    }

    /** The user says: never block this domain (and its subdomains). */
    static synchronized void userAllow(Context c, String d) {
        HashSet<String> b = new HashSet<>(userBlock), a = new HashSet<>(userAllow);
        a.add(d);
        b.remove(d);
        userBlock = b;
        userAllow = a;
        writeUser(c, USER_BLOCK, b);
        writeUser(c, USER_ALLOW, a);
    }

    static int userBlockCount() { return userBlock.size(); }

    static int userAllowCount() { return userAllow.size(); }

    /** True if the name or any parent domain (above the bare TLD) is in the set. */
    private static boolean inSet(Set<String> s, String n) {
        if (s.isEmpty()) return false;
        while (true) {
            if (s.contains(n)) return true;
            int dot = n.indexOf('.');
            if (dot < 0 || n.indexOf('.', dot + 1) < 0) return false; // stop before bare TLD
            n = n.substring(dot + 1);
        }
    }

    static boolean isBlocked(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".")) n = n.substring(0, n.length() - 1);
        if (inSet(userAllow, n)) return false;
        if (inSet(userBlock, n)) return true;
        Pattern p = patterns;
        if (p != null && p.matcher(n).find()) return true;
        return inSet(domains, n);
    }

    /** "ads.x.example.com" -> "example.com" ("a.b.com.eg" -> "b.com.eg"). */
    static String rootOf(String host) {
        String[] parts = host.split("\\.");
        if (parts.length <= 2) return host;
        boolean twoPartTld = parts[parts.length - 1].length() == 2
                && parts[parts.length - 2].matches("com|net|org|gov|edu|co|ac");
        int keep = twoPartTld ? 3 : 2;
        if (parts.length <= keep) return host;
        StringBuilder sb = new StringBuilder();
        for (int i = parts.length - keep; i < parts.length; i++) {
            if (sb.length() > 0) sb.append('.');
            sb.append(parts[i]);
        }
        return sb.toString();
    }

    /** Downloads the remote list; returns the number of domains loaded afterwards. */
    static int download(Context c) throws IOException {
        File tmp = new File(c.getFilesDir(), LIST_FILE + ".tmp");
        HttpURLConnection con = (HttpURLConnection) new URL(REMOTE_URL).openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(60000);
        try (InputStream in = con.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[16384];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); total += n; }
            if (total < 500_000) throw new IOException("list too small");
        } finally {
            con.disconnect();
        }
        File dst = new File(c.getFilesDir(), LIST_FILE);
        if (!tmp.renameTo(dst)) throw new IOException("rename failed");
        load(c);
        return size();
    }
}
