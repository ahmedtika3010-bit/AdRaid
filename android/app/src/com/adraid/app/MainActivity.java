package com.adraid.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int BG = Color.rgb(24, 24, 28), CARD = Color.rgb(34, 34, 40),
            LIME = Color.rgb(182, 255, 59), RED = Color.rgb(255, 59, 48), MUTED = Color.rgb(154, 154, 163);
    private static final int REQ_VPN = 1;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView status, stats, listInfo, warning, logEmpty;
    private LinearLayout logList;
    private Button toggle, update, filterBtn;
    private boolean onlyBlocked;
    private int shownLogVersion = -1;

    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); handler.postDelayed(this, 1000); }
    };

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackground(round(CARD, 12));
        return b;
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setPadding(dp(20), dp(28), dp(20), dp(28));
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        root.addView(logo, new LinearLayout.LayoutParams(dp(96), dp(96)));

        TextView title = text("AdRaid", 30, LIME);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);
        root.addView(text("مبيد الإعلانات للموبايل", 15, MUTED));

        status = text("", 17, Color.WHITE);
        status.setPadding(0, dp(18), 0, dp(10));
        root.addView(status);

        toggle = new Button(this);
        toggle.setAllCaps(false);
        toggle.setTextSize(20);
        toggle.setTypeface(Typeface.DEFAULT_BOLD);
        toggle.setOnClickListener(v -> onToggle());
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(220), dp(64));
        tp.bottomMargin = dp(16);
        root.addView(toggle, tp);

        stats = text("", 15, Color.WHITE);
        stats.setBackground(round(CARD, 14));
        stats.setPadding(dp(14), dp(14), dp(14), dp(14));
        root.addView(stats, fullWidth(12));

        warning = text("", 14, Color.BLACK);
        warning.setBackground(round(Color.rgb(255, 204, 0), 12));
        warning.setPadding(dp(12), dp(12), dp(12), dp(12));
        warning.setOnClickListener(v -> openSettings(Settings.ACTION_WIRELESS_SETTINGS));
        root.addView(warning, fullWidth(12));

        update = button("تحديث قائمة الإعلانات");
        update.setOnClickListener(v -> onUpdate());
        root.addView(update, fullWidth(8));

        Button always = button("خليه يشتغل دايمًا (Always-on VPN)");
        always.setOnClickListener(v -> {
            Toast.makeText(this, "اختار AdRaid وفعّل Always-on VPN", Toast.LENGTH_LONG).show();
            openSettings(Settings.ACTION_VPN_SETTINGS);
        });
        root.addView(always, fullWidth(8));

        listInfo = text("", 12, MUTED);
        root.addView(listInfo, fullWidth(16));

        TextView logTitle = text("سجل الطلبات", 17, LIME);
        logTitle.setTypeface(Typeface.DEFAULT_BOLD);
        logTitle.setGravity(Gravity.START);
        root.addView(logTitle, fullWidth(4));
        TextView hint = text("تطبيق بيجيب إعلانات؟ افتحه شوية وارجع هنا. الدومينات اللي فوق خالص هي اللي سأل عليها دلوقتي. "
                + "دوس على أي دومين عشان تحجبه، أو تسمح بيه لو حاجة باظت.\n✕ = اتحجب   ✓ = عدّى", 13, MUTED);
        hint.setGravity(Gravity.START);
        root.addView(hint, fullWidth(8));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        filterBtn = button("");
        filterBtn.setOnClickListener(v -> { onlyBlocked = !onlyBlocked; shownLogVersion = -1; refresh(); });
        Button share = button("ابعت السجل");
        share.setOnClickListener(v -> shareLog());
        Button clear = button("امسح السجل");
        clear.setOnClickListener(v -> {
            synchronized (AdRaidVpnService.log) { AdRaidVpnService.log.clear(); AdRaidVpnService.logVersion++; }
            refresh();
        });
        for (Button b : new Button[]{filterBtn, share, clear}) {
            b.setTextSize(13);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            lp.setMarginEnd(dp(6));
            tools.addView(b, lp);
        }
        root.addView(tools, fullWidth(8));

        logEmpty = text("لسه مفيش طلبات. شغّل AdRaid وافتح أي تطبيق.", 13, MUTED);
        root.addView(logEmpty, fullWidth(0));
        logList = new LinearLayout(this);
        logList.setOrientation(LinearLayout.VERTICAL);
        root.addView(logList, fullWidth(0));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        scroll.addView(root);
        setContentView(scroll);

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2);
        new Thread(() -> { if (Blocklist.size() == 0) Blocklist.load(this); }).start();
    }

    private LinearLayout.LayoutParams fullWidth(int bottomMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(bottomMarginDp);
        return lp;
    }

    private void openSettings(String action) {
        try { startActivity(new Intent(action)); } catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    private void onToggle() {
        if (AdRaidVpnService.running) {
            startService(new Intent(this, AdRaidVpnService.class).setAction(AdRaidVpnService.ACTION_STOP));
            return;
        }
        Intent consent = VpnService.prepare(this);
        if (consent != null) startActivityForResult(consent, REQ_VPN);
        else onActivityResult(REQ_VPN, RESULT_OK, null);
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        if (req != REQ_VPN) return;
        if (result == RESULT_OK) {
            startService(new Intent(this, AdRaidVpnService.class).setAction(AdRaidVpnService.ACTION_START));
        } else {
            Toast.makeText(this, "لازم توافق على طلب الـVPN عشان AdRaid يشتغل", Toast.LENGTH_LONG).show();
        }
    }

    private void onUpdate() {
        update.setEnabled(false);
        update.setText("بيحمّل القائمة...");
        new Thread(() -> {
            String msg;
            try {
                msg = "اتحدّث ✓ — " + Blocklist.download(this) + " دومين";
            } catch (Exception e) {
                msg = "فشل التحديث، اتأكد من النت وجرب تاني";
            }
            final String m = msg;
            runOnUiThread(() -> {
                update.setEnabled(true);
                update.setText("تحديث قائمة الإعلانات");
                Toast.makeText(this, m, Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    private boolean strictPrivateDns() {
        try {
            return "hostname".equals(Settings.Global.getString(getContentResolver(), "private_dns_mode"));
        } catch (Exception e) {
            return false;
        }
    }

    private void refresh() {
        boolean on = AdRaidVpnService.running;
        status.setText(on ? "شغّال — بيرش الإعلانات في كل التطبيقات 🪳💨" : "متوقف");
        status.setTextColor(on ? LIME : MUTED);
        toggle.setText(on ? "وقّف الإبادة" : "ابدأ الإبادة");
        toggle.setTextColor(on ? Color.WHITE : BG);
        toggle.setBackground(round(on ? RED : LIME, 32));

        int q = AdRaidVpnService.queries.get(), b = AdRaidVpnService.blocked.get();
        int pct = q == 0 ? 0 : Math.round(b * 100f / q);
        String fixed = CfRescue.rescued > 0 ? "\nمواقع محجوبة من مزوّد النت واتصلّحت: " + CfRescue.rescued : "";
        stats.setText("إعلانات اتمنعت: " + b + "\nكل الطلبات: " + q + "   (" + pct + "% كانت إعلانات)" + fixed);

        String err = AdRaidVpnService.lastError;
        if (strictPrivateDns()) {
            warning.setText("⚠️ الـPrivate DNS متظبط على سيرفر معيّن، وده بيخلي الإعلانات تعدّي من AdRaid.\nاضغط هنا ← Private DNS ← اختار Off أو Automatic.");
            warning.setVisibility(View.VISIBLE);
        } else if (err != null && !on) {
            warning.setText("حصلت مشكلة: " + err);
            warning.setVisibility(View.VISIBLE);
        } else {
            warning.setVisibility(View.GONE);
        }

        String when = Blocklist.hasDownloadedList(this)
                ? "آخر تحديث: " + DateFormat.format("yyyy/MM/dd HH:mm", Blocklist.downloadedAt(this))
                : "القائمة الكاملة لسه متحمّلتش (هتتحمل أول ما تشغّل)";
        listInfo.setText("في القائمة " + Blocklist.size() + " دومين إعلانات — " + when);

        String mine = Blocklist.userBlockCount() + Blocklist.userAllowCount() > 0
                ? "\nحجبت بإيدك " + Blocklist.userBlockCount() + "، وسمحت بـ " + Blocklist.userAllowCount() : "";
        listInfo.setText(listInfo.getText() + mine);
        filterBtn.setText(onlyBlocked ? "اعرض الكل" : "المحجوب بس");
        renderLog();
    }

    private void renderLog() {
        if (shownLogVersion == AdRaidVpnService.logVersion) return;
        shownLogVersion = AdRaidVpnService.logVersion;
        logList.removeAllViews();
        int shown = 0;
        synchronized (AdRaidVpnService.log) {
            for (AdRaidVpnService.Entry e : AdRaidVpnService.log) {
                if (onlyBlocked && !e.blocked) continue;
                logList.addView(logRow(e.name, e.blocked, e.hits), fullWidth(4));
                if (++shown >= 120) break;
            }
        }
        logEmpty.setVisibility(shown == 0 ? View.VISIBLE : View.GONE);
    }

    private TextView logRow(String name, boolean isBlocked, int hits) {
        TextView t = text((isBlocked ? "✕  " : "✓  ") + name + (hits > 1 ? "   ×" + hits : ""), 14,
                isBlocked ? Color.rgb(255, 120, 110) : Color.WHITE);
        t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        t.setTextDirection(View.TEXT_DIRECTION_LTR);
        t.setTypeface(Typeface.MONOSPACE);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        t.setBackground(round(CARD, 10));
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        t.setOnClickListener(v -> onLogTap(name));
        return t;
    }

    private void onLogTap(String name) {
        final boolean isBlocked = Blocklist.isBlocked(name);
        final String root = Blocklist.rootOf(name);
        final java.util.List<String> labels = new java.util.ArrayList<>();
        final java.util.List<Runnable> actions = new java.util.ArrayList<>();
        if (isBlocked) {
            labels.add("✓ اسمح بـ " + name + " (لو حاجة باظت)");
            actions.add(() -> { Blocklist.userAllow(this, name); afterChange("اتسمح بيه ✓"); });
        } else {
            labels.add("✕ احجب " + name);
            actions.add(() -> { Blocklist.userBlock(this, name); afterChange("اتحجب ✓"); });
            if (!root.equals(name)) {
                labels.add("✕ احجب الدومين كله: " + root);
                actions.add(() -> { Blocklist.userBlock(this, root); afterChange("اتحجب ✓"); });
            }
        }
        labels.add("انسخ الاسم");
        actions.add(() -> {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            cm.setPrimaryClip(ClipData.newPlainText("domain", name));
            Toast.makeText(this, "اتنسخ", Toast.LENGTH_SHORT).show();
        });
        new AlertDialog.Builder(this)
                .setTitle(name)
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void afterChange(String msg) {
        synchronized (AdRaidVpnService.log) {
            for (AdRaidVpnService.Entry e : AdRaidVpnService.log) e.blocked = Blocklist.isBlocked(e.name);
            AdRaidVpnService.logVersion++;
        }
        refresh();
        Toast.makeText(this, msg + "\nاقفل التطبيق التاني خالص وافتحه، عشان ينسى العنوان القديم.", Toast.LENGTH_LONG).show();
    }

    private void shareLog() {
        StringBuilder sb = new StringBuilder("AdRaid log\n");
        synchronized (AdRaidVpnService.log) {
            for (AdRaidVpnService.Entry e : AdRaidVpnService.log)
                sb.append(e.blocked ? "x " : "ok ").append(e.name).append(e.hits > 1 ? " x" + e.hits : "").append('\n');
        }
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, sb.toString());
        startActivity(Intent.createChooser(send, "ابعت السجل"));
    }

    @Override protected void onResume() { super.onResume(); handler.post(tick); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(tick); }
}
