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
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Ad/tracker domain set: built-in list (assets) + downloaded hosts file. */
final class Blocklist {
    /** Big, well-maintained hosts list (ads + trackers + malware). */
    static final String REMOTE_URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts";
    private static final String HOSTS_FILE = "hosts.txt";

    private static volatile Set<String> domains = Collections.emptySet();
    /** Host regexes for brands that rotate numbered domains (1xlite-11151.pro, agl006.host...). */
    private static volatile Pattern patterns;

    private Blocklist() {}

    static int size() { return domains.size(); }

    static boolean hasDownloadedList(Context c) { return new File(c.getFilesDir(), HOSTS_FILE).length() > 0; }

    static long downloadedAt(Context c) { return new File(c.getFilesDir(), HOSTS_FILE).lastModified(); }

    static synchronized void load(Context c) {
        HashSet<String> set = new HashSet<>(120_000);
        try (InputStream in = c.getAssets().open("ad-domains.txt")) {
            read(new BufferedReader(new InputStreamReader(in, "UTF-8")), set);
        } catch (IOException ignored) {}
        File f = new File(c.getFilesDir(), HOSTS_FILE);
        if (f.exists()) {
            try (BufferedReader r = new BufferedReader(new FileReader(f))) {
                read(r, set);
            } catch (IOException ignored) {}
        }
        domains = set;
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
            if (d.indexOf('.') < 0 || d.equals("localhost") || d.equals("0.0.0.0") || d.endsWith(".localdomain")) continue;
            out.add(d);
        }
    }

    /** True if the name or any parent domain is listed. */
    static boolean isBlocked(String name) {
        Set<String> s = domains;
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".")) n = n.substring(0, n.length() - 1);
        Pattern p = patterns;
        if (p != null && p.matcher(n).find()) return true;
        while (true) {
            if (s.contains(n)) return true;
            int dot = n.indexOf('.');
            if (dot < 0 || n.indexOf('.', dot + 1) < 0) return false; // stop before bare TLD
            n = n.substring(dot + 1);
        }
    }

    /** Downloads the remote list; returns the number of domains loaded afterwards. */
    static int download(Context c) throws IOException {
        File tmp = new File(c.getFilesDir(), HOSTS_FILE + ".tmp");
        HttpURLConnection con = (HttpURLConnection) new URL(REMOTE_URL).openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(30000);
        try (InputStream in = con.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[16384];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); total += n; }
            if (total < 50_000) throw new IOException("list too small");
        } finally {
            con.disconnect();
        }
        File dst = new File(c.getFilesDir(), HOSTS_FILE);
        if (!tmp.renameTo(dst)) throw new IOException("rename failed");
        load(c);
        return size();
    }
}
