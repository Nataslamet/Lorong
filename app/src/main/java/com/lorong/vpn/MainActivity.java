package com.lorong.vpn;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * UI framework murni, gaya Material 3 buatan tangan (tanpa AndroidX).
 * Satu halaman tampil dalam satu waktu: halaman lama dibuang dulu
 * sebelum halaman baru dipasang, tidak pernah dua halaman kelihatan.
 */
public final class MainActivity extends Activity {
    private static final int REQ_VPN = 100;
    private static final int REQ_NOTIF = 101;

    private LinkParser.Store store;
    private SharedPreferences settings;
    private boolean dark;
    private String page = "home";
    private FrameLayout content;
    private LinearLayout bottomBar;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable statusTicker;

    // palet
    private int bg, surface, onSurface, muted, accent, onAccent, outline;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.breadcrumb(this, "MainActivity.onCreate");
        LogBus.init(this);
        store = new LinkParser.Store(this);
        settings = getSharedPreferences("lorong_settings", MODE_PRIVATE);
        dark = settings.getBoolean("dark", true);
        applyPalette();
        buildShell();
        showPage("home");
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF);
        }
        CrashLog.breadcrumb(this, "MainActivity siap");
    }

    @Override
    protected void onResume() {
        super.onResume();
        statusTicker = new Runnable() {
            @Override
            public void run() {
                if ("home".equals(page)) renderHome(false);
                handler.postDelayed(this, 2000);
            }
        };
        handler.postDelayed(statusTicker, 2000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (statusTicker != null) handler.removeCallbacks(statusTicker);
    }

    private void applyPalette() {
        if (dark) {
            bg = Color.rgb(14, 21, 18);
            surface = Color.rgb(27, 38, 33);
            onSurface = Color.rgb(232, 255, 244);
            muted = Color.rgb(164, 184, 174);
            accent = Color.rgb(124, 242, 192);
            onAccent = Color.rgb(6, 42, 29);
            outline = Color.rgb(58, 77, 68);
        } else {
            bg = Color.rgb(244, 250, 246);
            surface = Color.WHITE;
            onSurface = Color.rgb(16, 36, 27);
            muted = Color.rgb(84, 106, 95);
            accent = Color.rgb(11, 107, 74);
            onAccent = Color.WHITE;
            outline = Color.rgb(198, 216, 206);
        }
    }

    private void buildShell() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);

        // header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(18), dp(12), dp(10));
        TextView title = text("Lorong", 26, onSurface, true);
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView sub = text("VPN VLESS / VMess", 13, muted, false);
        header.addView(sub);
        Button themeBtn = smallButton(dark ? "Terang" : "Gelap");
        themeBtn.setOnClickListener(v -> {
            dark = !dark;
            settings.edit().putBoolean("dark", dark).apply();
            applyPalette();
            buildShell();
            showPage(page);
        });
        LinearLayout.LayoutParams themeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        themeLp.leftMargin = dp(10);
        header.addView(themeBtn, themeLp);
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content = new FrameLayout(this);
        content.setBackgroundColor(bg);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(surface);
        bottomBar.setPadding(dp(8), dp(6), dp(8), dp(10));
        String[][] tabs = {
                {"home", "Beranda"}, {"servers", "Server"},
                {"log", "Log"}, {"settings", "Pengaturan"}};
        for (String[] tab : tabs) {
            Button b = new Button(this);
            b.setText(tab[1]);
            b.setAllCaps(false);
            b.setTextSize(14);
            b.setBackgroundColor(Color.TRANSPARENT);
            b.setTag(tab[0]);
            b.setOnClickListener(v -> showPage(tab[0]));
            bottomBar.addView(b, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        refreshTabs();
    }

    private void refreshTabs() {
        for (int i = 0; i < bottomBar.getChildCount(); i++) {
            Button b = (Button) bottomBar.getChildAt(i);
            boolean active = page.equals(b.getTag());
            b.setTextColor(active ? accent : muted);
            b.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    private void showPage(String name) {
        page = name;
        content.removeAllViews();
        refreshTabs();
        switch (name) {
            case "servers": renderServers(); break;
            case "log": renderLog(); break;
            case "settings": renderSettings(); break;
            default: renderHome(true); break;
        }
    }

    private ScrollView scrollPage(LinearLayout inner) {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(20), dp(8), dp(20), dp(24));
        scroll.addView(inner, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.removeAllViews();
        content.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return scroll;
    }

    // ---------------- Beranda ----------------
    private TextView statusText;
    private TextView serverText;
    private TextView ipText;
    private Button connectBtn;

    private void renderHome(boolean rebuild) {
        if (!rebuild && statusText != null) {
            updateHomeStatus();
            return;
        }
        LinearLayout inner = new LinearLayout(this);
        scrollPage(inner);

        LinearLayout card = card();
        statusText = text("", 20, onSurface, true);
        card.addView(statusText);
        serverText = text("", 15, muted, false);
        serverText.setPadding(0, dp(6), 0, 0);
        card.addView(serverText);
        ipText = text("IP publik: belum dicek", 15, muted, false);
        ipText.setPadding(0, dp(6), 0, 0);
        card.addView(ipText);
        inner.addView(card);

        connectBtn = new Button(this);
        connectBtn.setAllCaps(false);
        connectBtn.setTextSize(18);
        connectBtn.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(60));
        btnLp.topMargin = dp(20);
        inner.addView(connectBtn, btnLp);
        connectBtn.setOnClickListener(v -> {
            if (LorongVpnService.running) {
                stopVpn();
            } else {
                startVpnFlow();
            }
            handler.postDelayed(() -> renderHome(false), 600);
        });

        Button ipBtn = secondaryButton("Cek IP publik");
        LinearLayout.LayoutParams ipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ipLp.topMargin = dp(12);
        inner.addView(ipBtn, ipLp);
        ipBtn.setOnClickListener(v -> checkIp());

        TextView note = text(
                "Catatan jujur: ini versi dasar. UDP buat Minecraft belum "
                        + "dijamin tembus, itu dites belakangan satu-satu.",
                13, muted, false);
        note.setPadding(0, dp(18), 0, 0);
        inner.addView(note);

        updateHomeStatus();
    }

    private void updateHomeStatus() {
        if (statusText == null) return;
        LinkParser.Server selected = selectedServer();
        if (LorongVpnService.running) {
            statusText.setText("Tersambung");
            statusText.setTextColor(accent);
            serverText.setText("Server: " + LorongVpnService.runningServer);
            connectBtn.setText("Putuskan");
            connectBtn.setBackground(rounded(outline, 16));
            connectBtn.setTextColor(onSurface);
        } else {
            statusText.setText("Terputus");
            statusText.setTextColor(onSurface);
            serverText.setText(selected == null
                    ? "Belum ada server. Impor link di tab Server."
                    : "Server terpilih: " + selected.name + "\n" + selected.subtitle());
            connectBtn.setText("Sambungkan");
            connectBtn.setBackground(rounded(accent, 16));
            connectBtn.setTextColor(onAccent);
            if (!LorongVpnService.lastError.isEmpty()) {
                serverText.setText(serverText.getText()
                        + "\n\nError terakhir: " + LorongVpnService.lastError);
            }
        }
    }

    private LinkParser.Server selectedServer() {
        List<LinkParser.Server> servers = store.list();
        String id = store.selectedId();
        for (LinkParser.Server s : servers) {
            if (s.id.equals(id)) return s;
        }
        return servers.isEmpty() ? null : servers.get(0);
    }

    private void startVpnFlow() {
        LinkParser.Server selected = selectedServer();
        if (selected == null) {
            toast("Impor server dulu di tab Server");
            showPage("servers");
            return;
        }
        Intent prepare = VpnService.prepare(this);
        if (prepare != null) {
            LogBus.log("Minta izin VPN ke sistem…");
            startActivityForResult(prepare, REQ_VPN);
        } else {
            launchVpnService(selected);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) {
                LinkParser.Server selected = selectedServer();
                if (selected != null) launchVpnService(selected);
            } else {
                LogBus.log("Izin VPN ditolak pengguna.");
                toast("Izin VPN ditolak");
            }
        }
    }

    private void launchVpnService(LinkParser.Server server) {
        try {
            String config = XrayConfig.build(server.outboundJson);
            LogBus.log("Menyambungkan ke " + server.name + " (" + server.subtitle() + ")…");
            Intent intent = new Intent(this, LorongVpnService.class);
            intent.setAction(LorongVpnService.ACTION_START);
            intent.putExtra(LorongVpnService.EXTRA_CONFIG, config);
            intent.putExtra(LorongVpnService.EXTRA_SERVER_NAME, server.name);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
        } catch (Exception e) {
            LogBus.log("Gagal rakit config: " + e.getMessage());
            toast("Config server rusak: " + e.getMessage());
        }
    }

    private void stopVpn() {
        Intent intent = new Intent(this, LorongVpnService.class);
        intent.setAction(LorongVpnService.ACTION_STOP);
        startService(intent);
    }

    private void checkIp() {
        ipText.setText("IP publik: mengecek…");
        boolean viaTunnel = LorongVpnService.running;
        new Thread(() -> {
            String result;
            try {
                result = fetchIp(viaTunnel);
            } catch (Exception e) {
                result = "gagal (" + e.getMessage() + ")";
            }
            final String shown = "IP publik: " + result
                    + (viaTunnel ? "  (lewat tunnel)" : "  (langsung)");
            LogBus.log("Cek IP: " + shown);
            handler.post(() -> {
                if (ipText != null) ipText.setText(shown);
            });
        }, "lorong-ip").start();
    }

    private String fetchIp(boolean viaSocks) throws Exception {
        URL url = new URL("https://api.ipify.org");
        HttpURLConnection conn;
        if (viaSocks) {
            Proxy proxy = new Proxy(Proxy.Type.SOCKS,
                    new InetSocketAddress("127.0.0.1", XrayConfig.SOCKS_PORT));
            conn = (HttpURLConnection) url.openConnection(proxy);
        } else {
            conn = (HttpURLConnection) url.openConnection();
        }
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line = reader.readLine();
            return line == null ? "?" : line.trim();
        } finally {
            conn.disconnect();
        }
    }

    // ---------------- Server ----------------
    private void renderServers() {
        LinearLayout inner = new LinearLayout(this);
        scrollPage(inner);

        Button importBtn = new Button(this);
        importBtn.setText("Impor link VLESS / VMess");
        importBtn.setAllCaps(false);
        importBtn.setTextSize(16);
        importBtn.setTypeface(Typeface.DEFAULT_BOLD);
        importBtn.setBackground(rounded(accent, 14));
        importBtn.setTextColor(onAccent);
        inner.addView(importBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54)));
        importBtn.setOnClickListener(v -> showImportDialog());

        List<LinkParser.Server> servers = store.list();
        String selectedId = store.selectedId();
        if (servers.isEmpty()) {
            TextView empty = text(
                    "Belum ada server.\nTempel link vless:// atau vmess:// "
                            + "dari akun VPN kamu lewat tombol impor di atas.",
                    15, muted, false);
            empty.setPadding(0, dp(20), 0, 0);
            inner.addView(empty);
            return;
        }
        for (LinkParser.Server server : servers) {
            LinearLayout card = card();
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.topMargin = dp(12);
            boolean selected = server.id.equals(selectedId)
                    || (selectedId.isEmpty() && server == servers.get(0));
            TextView name = text((selected ? "● " : "○ ") + server.name,
                    17, selected ? accent : onSurface, true);
            card.addView(name);
            TextView sub = text(server.subtitle(), 14, muted, false);
            sub.setPadding(0, dp(4), 0, 0);
            card.addView(sub);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(10), 0, 0);
            Button pick = smallButton(selected ? "Terpilih" : "Pilih");
            pick.setOnClickListener(v -> {
                store.setSelectedId(server.id);
                LogBus.log("Server dipilih: " + server.name);
                renderServers();
            });
            row.addView(pick);
            Button del = smallButton("Hapus");
            LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            delLp.leftMargin = dp(8);
            row.addView(del, delLp);
            del.setOnClickListener(v -> {
                List<LinkParser.Server> list = store.list();
                list.removeIf(s -> s.id.equals(server.id));
                store.saveAll(list);
                LogBus.log("Server dihapus: " + server.name);
                renderServers();
            });
            card.addView(row);
            inner.addView(card, cardLp);
        }
    }

    private void showImportDialog() {
        EditText input = new EditText(this);
        input.setHint("vless://… atau vmess://…");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(3);
        int pad = dp(20);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(pad, dp(8), pad, 0);
        wrap.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("Impor server")
                .setMessage("Tempel satu link vless:// atau vmess://")
                .setView(wrap)
                .setPositiveButton("Impor", (dialog, which) -> {
                    String link = input.getText().toString();
                    try {
                        LinkParser.Server server = LinkParser.parse(link);
                        List<LinkParser.Server> list = store.list();
                        list.add(server);
                        store.saveAll(list);
                        store.setSelectedId(server.id);
                        LogBus.log("Server diimpor: " + server.name
                                + " (" + server.subtitle() + ")");
                        toast("Server " + server.name + " ditambahkan");
                        renderServers();
                    } catch (Exception e) {
                        LogBus.log("Impor gagal: " + e.getMessage());
                        toast("Link tidak valid: " + e.getMessage());
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    // ---------------- Log ----------------
    private void renderLog() {
        LinearLayout inner = new LinearLayout(this);
        scrollPage(inner);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button copy = smallButton("Salin log");
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Log Lorong", LogBus.text()));
            toast("Log disalin");
        });
        row.addView(copy);
        Button clear = smallButton("Bersihkan");
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clearLp.leftMargin = dp(8);
        row.addView(clear, clearLp);
        clear.setOnClickListener(v -> {
            LogBus.clear();
            renderLog();
        });
        Button refresh = smallButton("Muat ulang");
        LinearLayout.LayoutParams refreshLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        refreshLp.leftMargin = dp(8);
        row.addView(refresh, refreshLp);
        refresh.setOnClickListener(v -> renderLog());
        inner.addView(row);

        TextView logText = text(LogBus.text().isEmpty()
                ? "(log kosong)" : LogBus.text(), 13, onSurface, false);
        logText.setTypeface(Typeface.MONOSPACE);
        logText.setPadding(0, dp(16), 0, 0);
        logText.setTextIsSelectable(true);
        inner.addView(logText);
    }

    // ---------------- Pengaturan ----------------
    private void renderSettings() {
        LinearLayout inner = new LinearLayout(this);
        scrollPage(inner);

        TextView themeTitle = text("Tema", 17, onSurface, true);
        inner.addView(themeTitle);
        Button themeBtn = secondaryButton(dark ? "Ganti ke terang" : "Ganti ke gelap");
        LinearLayout.LayoutParams themeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        themeLp.topMargin = dp(8);
        inner.addView(themeBtn, themeLp);
        themeBtn.setOnClickListener(v -> {
            dark = !dark;
            settings.edit().putBoolean("dark", dark).apply();
            applyPalette();
            buildShell();
            showPage("settings");
        });

        TextView perAppTitle = text("Aplikasi yang lewat VPN", 17, onSurface, true);
        perAppTitle.setPadding(0, dp(24), 0, 0);
        inner.addView(perAppTitle);
        TextView perAppNote = text(
                "Kosong = semua aplikasi lewat VPN. Centang aplikasi tertentu "
                        + "kalau hanya aplikasi itu yang boleh lewat VPN. "
                        + "Berlaku saat connect berikutnya.",
                14, muted, false);
        perAppNote.setPadding(0, dp(6), 0, dp(10));
        inner.addView(perAppNote);

        Set<String> allowed = new HashSet<>(
                settings.getStringSet("per_app_allowed", new HashSet<>()));
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ApplicationInfo> apps = new ArrayList<>();
        pm.queryIntentActivities(launcher, 0).forEach(info -> {
            try {
                apps.add(pm.getApplicationInfo(info.activityInfo.packageName, 0));
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        });
        Collections.sort(apps, (a, b) -> String.valueOf(pm.getApplicationLabel(a))
                .compareToIgnoreCase(String.valueOf(pm.getApplicationLabel(b))));
        Set<String> seen = new HashSet<>();
        for (ApplicationInfo app : apps) {
            if (!seen.add(app.packageName)) continue;
            if (app.packageName.equals(getPackageName())) continue;
            CheckBox box = new CheckBox(this);
            box.setText(pm.getApplicationLabel(app) + "\n" + app.packageName);
            box.setTextColor(onSurface);
            box.setTextSize(14);
            box.setChecked(allowed.contains(app.packageName));
            box.setPadding(dp(4), dp(8), dp(4), dp(8));
            box.setOnCheckedChangeListener((button, checked) -> {
                Set<String> current = new HashSet<>(
                        settings.getStringSet("per_app_allowed", new HashSet<>()));
                if (checked) current.add(app.packageName);
                else current.remove(app.packageName);
                settings.edit().putStringSet("per_app_allowed", current).apply();
                LogBus.log("Per-app: " + current.size() + " aplikasi dipilih.");
            });
            inner.addView(box, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        TextView about = text(
                "\nLorong v1.0 • Mesin Xray core (libv2ray resmi AndroidLibXrayLite). "
                        + "Config server tersimpan lokal di HP ini saja.",
                13, muted, false);
        inner.addView(about);
    }

    // ---------------- helper UI ----------------
    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(surface, 18));
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        return card;
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private TextView text(String value, int sizeSp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    private Button smallButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setBackground(rounded(surface, 12));
        button.setTextColor(accent);
        button.setPadding(dp(16), dp(6), dp(16), dp(6));
        return button;
    }

    private Button secondaryButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setBackground(rounded(surface, 14));
        button.setTextColor(accent);
        return button;
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
