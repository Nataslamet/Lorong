package com.lorong.vpn;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.TrafficStats;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * UI framework murni (tanpa AndroidX), gaya Liquid Glass: latar
 * gradien hidup (Glass.BackgroundView), kartu/tombol kaca translusen,
 * navigasi bawah kapsul melayang dengan indikator meluncur.
 * Satu halaman tampil dalam satu waktu: halaman lama dibuang dulu
 * sebelum halaman baru dipasang, tidak pernah dua halaman kelihatan.
 *
 * v1.3.2: QR link profil (Menu > Tampilkan QR), CrashLogActivity
 * tidak exported lagi (shortcut lewat MainActivity), BootReceiver
 * menolak intent bukan BOOT_COMPLETED.
 * v1.3.1: Tes Ping menonjol di Beranda (5 tembakan langsung +
 * lewat tunnel via SOCKS lokal ke 1.1.1.1:443), ping semua
 * rata-rata 3 tembakan + progres + bisa dibatalkan.
 * v1.2.0: rombak tampilan Liquid Glass (logika tidak berubah).
 * v1.1.0: grafik trafik realtime, ping latensi TCP, subscription,
 * backup/restore, filter log, pengaturan routing/DNS/mux/dll.
 *
 * Aturan LayoutParams: setiap addView memakai tipe params milik
 * parent-nya persis (LinearLayout.LayoutParams untuk anak
 * LinearLayout, FrameLayout.LayoutParams untuk anak FrameLayout/
 * ScrollView, RadioGroup.LayoutParams untuk anak RadioGroup).
 */
public final class MainActivity extends Activity {
    private static final int REQ_VPN = 100;
    private static final int REQ_NOTIF = 101;
    private static final int REQ_BACKUP = 102;
    private static final int REQ_RESTORE = 103;
    private static final int REQ_EXPORT_LOG = 104;

    private static final int PING_TIMEOUT_MS = 3000;
    /** Tembakan Tes Ping Beranda per jalur (langsung + lewat tunnel). */
    private static final int PING_HOME_SHOTS = 5;
    /** Tembakan per server di tab Server (ping semua + ping satu). */
    private static final int PING_SERVER_SHOTS = 3;
    /** Jeda antar tembakan: tidak membanjiri jaringan/server. */
    private static final int PING_GAP_MS = 250;
    private static final int SUB_TIMEOUT_MS = 15000;
    private static final int SUB_MAX_BYTES = 8 * 1024 * 1024;
    private static final int MAX_GRAPH_SAMPLES = 60;

    private LinkParser.Store store;
    private SharedPreferences uiPrefs; // "lorong_settings": dark + per_app_allowed
    private boolean dark;
    private String page = "home";
    private FrameLayout content;
    private Glass.BackgroundView backgroundView;
    private FrameLayout navBar;
    private View navIndicator;
    private boolean navIndicatorReady;
    private final List<View> tabViews = new ArrayList<>();
    private final List<Glass.IconView> tabIcons = new ArrayList<>();
    private final List<TextView> tabLabels = new ArrayList<>();
    private final List<String> tabNames = new ArrayList<>();
    private LinearLayout currentPageInner;
    private boolean themeAnimating;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable ticker;
    /** Kunci read-modify-write daftar server/subscription antar thread. */
    private final Object storeLock = new Object();
    private final ExecutorService pingPool = Executors.newFixedThreadPool(4, runnable -> {
        Thread t = new Thread(runnable, "lorong-ping");
        t.setDaemon(true);
        return t;
    });

    // palet
    private int bg, surface, onSurface, muted, accent, onAccent, outline, upColor;

    // ---- state Beranda ----
    private TextView statusText;
    private TextView durationText;
    private TextView serverText;
    private TextView ipText;
    private TextView trafficSpeedText;
    private TextView trafficTotalText;
    private Glass.ConnectView connectView;
    private View statusDot;
    private TextView homeServerName;
    private TextView homeServerMeta;
    private TextView homeServerBadge;
    private TextView homeServerPing;
    // Tes Ping Beranda: teks hasil disimpan di field (bukan hanya
    // view) supaya ganti tab/rotasi tidak menghilangkan hasil dan
    // thread latar tidak menyentuh view yang sudah dibuang.
    private Button pingTestBtn;
    private Button pingTestCancelBtn;
    private TextView pingDirectTarget;
    private TextView pingDirectResult;
    private TextView pingTunnelLabel;
    private TextView pingTunnelResult;
    private volatile boolean pingTestRunning;
    private volatile boolean pingTestCancel;
    private String pingDirectText = "Belum dites.";
    private String pingTunnelText = "";
    private Runnable pingDotsRunnable;
    private int pingDotsStep;
    private boolean pingWasConnected;
    private long autoIpConnectedAt;
    private TrafficGraphView graphView;
    private boolean pendingConnect;
    private boolean pendingDisconnect;
    private long pendingSinceMs;
    private String pendingErrorBaseline = "";
    private final List<double[]> trafficSamples = new ArrayList<>(); // {downBps, upBps}
    private long trafficSessionStart; // connectedAtMs sesi yang sedang digambar
    private boolean wasRunning;
    private long lastRx = -1;
    private long lastTx = -1;
    private long lastSampleMs;
    private double lastDownBps;
    private double lastUpBps;
    private long lastSessionRx;
    private long lastSessionTx;
    private boolean trafficUnsupported;

    // ---- state Server ----
    private String searchQuery = "";
    private boolean sortFastest;
    private LinearLayout serverListContainer;
    private LinearLayout subscriptionContainer;
    private Button pingAllBtn;
    private Button sortBtn;
    private TextView serverCountText;
    private TextView pingProgressText;
    private final AtomicInteger pingAllDone = new AtomicInteger(0);
    private volatile int pingAllTotal;
    private volatile boolean pingAllRunning;
    private volatile boolean pingAllCancel;
    private long lastListRenderMs;
    private volatile boolean subscriptionBusy;

    // ---- state Log ----
    private String logFilter = "";
    private TextView logTextView;
    private TextView logTruncationNote;
    private String lastLogDisplayText;
    private LinearLayout logEmptyView;
    private TextView logEmptyText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Shortcut tekan-lama "Log crash": CrashLogActivity tidak
        // exported, jadi shortcut masuk lewat sini dan langsung
        // diteruskan sebelum UI utama dibangun (tetap bisa dibuka
        // walau UI utama bermasalah; log juga ada di Download).
        if (wantsCrashLog(getIntent())) {
            startActivity(new Intent(this, CrashLogActivity.class));
            finish();
            return;
        }
        CrashLog.breadcrumb(this, "MainActivity.onCreate");
        LogBus.init(this);
        store = new LinkParser.Store(this);
        uiPrefs = getSharedPreferences("lorong_settings", MODE_PRIVATE);
        dark = uiPrefs.getBoolean("dark", true);
        applyPalette();
        buildShell();
        showPage("home");
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF);
        }
        CrashLog.breadcrumb(this, "MainActivity siap");
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (wantsCrashLog(intent)) {
            startActivity(new Intent(this, CrashLogActivity.class));
        }
    }

    private boolean wantsCrashLog(Intent intent) {
        if (intent == null) return false;
        return intent.getBooleanExtra("open_crash_log", false)
                || "true".equals(intent.getStringExtra("open_crash_log"));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (backgroundView != null) backgroundView.start();
        // Ticker 1 detik: hanya memperbarui view Beranda yang sudah ada,
        // tidak pernah menggambar ulang halaman.
        ticker = new Runnable() {
            @Override
            public void run() {
                if ("home".equals(page)) updateHomeStatus();
                handler.postDelayed(this, 1000);
            }
        };
        handler.postDelayed(ticker, 1000);
        if ("home".equals(page)) updateHomeStatus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (backgroundView != null) backgroundView.stop();
        if (ticker != null) handler.removeCallbacks(ticker);
    }

    @Override
    protected void onDestroy() {
        if (ticker != null) handler.removeCallbacks(ticker);
        if (pingDotsRunnable != null) handler.removeCallbacks(pingDotsRunnable);
        pingTestCancel = true;
        pingAllCancel = true;
        pingPool.shutdownNow();
        super.onDestroy();
    }

    private void applyPalette() {
        // Kontras dijaga di atas gradien Glass terang maupun gelap:
        // teks gelap di tema terang, terang di tema gelap. surface
        // hanya jadi tint kaca (Glass yang membuatnya translusen).
        if (dark) {
            // v1.3.0 jauh lebih gelap atas masukan Nata ("dark modenya
            // ga dark bgt, kurang dark"): latar mendekati hitam,
            // surface tint gelap, teks tetap kontras terang.
            bg = Color.rgb(2, 6, 6);
            surface = Color.rgb(16, 26, 23);
            onSurface = Color.rgb(240, 255, 248);
            muted = Color.rgb(172, 198, 188);
            accent = Color.rgb(124, 242, 192);
            onAccent = Color.rgb(6, 42, 29);
            outline = Color.rgb(46, 66, 60);
            upColor = Color.rgb(255, 190, 92);
        } else {
            bg = Color.rgb(238, 248, 242);
            surface = Color.WHITE;
            onSurface = Color.rgb(10, 32, 24);
            muted = Color.rgb(56, 80, 70);
            accent = Color.rgb(8, 95, 64);
            onAccent = Color.WHITE;
            outline = Color.rgb(170, 196, 184);
            upColor = Color.rgb(194, 100, 4);
        }
    }

    private void toggleTheme(String backToPage) {
        themeAnimating = false;
        dark = !dark;
        uiPrefs.edit().putBoolean("dark", dark).apply();
        applyPalette();
        buildShell();
        showPage(backToPage);
    }

    private void buildShell() {
        FrameLayout root = new FrameLayout(this);

        backgroundView = new Glass.BackgroundView(this, dark);
        backgroundView.setDark(dark);
        root.addView(backgroundView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(18), dp(16), dp(8));
        LinearLayout titleColumn = new LinearLayout(this);
        titleColumn.setOrientation(LinearLayout.VERTICAL);
        titleColumn.addView(text("Lorong", 27, onSurface, true), lpMatchWrap());
        titleColumn.addView(text("VPN multi-protokol", 13, muted, false),
                lpMatchWrapTop(1));
        header.addView(titleColumn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // Tombol tema: kapsul kaca bulat, ikon matahari/bulan berputar
        // 360 derajat dulu (~260 ms) baru tema diganti.
        FrameLayout themeBtn = new FrameLayout(this);
        themeBtn.setBackground(Glass.drawable(this, dark, 24, surface, false));
        themeBtn.setClickable(true);
        themeBtn.setFocusable(true);
        themeBtn.setContentDescription(dark ? "Ganti ke terang" : "Ganti ke gelap");
        Glass.IconView themeIcon = new Glass.IconView(this,
                dark ? "sun" : "moon", accent);
        FrameLayout.LayoutParams themeIconLp = new FrameLayout.LayoutParams(
                dp(23), dp(23));
        themeIconLp.gravity = Gravity.CENTER;
        themeBtn.addView(themeIcon, themeIconLp);
        Glass.pressFeedback(themeBtn);
        themeBtn.setOnClickListener(v -> {
            if (themeAnimating) return;
            themeAnimating = true;
            haptic(v);
            if (Glass.animationsEnabled(this)) {
                v.animate().rotationBy(360f).setDuration(260).start();
                handler.postDelayed(() -> toggleTheme(page), 260);
            } else {
                toggleTheme(page);
            }
        });
        LinearLayout.LayoutParams themeLp = new LinearLayout.LayoutParams(
                dp(48), dp(48));
        themeLp.leftMargin = dp(10);
        header.addView(themeBtn, themeLp);
        column.addView(header, lpMatchWrap());

        content = new FrameLayout(this);
        column.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Navigasi bawah melayang: kapsul kaca + indikator accent
        // yang meluncur ke tab aktif.
        navBar = new FrameLayout(this);
        navBar.setBackground(Glass.drawable(this, dark, 34, surface, false));
        navIndicator = new View(this);
        navIndicator.setBackground(Glass.drawable(this, dark, 26, accent, true));
        FrameLayout.LayoutParams indicatorLp = new FrameLayout.LayoutParams(
                dp(64), dp(52));
        indicatorLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        navBar.addView(navIndicator, indicatorLp);
        navIndicatorReady = false;

        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(dp(6), dp(6), dp(6), dp(6));
        String[][] tabs = {
                {"home", "Beranda", "home"}, {"servers", "Server", "server"},
                {"log", "Log", "log"}, {"settings", "Pengaturan", "settings"}};
        tabViews.clear();
        tabIcons.clear();
        tabLabels.clear();
        tabNames.clear();
        for (String[] tab : tabs) {
            LinearLayout tabView = new LinearLayout(this);
            tabView.setOrientation(LinearLayout.VERTICAL);
            tabView.setGravity(Gravity.CENTER);
            tabView.setClickable(true);
            tabView.setFocusable(true);
            tabView.setContentDescription(tab[1]);
            Glass.IconView icon = new Glass.IconView(this, tab[2], muted);
            tabView.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));
            TextView label = text(tab[1], 11, muted, false);
            label.setGravity(Gravity.CENTER);
            tabView.addView(label, lpMatchWrapTop(2));
            final String target = tab[0];
            tabView.setOnClickListener(v -> {
                if (!target.equals(page)) haptic(v);
                showPage(target);
            });
            Glass.pressFeedback(tabView);
            tabRow.addView(tabView, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            tabViews.add(tabView);
            tabIcons.add(icon);
            tabLabels.add(label);
            tabNames.add(tab[0]);
        }
        navBar.addView(tabRow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams navLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(68));
        navLp.gravity = Gravity.BOTTOM;
        navLp.leftMargin = dp(16);
        navLp.rightMargin = dp(16);
        navLp.bottomMargin = dp(16);
        root.addView(navBar, navLp);
        // Rotasi / ukuran berubah: posisikan ulang indikator tanpa animasi.
        navBar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
            if (r - l != orr - ol) positionNavIndicator(false);
        });

        setContentView(root);
        refreshTabs(false);
        if (backgroundView != null) backgroundView.start();
    }

    private void refreshTabs(boolean animate) {
        if (navBar == null) return;
        for (int i = 0; i < tabNames.size(); i++) {
            boolean active = page.equals(tabNames.get(i));
            tabIcons.get(i).setColor(active ? accent : muted);
            tabLabels.get(i).setTextColor(active ? accent : muted);
            tabLabels.get(i).setTypeface(
                    active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        // Hitung setelah layout supaya posisi awal/rotasi/tema benar.
        navBar.post(() -> positionNavIndicator(animate));
    }

    private void positionNavIndicator(boolean animate) {
        if (navBar == null || navIndicator == null) return;
        int index = tabNames.indexOf(page);
        if (index < 0 || index >= tabViews.size()) return;
        View tab = tabViews.get(index);
        if (tab.getWidth() == 0) return;
        int width = Math.max(dp(40), tab.getWidth() - dp(4));
        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) navIndicator.getLayoutParams();
        if (lp.width != width) {
            lp.width = width;
            navIndicator.setLayoutParams(lp);
        }
        float targetX = tab.getLeft() + dp(2);
        if (animate && navIndicatorReady && Glass.animationsEnabled(this)) {
            navIndicator.animate().cancel();
            navIndicator.animate().translationX(targetX)
                    .setDuration(350)
                    .setInterpolator(new OvershootInterpolator(0.7f))
                    .start();
        } else {
            navIndicator.animate().cancel();
            navIndicator.setTranslationX(targetX);
        }
        navIndicatorReady = true;
    }

    private void haptic(View view) {
        Glass.haptic(view, Settings.load(this).haptic);
    }

    /** Batalkan animasi masuk halaman lama sebelum dibuang. */
    private void cancelAnimations(View view) {
        if (view == null) return;
        view.animate().cancel();
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                cancelAnimations(group.getChildAt(i));
            }
        }
    }

    /** Animasi masuk halaman baru + stagger anak langsung (maks 8). */
    private void animatePageIn() {
        if (currentPageInner == null || !Glass.animationsEnabled(this)) return;
        Glass.animateIn(currentPageInner, 0);
        int count = Math.min(8, currentPageInner.getChildCount());
        for (int i = 0; i < count; i++) {
            Glass.animateIn(currentPageInner.getChildAt(i), i * 55L);
        }
    }

    private void showPage(String name) {
        boolean pageChanged = !name.equals(page);
        page = name;
        // Lepas referensi view halaman lama supaya ticker/thread latar
        // tidak memperbarui view yang sudah tidak tampil.
        statusText = null;
        durationText = null;
        serverText = null;
        ipText = null;
        trafficSpeedText = null;
        trafficTotalText = null;
        connectView = null;
        statusDot = null;
        homeServerName = null;
        homeServerMeta = null;
        homeServerBadge = null;
        homeServerPing = null;
        pingTestBtn = null;
        pingTestCancelBtn = null;
        pingDirectTarget = null;
        pingDirectResult = null;
        pingTunnelLabel = null;
        pingTunnelResult = null;
        graphView = null;
        serverListContainer = null;
        subscriptionContainer = null;
        pingAllBtn = null;
        sortBtn = null;
        serverCountText = null;
        pingProgressText = null;
        logTextView = null;
        logTruncationNote = null;
        lastLogDisplayText = null;
        logEmptyView = null;
        logEmptyText = null;
        currentPageInner = null;
        cancelAnimations(content);
        content.removeAllViews();
        refreshTabs(pageChanged);
        switch (name) {
            case "servers": renderServers(); break;
            case "log": renderLog(); break;
            case "settings": renderSettings(); break;
            default: renderHome(); break;
        }
        animatePageIn();
    }

    /** Pasang satu halaman scroll; halaman lama dibuang lebih dulu. */
    private void scrollPage(LinearLayout inner) {
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        inner.setOrientation(LinearLayout.VERTICAL);
        // Padding bawah besar: konten tidak tertutup nav melayang.
        inner.setPadding(dp(20), dp(8), dp(20), dp(116));
        // ScrollView adalah FrameLayout: anaknya wajib FrameLayout.LayoutParams.
        scroll.addView(inner, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cancelAnimations(content);
        content.removeAllViews();
        content.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        currentPageInner = inner;
    }

    // ---------------- Beranda ----------------
    private void renderHome() {
        LinearLayout inner = new LinearLayout(this);
        scrollPage(inner);

        // Status pill kaca di tengah: titik warna + label status.
        LinearLayout pillRow = new LinearLayout(this);
        pillRow.setOrientation(LinearLayout.HORIZONTAL);
        pillRow.setGravity(Gravity.CENTER);
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(Glass.drawable(this, dark, 24, surface, false));
        pill.setPadding(dp(16), dp(9), dp(18), dp(9));
        statusDot = new View(this);
        statusDot.setBackground(rounded(muted, 999));
        pill.addView(statusDot, new LinearLayout.LayoutParams(dp(10), dp(10)));
        statusText = text("Terputus", 15, onSurface, true);
        LinearLayout.LayoutParams statusLp = lpWrap();
        statusLp.leftMargin = dp(9);
        pill.addView(statusText, statusLp);
        pillRow.addView(pill, lpWrap());
        inner.addView(pillRow, lpMatchWrapTop(6));

        connectView = new Glass.ConnectView(this);
        connectView.setDark(dark, accent, onSurface);
        connectView.setClickable(true);
        connectView.setFocusable(true);
        inner.addView(connectView, lpMatchHeightTop(dp(220), 10));
        connectView.setOnClickListener(v -> {
            if (LorongVpnService.running) {
                if (!pendingDisconnect) {
                    haptic(v);
                    stopVpn();
                }
            } else if (!pendingConnect) {
                haptic(v);
                startVpnFlow();
            }
            updateHomeStatus();
        });

        durationText = text("Durasi: —", 15, muted, false);
        durationText.setGravity(Gravity.CENTER);
        inner.addView(durationText, lpMatchWrapTop(2));

        // Kartu server terpilih ringkas; ketuk = bottom sheet ganti cepat.
        LinearLayout serverCard = card();
        serverCard.setClickable(true);
        serverCard.setFocusable(true);
        LinearLayout serverRow = new LinearLayout(this);
        serverRow.setOrientation(LinearLayout.HORIZONTAL);
        serverRow.setGravity(Gravity.CENTER_VERTICAL);
        Glass.IconView serverIcon = new Glass.IconView(this, "server", accent);
        serverRow.addView(serverIcon, new LinearLayout.LayoutParams(dp(30), dp(30)));
        LinearLayout serverColumn = new LinearLayout(this);
        serverColumn.setOrientation(LinearLayout.VERTICAL);
        homeServerName = text("", 17, onSurface, true);
        serverColumn.addView(homeServerName, lpMatchWrap());
        homeServerMeta = text("", 13, muted, false);
        serverColumn.addView(homeServerMeta, lpMatchWrapTop(2));
        LinearLayout badgeRow = new LinearLayout(this);
        badgeRow.setOrientation(LinearLayout.HORIZONTAL);
        homeServerBadge = pill("", muted);
        badgeRow.addView(homeServerBadge, lpWrap());
        homeServerPing = pill("", muted);
        LinearLayout.LayoutParams homePingLp = lpWrap();
        homePingLp.leftMargin = dp(8);
        badgeRow.addView(homeServerPing, homePingLp);
        serverColumn.addView(badgeRow, lpMatchWrapTop(8));
        LinearLayout.LayoutParams serverColumnLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        serverColumnLp.leftMargin = dp(14);
        serverRow.addView(serverColumn, serverColumnLp);
        Glass.IconView chevron = new Glass.IconView(this, "chevron", muted);
        serverRow.addView(chevron, new LinearLayout.LayoutParams(dp(22), dp(22)));
        serverCard.addView(serverRow, lpMatchWrap());
        Glass.pressFeedback(serverCard);
        serverCard.setOnClickListener(v -> showServerPicker());
        inner.addView(serverCard, lpMatchWrapTop(18));

        // Kartu status + IP publik.
        LinearLayout statusCard = card();
        LinearLayout statusTitleRow = new LinearLayout(this);
        statusTitleRow.setOrientation(LinearLayout.HORIZONTAL);
        statusTitleRow.setGravity(Gravity.CENTER_VERTICAL);
        Glass.IconView shieldIcon = new Glass.IconView(this, "shield", accent);
        statusTitleRow.addView(shieldIcon,
                new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView statusTitle = text("Status & IP publik", 16, onSurface, true);
        LinearLayout.LayoutParams statusTitleLp = lpWrap();
        statusTitleLp.leftMargin = dp(10);
        statusTitleRow.addView(statusTitle, statusTitleLp);
        statusCard.addView(statusTitleRow, lpMatchWrap());
        serverText = text("", 14, muted, false);
        statusCard.addView(serverText, lpMatchWrapTop(8));
        ipText = text("IP publik: belum dicek", 15, onSurface, false);
        statusCard.addView(ipText, lpMatchWrapTop(6));
        Button ipBtn = secondaryButton("Cek IP publik");
        statusCard.addView(ipBtn, lpMatchWrapTop(12));
        ipBtn.setOnClickListener(v -> checkIp());
        inner.addView(statusCard, lpMatchWrapTop(14));

        // Kartu Tes Ping: fitur utama sejajar Cek IP (permintaan
        // Nata v1.3.1). Dua jalur berlabel jujur: ping langsung ke
        // server terpilih, dan lewat tunnel ke 1.1.1.1:443 via
        // SOCKS lokal (hanya terukur saat tersambung).
        LinearLayout pingCard = card();
        LinearLayout pingTitleRow = new LinearLayout(this);
        pingTitleRow.setOrientation(LinearLayout.HORIZONTAL);
        pingTitleRow.setGravity(Gravity.CENTER_VERTICAL);
        Glass.IconView pingIcon = new Glass.IconView(this, "pulse", accent);
        pingTitleRow.addView(pingIcon,
                new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView pingTitle = text("Tes Ping", 17, onSurface, true);
        LinearLayout.LayoutParams pingTitleLp = lpWrap();
        pingTitleLp.leftMargin = dp(10);
        pingTitleRow.addView(pingTitle, pingTitleLp);
        TextView pingBadge = pill("latensi TCP", accent);
        LinearLayout.LayoutParams pingBadgeLp = lpWrap();
        pingBadgeLp.leftMargin = dp(10);
        pingTitleRow.addView(pingBadge, pingBadgeLp);
        pingCard.addView(pingTitleRow, lpMatchWrap());
        TextView pingDesc = text(
                "Ukur latensi TCP (bukan ICMP) " + PING_HOME_SHOTS
                        + " kali tembak per jalur. Hanya TCP connect, "
                        + "tanpa unduh data — hemat kuota.",
                13, muted, false);
        pingCard.addView(pingDesc, lpMatchWrapTop(6));

        TextView directLabel = text(PingStats.directLabel(), 15, onSurface, true);
        pingCard.addView(directLabel, lpMatchWrapTop(14));
        pingDirectTarget = text("", 13, muted, false);
        pingCard.addView(pingDirectTarget, lpMatchWrapTop(2));
        pingDirectResult = text(pingDirectText, 14, onSurface, false);
        pingCard.addView(pingDirectResult, lpMatchWrapTop(4));

        pingTunnelLabel = text(PingStats.tunnelLabel(LorongVpnService.running),
                15, onSurface, true);
        pingCard.addView(pingTunnelLabel, lpMatchWrapTop(14));
        pingTunnelResult = text("", 14, onSurface, false);
        pingCard.addView(pingTunnelResult, lpMatchWrapTop(4));

        LinearLayout pingBtnRow = new LinearLayout(this);
        pingBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        pingTestBtn = primaryButton("Tes Ping");
        pingBtnRow.addView(pingTestBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pingTestBtn.setOnClickListener(v -> {
            haptic(v);
            startPingTest();
        });
        pingTestCancelBtn = secondaryButton("Batal");
        LinearLayout.LayoutParams pingCancelLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pingCancelLp.leftMargin = dp(10);
        pingBtnRow.addView(pingTestCancelBtn, pingCancelLp);
        pingTestCancelBtn.setOnClickListener(v -> {
            haptic(v);
            cancelPingTest();
        });
        pingCard.addView(pingBtnRow, lpMatchWrapTop(14));
        inner.addView(pingCard, lpMatchWrapTop(14));
        refreshPingCard();

        // Kartu trafik realtime.
        LinearLayout trafficCard = card();
        TextView trafficTitle = text("Trafik sesi ini", 17, onSurface, true);
        trafficCard.addView(trafficTitle, lpMatchWrap());
        LinearLayout legend = new LinearLayout(this);
        legend.setOrientation(LinearLayout.HORIZONTAL);
        TextView legendDown = text("— Download", 13, accent, true);
        legend.addView(legendDown, lpWrap());
        TextView legendUp = text("— Upload", 13, upColor, true);
        LinearLayout.LayoutParams legendUpLp = lpWrap();
        legendUpLp.leftMargin = dp(16);
        legend.addView(legendUp, legendUpLp);
        trafficCard.addView(legend, lpMatchWrapTop(4));
        graphView = new TrafficGraphView(this);
        graphView.setColors(accent, upColor,
                Color.argb(dark ? 70 : 90, Color.red(outline),
                        Color.green(outline), Color.blue(outline)),
                muted);
        graphView.setSamples(trafficSamples);
        trafficCard.addView(graphView, lpMatchHeightTop(dp(140), 8));
        trafficSpeedText = text("", 16, onSurface, true);
        trafficCard.addView(trafficSpeedText, lpMatchWrapTop(10));
        trafficTotalText = text("", 15, muted, false);
        trafficCard.addView(trafficTotalText, lpMatchWrapTop(4));
        TextView trafficSource = text(
                "Sumber: Trafik aplikasi Lorong (TrafficStats). Angka pendekatan "
                        + "dari trafik aplikasi ini (termasuk koneksi core ke server), "
                        + "bukan penghitung resmi server.",
                12, muted, false);
        trafficCard.addView(trafficSource, lpMatchWrapTop(8));
        inner.addView(trafficCard, lpMatchWrapTop(14));

        TextView note = text(
                "Catatan jujur: UDP (mis. Minecraft Bedrock) belum dijamin tembus "
                        + "di semua server/jaringan. Kalau gagal, cek tab Log.",
                13, muted, false);
        inner.addView(note, lpMatchWrapTop(18));

        updateHomeStatus();
    }

    /** Bottom sheet kaca daftar server untuk ganti cepat dari Beranda. */
    private void showServerPicker() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Glass.drawable(this, dark, 30, surface, false));
        panel.setPadding(dp(20), dp(18), dp(20), dp(20));
        panel.addView(text("Pilih server", 19, onSurface, true), lpMatchWrap());
        panel.addView(text("Ketuk server untuk menjadikannya terpilih.",
                13, muted, false), lpMatchWrapTop(3));

        List<LinkParser.Server> servers = store.list();
        String selectedId = store.selectedId();
        if (servers.isEmpty()) {
            panel.addView(emptyState("Belum ada server",
                    "Impor link server dulu di tab Server."), lpMatchWrapTop(10));
            Button goServers = primaryButton("Ke tab Server");
            panel.addView(goServers, lpMatchWrapTop(14));
            goServers.setOnClickListener(v -> {
                dialog.dismiss();
                showPage("servers");
            });
        } else {
            LinearLayout rows = new LinearLayout(this);
            rows.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < servers.size(); i++) {
                LinkParser.Server server = servers.get(i);
                boolean selected = server.id != null && server.id.equals(selectedId)
                        || (selectedId.isEmpty() && i == 0);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Glass.drawable(this, dark, 20,
                        selected ? accent : surface, selected));
                row.setPadding(dp(14), dp(12), dp(14), dp(12));
                row.setClickable(true);
                row.setFocusable(true);
                Glass.IconView icon = new Glass.IconView(this, "server",
                        selected ? accent : muted);
                row.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));
                LinearLayout column = new LinearLayout(this);
                column.setOrientation(LinearLayout.VERTICAL);
                column.addView(text(safe(server.name), 15,
                        selected ? accent : onSurface, true), lpMatchWrap());
                String meta = subtitleOf(server)
                        + (server.pingMs >= 0 ? "  •  " + server.pingMs + " ms"
                        : server.pingMs == -2 ? "  •  ping gagal" : "");
                column.addView(text(meta, 12, muted, false), lpMatchWrapTop(2));
                LinearLayout.LayoutParams columnLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                columnLp.leftMargin = dp(12);
                row.addView(column, columnLp);
                if (selected) {
                    Glass.IconView check = new Glass.IconView(this, "check", accent);
                    row.addView(check, new LinearLayout.LayoutParams(dp(22), dp(22)));
                }
                Glass.pressFeedback(row);
                row.setOnClickListener(v -> {
                    haptic(v);
                    store.setSelectedId(server.id);
                    LogBus.log("Server dipilih: " + server.name);
                    dialog.dismiss();
                    updateHomeStatus();
                });
                rows.addView(row, lpMatchWrapTop(i == 0 ? 14 : 10));
            }
            ScrollView scroll = new ScrollView(this);
            scroll.addView(rows, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            int scrollHeight = servers.size() > 6
                    ? dp(420) : ViewGroup.LayoutParams.WRAP_CONTENT;
            panel.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, scrollHeight));
        }

        dialog.setContentView(panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(0.4f);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.width = WindowManager.LayoutParams.MATCH_PARENT;
            attrs.height = WindowManager.LayoutParams.WRAP_CONTENT;
            attrs.gravity = Gravity.BOTTOM;
            window.setAttributes(attrs);
        }
        // Panel melayang sedikit dari tepi bawah layar.
        FrameLayout.LayoutParams panelLp = (FrameLayout.LayoutParams)
                panel.getLayoutParams();
        if (panelLp != null) {
            panelLp.leftMargin = dp(12);
            panelLp.rightMargin = dp(12);
            panelLp.bottomMargin = dp(12);
            panel.setLayoutParams(panelLp);
        }
        dialog.show();
        if (Glass.animationsEnabled(this)) {
            panel.setAlpha(0f);
            panel.setTranslationY(dp(64));
            panel.animate().alpha(1f).translationY(0f).setDuration(320)
                    .setInterpolator(new OvershootInterpolator(0.6f)).start();
        }
    }

    /** Dipanggil ticker 1 detik + setelah aksi pengguna. Hanya update view. */
    private void updateHomeStatus() {
        if (statusText == null || connectView == null) return;
        boolean running = LorongVpnService.running;
        long connectedAt = LorongVpnService.connectedAtMs;
        long now = System.currentTimeMillis();

        if (running) {
            pendingConnect = false;
        } else if (pendingConnect) {
            String error = LorongVpnService.lastError;
            boolean failed = error != null && !error.isEmpty()
                    && !error.equals(pendingErrorBaseline);
            if (failed || now - pendingSinceMs > 15000) {
                pendingConnect = false; // gagal / jangan kunci tombol selamanya
            }
        }
        if (!running) {
            pendingDisconnect = false;
        } else if (pendingDisconnect && now - pendingSinceMs > 8000) {
            pendingDisconnect = false;
        }

        LinkParser.Server selected = selectedServer();
        // Kartu server terpilih ringkas.
        if (homeServerName != null) {
            if (selected == null) {
                homeServerName.setText("Belum ada server");
                homeServerMeta.setText("Ketuk untuk impor di tab Server");
                homeServerBadge.setVisibility(View.GONE);
                homeServerPing.setVisibility(View.GONE);
            } else {
                homeServerName.setText(safe(selected.name));
                homeServerMeta.setText(subtitleOf(selected));
                homeServerBadge.setVisibility(View.VISIBLE);
                stylePill(homeServerBadge,
                        safe(selected.protocol).toUpperCase(Locale.ROOT),
                        protocolColor(selected.protocol));
                if (selected.pingMs >= 0) {
                    homeServerPing.setVisibility(View.VISIBLE);
                    stylePill(homeServerPing, selected.pingMs + " ms",
                            pingColor(selected.pingMs));
                } else {
                    homeServerPing.setVisibility(View.GONE);
                }
            }
        }

        if (running) {
            statusText.setText("Tersambung");
            statusText.setTextColor(accent);
            if (statusDot != null) statusDot.setBackground(rounded(accent, 999));
            durationText.setText(connectedAt > 0
                    ? "Durasi: " + formatDuration(now - connectedAt)
                    : "Durasi: menghitung…");
            StringBuilder sb = new StringBuilder("Server tersambung: ")
                    .append(LorongVpnService.runningServer);
            if (selected != null && !selected.name.equals(LorongVpnService.runningServer)) {
                sb.append("\nTerpilih untuk connect berikutnya: ").append(selected.name);
            }
            serverText.setText(sb.toString());
            connectView.setState(pendingDisconnect ? 3 : 2);
            connectView.setLabel(pendingDisconnect ? "Memutuskan…" : "Putuskan");
            // Cek IP otomatis sekali per sesi connect (guard connectedAt).
            if (connectedAt > 0 && connectedAt != autoIpConnectedAt) {
                autoIpConnectedAt = connectedAt;
                checkIp();
            }
        } else if (pendingConnect) {
            statusText.setText("Menyambung");
            statusText.setTextColor(onSurface);
            if (statusDot != null) statusDot.setBackground(rounded(upColor, 999));
            durationText.setText("Durasi: —");
            serverText.setText(selected == null ? "" : "Server: " + selected.name
                    + "\n" + subtitleOf(selected));
            connectView.setState(1);
            connectView.setLabel("Menyambungkan…");
        } else {
            statusText.setText("Terputus");
            statusText.setTextColor(onSurface);
            if (statusDot != null) statusDot.setBackground(rounded(muted, 999));
            durationText.setText("Durasi: —");
            StringBuilder sb = new StringBuilder(selected == null
                    ? "Belum ada server. Impor link di tab Server."
                    : "Server terpilih: " + selected.name + "\n" + subtitleOf(selected));
            String error = LorongVpnService.lastError;
            if (error != null && !error.isEmpty()) {
                sb.append("\n\nError terakhir: ").append(error);
            }
            serverText.setText(sb.toString());
            connectView.setState(0);
            connectView.setLabel("Sambungkan");
        }

        refreshPingCard();
        updateTraffic(running, connectedAt, now);
    }

    private void updateTraffic(boolean running, long connectedAt, long now) {
        if (trafficSpeedText == null || trafficTotalText == null) return;

        if (running && connectedAt > 0 && connectedAt != trafficSessionStart) {
            // Connect baru: reset grafik + sampel.
            trafficSessionStart = connectedAt;
            trafficSamples.clear();
            if (graphView != null) graphView.clearSamples();
            lastRx = -1;
            lastTx = -1;
            lastSampleMs = 0;
            lastDownBps = 0;
            lastUpBps = 0;
            lastSessionRx = 0;
            lastSessionTx = 0;
        }
        if (!running && wasRunning) {
            // Baru putus: bekukan total sesi terakhir, kecepatan nol.
            lastDownBps = 0;
            lastUpBps = 0;
            lastRx = -1;
            lastTx = -1;
            lastSampleMs = 0;
        }
        wasRunning = running;

        int uid = Process.myUid();
        long rx = TrafficStats.getUidRxBytes(uid);
        long tx = TrafficStats.getUidTxBytes(uid);
        long baseRx = LorongVpnService.sessionRxBaseline;
        long baseTx = LorongVpnService.sessionTxBaseline;
        trafficUnsupported = rx == TrafficStats.UNSUPPORTED
                || tx == TrafficStats.UNSUPPORTED
                || (running && (baseRx < 0 || baseTx < 0));

        if (trafficUnsupported) {
            trafficSpeedText.setText("Kecepatan: tidak tersedia di perangkat ini");
            trafficTotalText.setText("Total sesi: tidak tersedia di perangkat ini "
                    + "(TrafficStats UNSUPPORTED)");
            return;
        }

        if (running) {
            lastSessionRx = Math.max(0, rx - baseRx);
            lastSessionTx = Math.max(0, tx - baseTx);
            if (lastRx >= 0 && lastSampleMs > 0 && now - lastSampleMs >= 400) {
                double dtSec = (now - lastSampleMs) / 1000.0;
                lastDownBps = Math.max(0, rx - lastRx) / dtSec;
                lastUpBps = Math.max(0, tx - lastTx) / dtSec;
                double[] sample = new double[]{lastDownBps, lastUpBps};
                trafficSamples.add(sample);
                while (trafficSamples.size() > MAX_GRAPH_SAMPLES) trafficSamples.remove(0);
                if (graphView != null) graphView.addSample(lastDownBps, lastUpBps);
                lastRx = rx;
                lastTx = tx;
                lastSampleMs = now;
            } else if (lastRx < 0) {
                lastRx = rx;
                lastTx = tx;
                lastSampleMs = now;
                double[] sample = new double[]{0, 0};
                trafficSamples.add(sample);
                while (trafficSamples.size() > MAX_GRAPH_SAMPLES) trafficSamples.remove(0);
                if (graphView != null) graphView.addSample(0, 0);
            }
        }

        trafficSpeedText.setText("↓ " + formatSpeed(lastDownBps)
                + "    ↑ " + formatSpeed(lastUpBps));
        trafficTotalText.setText("Total sesi: ↓ " + formatBytes(lastSessionRx)
                + "    ↑ " + formatBytes(lastSessionTx)
                + (running ? "" : "  (sesi terakhir)"));
    }

    private LinkParser.Server selectedServer() {
        List<LinkParser.Server> servers = store.list();
        String id = store.selectedId();
        for (LinkParser.Server s : servers) {
            if (s.id != null && s.id.equals(id)) return s;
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

    private void launchVpnService(LinkParser.Server server) {
        try {
            String config = XrayConfig.build(server.outboundJson,
                    Settings.load(this).toOptions());
            LogBus.log("Menyambungkan ke " + server.name
                    + " (" + subtitleOf(server) + ")…");
            Intent intent = new Intent(this, LorongVpnService.class);
            intent.setAction(LorongVpnService.ACTION_START);
            intent.putExtra(LorongVpnService.EXTRA_CONFIG, config);
            intent.putExtra(LorongVpnService.EXTRA_SERVER_NAME, server.name);
            pendingConnect = true;
            pendingDisconnect = false;
            pendingSinceMs = System.currentTimeMillis();
            pendingErrorBaseline = LorongVpnService.lastError == null
                    ? "" : LorongVpnService.lastError;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
        } catch (Exception e) {
            pendingConnect = false;
            LogBus.log("Gagal rakit config: " + e.getMessage());
            toast("Config server rusak: " + e.getMessage());
        }
        if ("home".equals(page)) updateHomeStatus();
    }

    private void stopVpn() {
        pendingDisconnect = true;
        pendingSinceMs = System.currentTimeMillis();
        Intent intent = new Intent(this, LorongVpnService.class);
        intent.setAction(LorongVpnService.ACTION_STOP);
        startService(intent);
    }

    private void checkIp() {
        if (ipText != null) ipText.setText("IP publik: mengecek…");
        boolean viaTunnel = LorongVpnService.running;
        new Thread(() -> {
            String result;
            try {
                result = fetchIp(viaTunnel);
            } catch (Exception e) {
                result = "gagal (" + e.getMessage() + ")";
            }
            // Label jujur: di mode routing rule/direct IP keluar bisa
            // saja tidak lewat server proxy walau tunnel tersambung.
            final String shown = "IP publik: " + result
                    + (viaTunnel ? "  (saat tersambung)" : "  (tidak tersambung)");
            LogBus.log("Cek IP: " + shown);
            handler.post(() -> {
                if (ipText != null && "home".equals(page)) ipText.setText(shown);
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

    // ---------------- Tes Ping Beranda ----------------
    /**
     * Gambar ulang kartu Tes Ping dari field state. Aman dipanggil
     * kapan saja: view bisa null (lagi di tab lain) dan hasil yang
     * datang terlambat tidak crash.
     */
    private void refreshPingCard() {
        boolean connected = LorongVpnService.running;
        if (pingWasConnected && !connected && !pingTestRunning) {
            // Baru putus: hasil lewat tunnel lama tidak berlaku lagi,
            // tampilkan lagi "sambungkan dulu", bukan angka basi.
            pingTunnelText = "";
        }
        pingWasConnected = connected;
        if (pingDirectResult == null || pingTunnelResult == null) return;
        LinkParser.Server selected = selectedServer();
        if (pingDirectTarget != null) {
            pingDirectTarget.setText(selected == null
                    ? "Belum ada server terpilih. Impor/pilih server dulu "
                            + "di tab Server."
                    : safe(selected.name) + " — "
                            + PingStats.directHint(safe(selected.address),
                                    selected.port));
        }
        pingDirectResult.setText(pingDirectText);
        if (pingTunnelLabel != null) {
            pingTunnelLabel.setText(PingStats.tunnelLabel(connected));
        }
        pingTunnelResult.setText(pingTunnelText.isEmpty()
                ? PingStats.tunnelHint(connected)
                : pingTunnelText);
        if (pingTestBtn != null) {
            pingTestBtn.setEnabled(!pingTestRunning);
            pingTestBtn.setText(pingTestRunning
                    ? "Mengukur" + pingDots() : "Tes Ping");
        }
        if (pingTestCancelBtn != null) {
            pingTestCancelBtn.setVisibility(
                    pingTestRunning ? View.VISIBLE : View.GONE);
            pingTestCancelBtn.setEnabled(pingTestRunning && !pingTestCancel);
            pingTestCancelBtn.setText(pingTestCancel ? "Membatalkan…" : "Batal");
        }
    }

    private String pingDots() {
        switch (pingDotsStep % 4) {
            case 1: return ".";
            case 2: return "..";
            case 3: return "...";
            default: return "";
        }
    }

    /** Animasi titik berjalan selama tes; berhenti sendiri saat selesai. */
    private void startPingDots() {
        if (pingDotsRunnable != null) return;
        pingDotsRunnable = new Runnable() {
            @Override
            public void run() {
                if (!pingTestRunning || isDestroyed()) {
                    pingDotsRunnable = null;
                    return;
                }
                pingDotsStep++;
                refreshPingCard();
                handler.postDelayed(this, 400);
            }
        };
        handler.postDelayed(pingDotsRunnable, 400);
    }

    private void startPingTest() {
        if (pingTestRunning) return;
        LinkParser.Server selected = selectedServer();
        boolean connected = LorongVpnService.running;
        if (selected == null && !connected) {
            pingDirectText = "Belum ada server terpilih. Impor/pilih "
                    + "server dulu di tab Server, baru tes ping.";
            pingTunnelText = "";
            refreshPingCard();
            toast("Belum ada server terpilih");
            return;
        }
        pingTestRunning = true;
        pingTestCancel = false;
        pingDotsStep = 0;
        pingDirectText = selected == null
                ? "Belum ada server terpilih, jalur langsung dilewati."
                : "Mengukur ping langsung…";
        pingTunnelText = connected
                ? "Menunggu jalur langsung selesai…"
                : "";
        refreshPingCard();
        startPingDots();
        LogBus.log("Tes Ping mulai: langsung "
                + (selected == null ? "(tidak ada server)"
                        : safe(selected.name) + " " + selected.address
                                + ":" + selected.port)
                + ", lewat tunnel "
                + (connected ? Socks5Ping.TARGET_HOST + ":"
                        + Socks5Ping.TARGET_PORT + " via SOCKS lokal"
                        : "tidak tersambung")
                + " (latensi TCP, bukan ICMP).");
        pingPool.execute(() -> runPingTest(selected, connected));
    }

    private void cancelPingTest() {
        if (!pingTestRunning || pingTestCancel) return;
        // Tembakan yang sedang jalan (maks timeout 3 detik) tidak
        // bisa dipotong di tengah connect; tembakan berikutnya yang
        // dihentikan. Hasil yang sudah masuk tetap ditampilkan.
        pingTestCancel = true;
        refreshPingCard();
    }

    /** Jalan di thread latar (pingPool). UI hanya lewat handler. */
    private void runPingTest(LinkParser.Server selected,
                             boolean connectedAtStart) {
        try {
            if (selected != null) {
                long[] samples = new long[PING_HOME_SHOTS];
                int attempted = 0;
                for (int i = 0; i < PING_HOME_SHOTS; i++) {
                    if (pingTestCancel) break;
                    if (i > 0 && !sleepGap(() -> pingTestCancel)) break;
                    samples[i] = tcpPingMs(selected.address, selected.port);
                    attempted = i + 1;
                    final int done = attempted;
                    handler.post(() -> {
                        pingDirectText = pingProgressLabel(samples, done,
                                PING_HOME_SHOTS, pingTestCancel);
                        refreshPingCard();
                    });
                }
                PingStats.Stats stats = PingStats.compute(
                        java.util.Arrays.copyOf(samples, attempted));
                boolean cancelled = pingTestCancel
                        && attempted < PING_HOME_SHOTS;
                // Simpan rata-rata ke pingMs server (tampil di kartu
                // Beranda + tab Server). Semua gagal dalam tes penuh
                // = -2; dibatalkan tanpa sampel valid = jangan timpa.
                if (stats.hasAverage) {
                    savePingMs(selected.id, stats.average);
                } else if (!cancelled && attempted == PING_HOME_SHOTS) {
                    savePingMs(selected.id, -2);
                }
                final String directFinal = (attempted == 0
                        ? "Dibatalkan sebelum tembakan pertama."
                        : PingStats.shotsLabel(samples, attempted)
                                + "\n" + PingStats.format(stats)
                                + (cancelled ? " (dibatalkan)" : ""));
                LogBus.log("Tes Ping langsung " + safe(selected.name)
                        + ": " + PingStats.format(stats)
                        + (cancelled ? " (dibatalkan)" : ""));
                handler.post(() -> {
                    pingDirectText = directFinal;
                    refreshPingCard();
                    if ("home".equals(page)) updateHomeStatus();
                });
            }

            if (!connectedAtStart) {
                handler.post(() -> {
                    pingTunnelText = "";
                    refreshPingCard();
                });
            } else if (pingTestCancel) {
                handler.post(() -> {
                    pingTunnelText = "Dibatalkan sebelum jalur tunnel diukur.";
                    refreshPingCard();
                });
            } else if (!LorongVpnService.running) {
                handler.post(() -> {
                    pingTunnelText = "Tunnel putus di tengah tes, jalur "
                            + "lewat tunnel tidak diukur.";
                    refreshPingCard();
                });
            } else {
                long[] samples = new long[PING_HOME_SHOTS];
                int attempted = 0;
                for (int i = 0; i < PING_HOME_SHOTS; i++) {
                    if (pingTestCancel) break;
                    if (i > 0 && !sleepGap(() -> pingTestCancel)) break;
                    samples[i] = Socks5Ping.measureMs("127.0.0.1",
                            XrayConfig.SOCKS_PORT, Socks5Ping.TARGET_HOST,
                            Socks5Ping.TARGET_PORT, PING_TIMEOUT_MS);
                    attempted = i + 1;
                    final int done = attempted;
                    handler.post(() -> {
                        pingTunnelText = PingStats.tunnelHint(true) + "\n"
                                + pingProgressLabel(samples, done,
                                        PING_HOME_SHOTS, pingTestCancel);
                        refreshPingCard();
                    });
                }
                PingStats.Stats stats = PingStats.compute(
                        java.util.Arrays.copyOf(samples, attempted));
                boolean cancelled = pingTestCancel
                        && attempted < PING_HOME_SHOTS;
                final String tunnelFinal = PingStats.tunnelHint(true) + "\n"
                        + (attempted == 0
                                ? "Dibatalkan sebelum tembakan pertama."
                                : PingStats.shotsLabel(samples, attempted)
                                        + "\n" + PingStats.format(stats)
                                        + (cancelled ? " (dibatalkan)" : ""));
                LogBus.log("Tes Ping lewat tunnel ke "
                        + Socks5Ping.TARGET_HOST + ":"
                        + Socks5Ping.TARGET_PORT + ": "
                        + PingStats.format(stats)
                        + (cancelled ? " (dibatalkan)" : ""));
                handler.post(() -> {
                    pingTunnelText = tunnelFinal;
                    refreshPingCard();
                });
            }
        } finally {
            pingTestRunning = false;
            handler.post(() -> {
                refreshPingCard();
                if ("home".equals(page)) updateHomeStatus();
            });
        }
    }

    /** Label progres per tembakan selama tes berjalan. */
    private String pingProgressLabel(long[] samples, int attempted,
                                     int total, boolean cancelling) {
        String shots = PingStats.shotsLabel(samples, attempted);
        if (attempted >= total) return shots;
        return shots + (shots.isEmpty() ? "" : " • ")
                + (cancelling ? "membatalkan…" : "mengukur…")
                + " (" + attempted + "/" + total + ")";
    }

    /** Jeda antar tembakan; false bila dibatalkan saat menunggu. */
    private boolean sleepGap(BooleanSupplier cancelled) {
        long until = System.currentTimeMillis() + PING_GAP_MS;
        while (System.currentTimeMillis() < until) {
            if (cancelled.getAsBoolean()) return false;
            try {
                Thread.sleep(Math.min(50,
                        until - System.currentTimeMillis()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return true;
    }

    /** Simpan pingMs satu server (read-modify-write terkunci). */
    private void savePingMs(String serverId, long pingMs) {
        if (serverId == null) return;
        synchronized (storeLock) {
            List<LinkParser.Server> list = store.list();
            for (LinkParser.Server s : list) {
                if (serverId.equals(s.id)) s.pingMs = pingMs;
            }
            store.saveAll(list);
        }
    }

    // ---------------- Server ----------------
    private void renderServers() {
        LinearLayout inner = new LinearLayout(this);
        scrollPage(inner);

        LinearLayout addRow = new LinearLayout(this);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        Button importBtn = primaryButton("Impor link server");
        addRow.addView(importBtn, new LinearLayout.LayoutParams(
                0, dp(54), 1f));
        importBtn.setOnClickListener(v -> showImportDialog());
        Button manualBtn = secondaryButton("Tambah profil manual");
        LinearLayout.LayoutParams manualLp = new LinearLayout.LayoutParams(
                0, dp(54), 1f);
        manualLp.leftMargin = dp(10);
        addRow.addView(manualBtn, manualLp);
        manualBtn.setOnClickListener(v -> showProfileForm(null));
        inner.addView(addRow, lpMatchWrap());
        TextView importNote = text(
                "Mendukung vless://, vmess://, trojan://, dan ss://. "
                        + "Boleh tempel beberapa link sekaligus (satu per baris). "
                        + "Profil juga bisa dibuat/diedit manual, termasuk "
                        + "port dan bug host-nya, lewat Menu > Edit profil.",
                13, muted, false);
        inner.addView(importNote, lpMatchWrapTop(6));

        // Cari/filter: EditText di luar kontainer daftar, jadi mengetik
        // tidak pernah membuang teks/fokus — yang digambar ulang hanya daftar.
        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText searchInput = pageInput("Cari nama / alamat / grup…", false);
        searchInput.setText(searchQuery);
        searchInput.setSelection(searchInput.getText().length());
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                searchQuery = s.toString();
                renderServerList();
            }
        });
        searchRow.addView(searchInput, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button searchClear = smallButton("Reset");
        LinearLayout.LayoutParams searchClearLp = lpWrap();
        searchClearLp.leftMargin = dp(8);
        searchRow.addView(searchClear, searchClearLp);
        searchClear.setOnClickListener(v -> searchInput.setText(""));
        inner.addView(searchRow, lpMatchWrapTop(14));

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        pingAllBtn = secondaryButton("Ping semua");
        actionRow.addView(pingAllBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pingAllBtn.setOnClickListener(v -> {
            // Selama berjalan tombol yang sama jadi Batal.
            if (pingAllRunning) cancelPingAll();
            else pingAllServers();
        });
        sortBtn = secondaryButton(sortFastest ? "Urut: tercepat" : "Urut: bawaan");
        LinearLayout.LayoutParams sortLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sortLp.leftMargin = dp(8);
        actionRow.addView(sortBtn, sortLp);
        sortBtn.setOnClickListener(v -> {
            sortFastest = !sortFastest;
            sortBtn.setText(sortFastest ? "Urut: tercepat" : "Urut: bawaan");
            renderServerList();
        });
        inner.addView(actionRow, lpMatchWrapTop(10));

        TextView pingNote = text(
                "Ping = rata-rata latensi TCP " + PING_SERVER_SHOTS
                        + " tembakan ke alamat:port server (timeout 3 detik "
                        + "per tembakan), diukur langsung dari HP ini, bukan "
                        + "lewat tunnel dan bukan ICMP. Hanya TCP connect, "
                        + "tanpa unduh data.",
                12, muted, false);
        inner.addView(pingNote, lpMatchWrapTop(6));
        pingProgressText = text("", 13, accent, true);
        pingProgressText.setVisibility(View.GONE);
        inner.addView(pingProgressText, lpMatchWrapTop(6));

        serverCountText = text("", 13, muted, false);
        inner.addView(serverCountText, lpMatchWrapTop(10));

        serverListContainer = new LinearLayout(this);
        serverListContainer.setOrientation(LinearLayout.VERTICAL);
        inner.addView(serverListContainer, lpMatchWrap());
        renderServerList(true);
        updatePingAllButton(); // ping bisa masih jalan dari kunjungan sebelumnya

        // ---- Subscription ----
        TextView subTitle = text("Subscription", 19, onSurface, true);
        inner.addView(subTitle, lpMatchWrapTop(28));
        TextView subNote = text(
                "Daftar server dari URL subscription. Perbarui akan mengganti "
                        + "server grup itu dengan isi terbaru dari URL-nya.",
                13, muted, false);
        inner.addView(subNote, lpMatchWrapTop(4));
        LinearLayout subActionRow = new LinearLayout(this);
        subActionRow.setOrientation(LinearLayout.HORIZONTAL);
        Button addSubBtn = secondaryButton("Tambah subscription");
        subActionRow.addView(addSubBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        addSubBtn.setOnClickListener(v -> showAddSubscriptionDialog());
        Button updateAllBtn = secondaryButton("Perbarui semua");
        LinearLayout.LayoutParams updateAllLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        updateAllLp.leftMargin = dp(8);
        subActionRow.addView(updateAllBtn, updateAllLp);
        updateAllBtn.setOnClickListener(v -> {
            List<LinkParser.Subscription> subs = store.subscriptions();
            if (subs.isEmpty()) {
                toast("Belum ada subscription");
                return;
            }
            updateSubscriptions(subs);
        });
        inner.addView(subActionRow, lpMatchWrapTop(10));
        subscriptionContainer = new LinearLayout(this);
        subscriptionContainer.setOrientation(LinearLayout.VERTICAL);
        inner.addView(subscriptionContainer, lpMatchWrap());
        renderSubscriptionList(true);

        // ---- Backup / restore ----
        TextView backupTitle = text("Backup & restore", 19, onSurface, true);
        inner.addView(backupTitle, lpMatchWrapTop(28));
        TextView backupNote = text(
                "Backup berisi link server (termasuk kredensialnya) dan URL "
                        + "subscription. Simpan file-nya di tempat aman, jangan "
                        + "dibagikan ke orang lain.",
                13, muted, false);
        inner.addView(backupNote, lpMatchWrapTop(4));
        LinearLayout backupRow = new LinearLayout(this);
        backupRow.setOrientation(LinearLayout.HORIZONTAL);
        Button backupBtn = secondaryButton("Backup ke file");
        backupRow.addView(backupBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        backupBtn.setOnClickListener(v -> startBackup());
        Button restoreBtn = secondaryButton("Restore dari file");
        LinearLayout.LayoutParams restoreLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        restoreLp.leftMargin = dp(8);
        backupRow.addView(restoreBtn, restoreLp);
        restoreBtn.setOnClickListener(v -> startRestore());
        inner.addView(backupRow, lpMatchWrapTop(10));
    }

    /** Gambar ulang daftar server saja (kotak cari tidak disentuh). */
    private void renderServerList() {
        renderServerList(false);
    }

    /**
     * @param animateCards true hanya saat halaman pertama kali dibuka;
     *        render ulang (ketik cari, ping selesai, dll) tidak
     *        menganimasikan ulang kartu.
     */
    private void renderServerList(boolean animateCards) {
        if (serverListContainer == null || !"servers".equals(page)) return;
        lastListRenderMs = System.currentTimeMillis();
        cancelAnimations(serverListContainer);
        serverListContainer.removeAllViews();

        List<LinkParser.Server> all = store.list();
        String selectedId = store.selectedId();
        String query = searchQuery.trim().toLowerCase(Locale.ROOT);
        List<LinkParser.Server> shown = new ArrayList<>();
        for (LinkParser.Server srv : all) {
            if (query.isEmpty() || matchesQuery(srv, query)) shown.add(srv);
        }
        if (sortFastest) {
            Collections.sort(shown, (a, b) -> {
                int rankA = pingRank(a.pingMs);
                int rankB = pingRank(b.pingMs);
                if (rankA != rankB) return Integer.compare(rankA, rankB);
                if (rankA == 0) return Long.compare(a.pingMs, b.pingMs);
                return safe(a.name).compareToIgnoreCase(safe(b.name));
            });
        }
        if (serverCountText != null) {
            serverCountText.setText(all.isEmpty()
                    ? "Belum ada server."
                    : query.isEmpty()
                    ? all.size() + " server"
                    : "Menampilkan " + shown.size() + " dari " + all.size() + " server");
        }
        if (all.isEmpty()) {
            LinearLayout empty = emptyState("Belum ada server",
                    "Tempel link vless://, vmess://, trojan://, atau ss:// "
                            + "lewat tombol impor, atau tambahkan subscription di bawah.");
            Button importBtn = primaryButton("Impor link server");
            importBtn.setOnClickListener(v -> showImportDialog());
            empty.addView(importBtn, lpMatchWrapTop(16));
            Button manualBtn = secondaryButton("Tambah profil manual");
            manualBtn.setOnClickListener(v -> showProfileForm(null));
            empty.addView(manualBtn, lpMatchWrapTop(10));
            serverListContainer.addView(empty, lpMatchWrapTop(16));
            return;
        }
        if (shown.isEmpty()) {
            serverListContainer.addView(emptyState("Tidak ada yang cocok",
                    "Tidak ada server yang cocok dengan pencarian."),
                    lpMatchWrapTop(16));
            return;
        }
        for (int i = 0; i < shown.size(); i++) {
            LinkParser.Server server = shown.get(i);
            boolean selected = server.id != null && server.id.equals(selectedId)
                    || (selectedId.isEmpty() && server == all.get(0));
            LinearLayout cardView = serverCard(server, selected);
            serverListContainer.addView(cardView, lpMatchWrapTop(12));
            if (animateCards && i < 8 && Glass.animationsEnabled(this)) {
                Glass.animateIn(cardView, i * 50L);
            }
        }
    }

    private boolean matchesQuery(LinkParser.Server s, String queryLower) {
        return safe(s.name).toLowerCase(Locale.ROOT).contains(queryLower)
                || safe(s.protocol).toLowerCase(Locale.ROOT).contains(queryLower)
                || safe(s.address).toLowerCase(Locale.ROOT).contains(queryLower)
                || safe(s.group).toLowerCase(Locale.ROOT).contains(queryLower);
    }

    /** Urut tercepat: ping valid dulu, lalu belum dites, terakhir gagal. */
    private int pingRank(long pingMs) {
        if (pingMs >= 0) return 0;
        if (pingMs == -1) return 1;
        return 2;
    }

    private LinearLayout serverCard(LinkParser.Server server, boolean selected) {
        LinearLayout card = card(selected);
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        Glass.IconView icon = new Glass.IconView(this, "server",
                selected ? accent : muted);
        topRow.addView(icon, new LinearLayout.LayoutParams(dp(28), dp(28)));
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(text(safe(server.name), 17,
                selected ? accent : onSurface, true), lpMatchWrap());
        column.addView(text(subtitleOf(server), 13, muted, false),
                lpMatchWrapTop(2));
        LinearLayout.LayoutParams columnLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        columnLp.leftMargin = dp(12);
        topRow.addView(column, columnLp);
        if (selected) {
            Glass.IconView check = new Glass.IconView(this, "check", accent);
            topRow.addView(check, new LinearLayout.LayoutParams(dp(24), dp(24)));
        }
        card.addView(topRow, lpMatchWrap());

        LinearLayout badgeRow = new LinearLayout(this);
        badgeRow.setOrientation(LinearLayout.HORIZONTAL);
        badgeRow.setGravity(Gravity.CENTER_VERTICAL);
        badgeRow.addView(pill(safe(server.protocol).toUpperCase(Locale.ROOT),
                protocolColor(server.protocol)), lpWrap());
        TextView pingPill = pill(pingPillLabel(server.pingMs),
                pingColor(server.pingMs));
        LinearLayout.LayoutParams pingLp = lpWrap();
        pingLp.leftMargin = dp(8);
        badgeRow.addView(pingPill, pingLp);
        if (server.group != null && !server.group.trim().isEmpty()) {
            TextView groupPill = pill(server.group, accent);
            LinearLayout.LayoutParams groupLp = lpWrap();
            groupLp.leftMargin = dp(8);
            badgeRow.addView(groupPill, groupLp);
        }
        if (server.manualEdited) {
            TextView editPill = pill("Edit manual", upColor);
            LinearLayout.LayoutParams editLp = lpWrap();
            editLp.leftMargin = dp(8);
            badgeRow.addView(editPill, editLp);
        }
        card.addView(badgeRow, lpMatchWrapTop(12));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView hint = text(selected ? "Terpilih" : "Ketuk kartu untuk memilih",
                13, selected ? accent : muted, selected);
        row.addView(hint, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button menu = smallButton("Menu");
        row.addView(menu, lpWrap());
        menu.setOnClickListener(v -> showServerMenu(server));
        card.addView(row, lpMatchWrapTop(12));

        // Ketuk kartu = pilih server; long-press tetap membuka menu.
        card.setClickable(true);
        card.setFocusable(true);
        Glass.pressFeedback(card);
        card.setOnClickListener(v -> {
            if (selected) return;
            haptic(v);
            store.setSelectedId(server.id);
            LogBus.log("Server dipilih: " + server.name);
            renderServerList();
        });
        card.setOnLongClickListener(v -> {
            showServerMenu(server);
            return true;
        });
        return card;
    }

    private String pingLabel(long pingMs) {
        if (pingMs >= 0) return "Ping (latensi TCP): " + pingMs + " ms";
        if (pingMs == -2) return "Ping (latensi TCP): timeout/gagal";
        return "Ping (latensi TCP): belum dites";
    }

    private String pingPillLabel(long pingMs) {
        if (pingMs >= 0) return "Ping " + pingMs + " ms";
        if (pingMs == -2) return "Ping gagal";
        return "Ping belum dites";
    }

    private void showServerMenu(LinkParser.Server server) {
        String[] items = {"Ping", "Edit profil", "Ganti nama", "Duplikat",
                "Edit link", "Bagikan link", "Tampilkan QR", "Hapus"};
        showGlass(new AlertDialog.Builder(this)
                .setTitle(safe(server.name))
                .setItems(items, (dialog, which) -> {
                    switch (which) {
                        case 0: pingServer(server, true); break;
                        case 1: showProfileForm(server); break;
                        case 2: showRenameDialog(server); break;
                        case 3: duplicateServer(server); break;
                        case 4: showEditLinkDialog(server); break;
                        case 5: shareText("Link server " + safe(server.name),
                                safe(server.link)); break;
                        case 6: showQrDialog(server); break;
                        case 7: confirmDeleteServer(server); break;
                    }
                })
                );
    }

    // ---- Formulir profil: Edit profil + Tambah profil manual ----
    /** Kelompok chip pilihan tunggal (protokol/transport/keamanan). */
    private final class ChipGroup {
        final LinearLayout view = new LinearLayout(MainActivity.this);
        final Map<String, Button> buttons = new HashMap<>();
        String value;
        Runnable onChange;

        ChipGroup(String label, String[][] options, String selected,
                  int perRow) {
            value = selected;
            view.setOrientation(LinearLayout.VERTICAL);
            view.addView(text(label, 13, muted, true), lpMatchWrap());
            LinearLayout row = null;
            for (int i = 0; i < options.length; i++) {
                if (i % perRow == 0) {
                    row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    view.addView(row, lpMatchWrapTop(i == 0 ? 6 : 8));
                }
                final String optionValue = options[i][0];
                Button chip = smallButton(options[i][1]);
                chip.setTextSize(13);
                LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i % perRow != 0) chipLp.leftMargin = dp(8);
                row.addView(chip, chipLp);
                buttons.put(optionValue, chip);
                chip.setOnClickListener(v -> {
                    if (!optionValue.equals(value)) {
                        value = optionValue;
                        refresh();
                        haptic(v);
                        if (onChange != null) onChange.run();
                    }
                });
            }
            refresh();
        }

        void setValue(String newValue) {
            value = newValue;
            refresh();
        }

        void refresh() {
            for (Map.Entry<String, Button> e : buttons.entrySet()) {
                boolean active = e.getKey().equals(value);
                e.getValue().setBackground(active
                        ? Glass.primaryDrawable(MainActivity.this, dark, 16, accent)
                        : Glass.drawable(MainActivity.this, dark, 16, surface, false));
                e.getValue().setTextColor(active ? onAccent : accent);
                e.getValue().setTypeface(active
                        ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        }
    }

    private EditText profileInput(String hint, String prefill, boolean numeric) {
        EditText input = dialogInput(hint, prefill == null ? "" : prefill, false);
        input.setSingleLine(true);
        if (numeric) {
            input.setInputType(InputType.TYPE_CLASS_NUMBER);
        }
        return input;
    }

    /**
     * Formulir profil lengkap. existing == null berarti Tambah profil
     * manual (protokol bisa dipilih); selain itu Edit profil server
     * itu (protokol tetap, field terisi dari profil saat ini).
     * Port dan Bug host ditaruh menonjol: Port sejajar alamat di
     * bagian Dasar, Bug host punya bagian sendiri "Bug & TLS".
     */
    private void showProfileForm(LinkParser.Server existing) {
        boolean isNew = existing == null;
        LinkParser.Profile profile = isNew
                ? new LinkParser.Profile()
                : LinkParser.Profile.fromServer(existing);
        if (isNew) {
            profile.transport = "ws";
            profile.security = "tls";
            profile.path = "/";
            profile.port = 443;
        }

        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Glass.drawable(this, dark, 30, surface, false));
        panel.setPadding(dp(20), dp(18), dp(20), dp(16));
        panel.addView(text(isNew ? "Tambah profil manual" : "Edit profil",
                20, onSurface, true), lpMatchWrap());
        panel.addView(text(isNew
                        ? "Buat profil tanpa link. Isi alamat, port, dan bug host-nya."
                        : "Ubah port, bug host, dan field lain. Id server dan "
                        + "status terpilih dipertahankan, ping direset.",
                13, muted, false), lpMatchWrapTop(3));

        boolean fromSubscription = !isNew && existing.subId != null
                && !existing.subId.isEmpty();
        if (fromSubscription) {
            TextView warning = text(
                    "Server ini dari subscription \""
                            + safe(existing.group) + "\". Menyimpan edit akan "
                            + "melepasnya jadi server manual bertanda "
                            + "\"Edit manual\", supaya perbarui subscription "
                            + "tidak menimpa hasil edit kamu.",
                    13, upColor, true);
            warning.setBackground(Glass.drawable(this, dark, 16, surface, true));
            warning.setPadding(dp(12), dp(10), dp(12), dp(10));
            panel.addView(warning, lpMatchWrapTop(12));
        }

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        Map<String, EditText> inputs = new HashMap<>();
        Map<String, View> rows = new HashMap<>();
        Map<String, TextView> labels = new HashMap<>();

        // --- Bagian: Dasar ---
        form.addView(sectionTitle("Dasar"), lpMatchWrapTop(16));
        ChipGroup protocolChips = null;
        if (isNew) {
            protocolChips = new ChipGroup("Protokol", new String[][]{
                    {"vless", "VLESS"}, {"vmess", "VMess"},
                    {"trojan", "Trojan"}, {"shadowsocks", "Shadowsocks"}},
                    profile.protocol, 2);
            form.addView(protocolChips.view, lpMatchWrapTop(10));
        } else {
            TextView protoNote = text("Protokol: "
                    + safe(existing.protocol).toUpperCase(Locale.ROOT)
                    + " (tidak bisa diganti di sini)", 13, muted, false);
            form.addView(protoNote, lpMatchWrapTop(8));
        }

        // Nama
        addProfileField(form, inputs, rows, labels, "name", "Nama",
                "Nama server", profile.name, false);
        // Alamat + Port sejajar (Port menonjol, keyboard angka)
        LinearLayout addrRow = new LinearLayout(this);
        addrRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout addrColumn = new LinearLayout(this);
        addrColumn.setOrientation(LinearLayout.VERTICAL);
        addrColumn.addView(text("Alamat server", 13, muted, true), lpMatchWrap());
        EditText addressInput = profileInput("contoh: 203.0.113.10 / host.com",
                profile.address, false);
        inputs.put("address", addressInput);
        addrColumn.addView(addressInput, lpMatchWrapTop(5));
        addrRow.addView(addrColumn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout portColumn = new LinearLayout(this);
        portColumn.setOrientation(LinearLayout.VERTICAL);
        portColumn.addView(text("Port", 13, accent, true), lpMatchWrap());
        EditText portInput = profileInput("443",
                String.valueOf(profile.port), true);
        inputs.put("port", portInput);
        portColumn.addView(portInput, lpMatchWrapTop(5));
        LinearLayout.LayoutParams portLp = new LinearLayout.LayoutParams(
                dp(104), ViewGroup.LayoutParams.WRAP_CONTENT);
        portLp.leftMargin = dp(10);
        addrRow.addView(portColumn, portLp);
        form.addView(addrRow, lpMatchWrapTop(12));

        addProfileField(form, inputs, rows, labels, "credential",
                credentialLabel(profile.protocol),
                "UUID / password", profile.credential, false);
        addProfileField(form, inputs, rows, labels, "method",
                "Method (Shadowsocks)", "aes-256-gcm", profile.method, false);

        ChipGroup transportChips = new ChipGroup("Transport", new String[][]{
                {"tcp", "TCP"}, {"ws", "WS"}, {"grpc", "gRPC"},
                {"httpupgrade", "HTTPUpgrade"}, {"xhttp", "XHTTP"}},
                profile.transport, 3);
        rows.put("transport", transportChips.view);
        form.addView(transportChips.view, lpMatchWrapTop(12));
        ChipGroup headerChips = new ChipGroup("Header TCP", new String[][]{
                {"none", "Tanpa header"}, {"http", "HTTP"}},
                profile.headerType, 2);
        rows.put("headerType", headerChips.view);
        form.addView(headerChips.view, lpMatchWrapTop(12));
        addProfileField(form, inputs, rows, labels, "path", "Path",
                "/path", profile.path, false);
        addProfileField(form, inputs, rows, labels, "serviceName",
                "ServiceName (gRPC)", "nama service", profile.serviceName, false);
        addProfileField(form, inputs, rows, labels, "mode",
                "Mode (gRPC: multi / XHTTP: mode)", "kosong = bawaan",
                profile.mode, false);

        // --- Bagian: Bug & TLS ---
        TextView bugTitle = sectionTitle("Bug & TLS");
        rows.put("bugTitle", bugTitle);
        form.addView(bugTitle, lpMatchWrapTop(20));
        TextView bugNote = text(
                "Bug host ada dua: SNI untuk TLS, Host header untuk "
                        + "transport. Kosongkan = pakai alamat server.",
                12, muted, false);
        rows.put("bugNote", bugNote);
        form.addView(bugNote, lpMatchWrapTop(4));
        ChipGroup securityChips = new ChipGroup("Keamanan", new String[][]{
                {"none", "Tanpa TLS"}, {"tls", "TLS"}, {"reality", "Reality"}},
                profile.security, 3);
        rows.put("security", securityChips.view);
        form.addView(securityChips.view, lpMatchWrapTop(12));
        addProfileField(form, inputs, rows, labels, "bugSni",
                "Bug host (SNI)", "contoh: bug.example.com",
                profile.bugSni, false);
        addProfileField(form, inputs, rows, labels, "bugHost",
                "Bug host (Host header)", "contoh: bug.example.com",
                profile.bugHost, false);
        addProfileField(form, inputs, rows, labels, "alpn", "ALPN",
                "contoh: h2,http/1.1", profile.alpn, false);
        addProfileField(form, inputs, rows, labels, "fingerprint",
                "Fingerprint (fp)", "contoh: chrome", profile.fingerprint, false);
        Switch insecureSwitch = settingsSwitch("Allow insecure (abaikan "
                + "sertifikat TLS)", profile.allowInsecure);
        rows.put("allowInsecure", insecureSwitch);
        form.addView(insecureSwitch, lpMatchWrapTop(12));
        addProfileField(form, inputs, rows, labels, "realityPublicKey",
                "Reality Public key (pbk)", "public key",
                profile.realityPublicKey, false);
        addProfileField(form, inputs, rows, labels, "realityShortId",
                "Reality Short ID (sid)", "short id",
                profile.realityShortId, false);
        addProfileField(form, inputs, rows, labels, "spiderX",
                "Reality SpiderX (spx)", "kosong = bawaan",
                profile.spiderX, false);

        // --- Bagian: Lanjutan ---
        TextView advTitle = sectionTitle("Lanjutan");
        rows.put("advTitle", advTitle);
        form.addView(advTitle, lpMatchWrapTop(20));
        addProfileField(form, inputs, rows, labels, "flow", "Flow (VLESS)",
                "contoh: xtls-rprx-vision", profile.flow, false);
        addProfileField(form, inputs, rows, labels, "encryption",
                "Encryption (VLESS)", "none", profile.encryption, false);
        addProfileField(form, inputs, rows, labels, "alterId",
                "AlterId (VMess)", "0", String.valueOf(profile.alterId), true);
        addProfileField(form, inputs, rows, labels, "vmessSecurity",
                "Security (VMess)", "auto", profile.vmessSecurity, false);

        TextView errorText = text("", 13,
                dark ? Color.rgb(255, 140, 140) : Color.rgb(196, 40, 40), true);
        errorText.setVisibility(View.GONE);
        form.addView(errorText, lpMatchWrapTop(16));

        // Tampil/sembunyi field mengikuti protokol/transport/keamanan.
        final ChipGroup protoFinal = protocolChips;
        Runnable refreshVisibility = () -> {
            String proto = protoFinal != null
                    ? protoFinal.value : profile.protocol;
            String transport = transportChips.value;
            String security = securityChips.value;
            boolean ss = "shadowsocks".equals(proto);
            boolean tcpHttp = "tcp".equals(transport)
                    && "http".equals(headerChips.value);
            boolean usesHost = !ss && ("ws".equals(transport)
                    || "grpc".equals(transport)
                    || "httpupgrade".equals(transport)
                    || "xhttp".equals(transport) || tcpHttp);
            labels.get("credential").setText(credentialLabel(proto));
            setRowVisible(rows, "method", ss);
            setRowVisible(rows, "transport", !ss);
            setRowVisible(rows, "headerType", !ss && "tcp".equals(transport));
            setRowVisible(rows, "path", !ss && ("ws".equals(transport)
                    || "httpupgrade".equals(transport)
                    || "xhttp".equals(transport) || tcpHttp));
            setRowVisible(rows, "serviceName", !ss && "grpc".equals(transport));
            setRowVisible(rows, "mode", !ss && ("grpc".equals(transport)
                    || "xhttp".equals(transport)));
            setRowVisible(rows, "bugTitle", !ss);
            setRowVisible(rows, "bugNote", !ss);
            setRowVisible(rows, "security", !ss);
            setRowVisible(rows, "bugSni", !ss && !"none".equals(security));
            setRowVisible(rows, "bugHost", usesHost);
            setRowVisible(rows, "alpn", !ss && !"none".equals(security));
            setRowVisible(rows, "fingerprint", !ss && !"none".equals(security));
            setRowVisible(rows, "allowInsecure", !ss && "tls".equals(security));
            boolean reality = !ss && "reality".equals(security);
            setRowVisible(rows, "realityPublicKey", reality);
            setRowVisible(rows, "realityShortId", reality);
            setRowVisible(rows, "spiderX", reality);
            boolean advanced = "vless".equals(proto) || "vmess".equals(proto);
            setRowVisible(rows, "advTitle", advanced);
            setRowVisible(rows, "flow", "vless".equals(proto));
            setRowVisible(rows, "encryption", "vless".equals(proto));
            setRowVisible(rows, "alterId", "vmess".equals(proto));
            setRowVisible(rows, "vmessSecurity", "vmess".equals(proto));
        };
        transportChips.onChange = refreshVisibility;
        headerChips.onChange = refreshVisibility;
        securityChips.onChange = refreshVisibility;
        if (protocolChips != null) {
            protocolChips.onChange = () -> {
                // Trojan bawaan TLS; jangan paksa field lain.
                if ("trojan".equals(protoFinal.value)
                        && "none".equals(securityChips.value)) {
                    securityChips.setValue("tls");
                }
                refreshVisibility.run();
            };
        }
        refreshVisibility.run();

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        form.setPadding(0, 0, 0, dp(8));
        scroll.addView(form, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout buttonRow = new LinearLayout(this);
        buttonRow.setOrientation(LinearLayout.HORIZONTAL);
        Button cancelBtn = secondaryButton("Batal");
        buttonRow.addView(cancelBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        Button saveBtn = primaryButton(isNew ? "Tambah" : "Simpan");
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        saveLp.leftMargin = dp(10);
        buttonRow.addView(saveBtn, saveLp);
        panel.addView(buttonRow, lpMatchWrapTop(14));

        saveBtn.setOnClickListener(v -> {
            LinkParser.Profile edited = new LinkParser.Profile();
            edited.protocol = protoFinal != null
                    ? protoFinal.value : profile.protocol;
            edited.name = inputText(inputs, "name");
            edited.address = inputText(inputs, "address");
            edited.credential = inputText(inputs, "credential");
            edited.method = inputText(inputs, "method");
            edited.transport = transportChips.value;
            edited.headerType = headerChips.value;
            edited.path = inputText(inputs, "path");
            edited.serviceName = inputText(inputs, "serviceName");
            edited.mode = inputText(inputs, "mode");
            edited.security = securityChips.value;
            edited.bugSni = inputText(inputs, "bugSni");
            edited.bugHost = inputText(inputs, "bugHost");
            edited.alpn = inputText(inputs, "alpn");
            edited.fingerprint = inputText(inputs, "fingerprint");
            edited.allowInsecure = insecureSwitch.isChecked();
            edited.realityPublicKey = inputText(inputs, "realityPublicKey");
            edited.realityShortId = inputText(inputs, "realityShortId");
            edited.spiderX = inputText(inputs, "spiderX");
            edited.flow = inputText(inputs, "flow");
            edited.encryption = inputText(inputs, "encryption");
            edited.vmessSecurity = inputText(inputs, "vmessSecurity");
            if ("shadowsocks".equals(edited.protocol)) {
                edited.transport = "tcp";
                edited.security = "none";
                edited.bugSni = "";
                edited.bugHost = "";
            }
            try {
                edited.port = LinkParser.Profile.parsePort(
                        inputText(inputs, "port"));
                String alterText = inputText(inputs, "alterId");
                try {
                    edited.alterId = alterText.isEmpty()
                            ? 0 : Integer.parseInt(alterText);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(
                            "AlterId harus angka 0-65535");
                }
                LinkParser.Server result;
                synchronized (storeLock) {
                    List<LinkParser.Server> list = store.list();
                    if (isNew) {
                        result = LinkParser.createManual(edited);
                        list.add(result);
                        store.saveAll(list);
                        store.setSelectedId(result.id);
                    } else {
                        int index = -1;
                        for (int i = 0; i < list.size(); i++) {
                            if (list.get(i).id != null
                                    && list.get(i).id.equals(existing.id)) {
                                index = i;
                            }
                        }
                        if (index < 0) {
                            throw new IllegalArgumentException(
                                    "Server sudah tidak ada di daftar");
                        }
                        result = LinkParser.applyEdit(list.get(index), edited);
                        list.set(index, result);
                        store.saveAll(list);
                    }
                }
                haptic(v);
                if (isNew) {
                    LogBus.log("Profil manual ditambahkan: " + result.name
                            + " (" + subtitleOf(result) + ")");
                    toast("Profil ditambahkan: " + result.name);
                } else if (fromSubscription) {
                    LogBus.log("Profil diedit manual + dilepas dari "
                            + "subscription: " + result.name
                            + " (" + subtitleOf(result) + ")");
                    toast("Profil disimpan, dilepas dari subscription "
                            + "jadi server manual");
                } else {
                    LogBus.log("Profil diedit: " + result.name
                            + " (" + subtitleOf(result) + ")");
                    toast("Profil disimpan: " + result.name);
                }
                dialog.dismiss();
                renderServerList();
                renderSubscriptionList();
            } catch (Exception e) {
                // Validasi gagal: dialog tetap terbuka, tidak ada yang
                // tersimpan setengah.
                String message = e.getMessage() == null
                        ? "Profil tidak valid" : e.getMessage();
                errorText.setText(message);
                errorText.setVisibility(View.VISIBLE);
                toast(message);
            }
        });

        dialog.setContentView(panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(0.45f);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.width = WindowManager.LayoutParams.MATCH_PARENT;
            attrs.height = (int) (getResources().getDisplayMetrics()
                    .heightPixels * 0.92f);
            attrs.gravity = Gravity.BOTTOM;
            window.setAttributes(attrs);
            window.setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        FrameLayout.LayoutParams panelLp = (FrameLayout.LayoutParams)
                panel.getLayoutParams();
        if (panelLp != null) {
            panelLp.leftMargin = dp(12);
            panelLp.rightMargin = dp(12);
            panelLp.bottomMargin = dp(12);
            panel.setLayoutParams(panelLp);
        }
        dialog.show();
        if (Glass.animationsEnabled(this)) {
            panel.setAlpha(0f);
            panel.setTranslationY(dp(64));
            panel.animate().alpha(1f).translationY(0f).setDuration(320)
                    .setInterpolator(new OvershootInterpolator(0.6f)).start();
        }
    }

    private String credentialLabel(String protocol) {
        return "vless".equals(protocol) || "vmess".equals(protocol)
                ? "UUID" : "Password";
    }

    private void addProfileField(LinearLayout form,
                                 Map<String, EditText> inputs,
                                 Map<String, View> rows,
                                 Map<String, TextView> labels,
                                 String key, String label, String hint,
                                 String prefill, boolean numeric) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        boolean bugField = key.equals("bugSni") || key.equals("bugHost");
        TextView labelView = text(label, 13, bugField ? accent : muted, true);
        labels.put(key, labelView);
        row.addView(labelView, lpMatchWrap());
        EditText input = profileInput(hint, prefill, numeric);
        inputs.put(key, input);
        row.addView(input, lpMatchWrapTop(5));
        rows.put(key, row);
        form.addView(row, lpMatchWrapTop(12));
    }

    private void setRowVisible(Map<String, View> rows, String key,
                               boolean visible) {
        View row = rows.get(key);
        if (row != null) {
            row.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    private String inputText(Map<String, EditText> inputs, String key) {
        EditText input = inputs.get(key);
        return input == null ? "" : input.getText().toString().trim();
    }

    private void showImportDialog() {
        EditText input = dialogInput("vless://… / vmess://… / trojan://… / ss://…", "", true);
        input.setMinLines(3);
        showGlass(new AlertDialog.Builder(this)
                .setTitle("Impor server")
                .setMessage("Tempel link vless://, vmess://, trojan://, atau ss://. "
                        + "Boleh beberapa link, satu per baris.")
                .setView(dialogWrap(input))
                .setPositiveButton("Impor", (dialog, which) -> {
                    String raw = input.getText().toString();
                    int ok = 0;
                    int fail = 0;
                    String firstError = "";
                    LinkParser.Server firstImported = null;
                    synchronized (storeLock) {
                        List<LinkParser.Server> list = store.list();
                        for (String line : raw.split("\n")) {
                            String link = line.trim();
                            if (link.isEmpty()) continue;
                            try {
                                LinkParser.Server server = LinkParser.parse(link);
                                list.add(server);
                                if (firstImported == null) firstImported = server;
                                ok++;
                            } catch (Exception e) {
                                fail++;
                                if (firstError.isEmpty()) {
                                    firstError = String.valueOf(e.getMessage());
                                }
                            }
                        }
                        if (ok > 0) {
                            store.saveAll(list);
                            store.setSelectedId(firstImported.id);
                        }
                    }
                    if (ok > 0) {
                        LogBus.log("Impor server: " + ok + " berhasil"
                                + (fail > 0 ? ", " + fail + " gagal" : "") + ".");
                        toast(ok + " server ditambahkan"
                                + (fail > 0 ? ", " + fail + " link gagal" : ""));
                        renderServerList();
                    } else {
                        LogBus.log("Impor gagal: " + firstError);
                        toast("Link tidak valid: " + firstError);
                    }
                })
                .setNegativeButton("Batal", null)
                );
    }

    /**
     * QR link profil untuk dipindai HP lain (encoder QrCode tulisan
     * sendiri, tanpa izin kamera dan tanpa library tambahan).
     * QR berisi kredensial lengkap, jadi ada peringatan eksplisit
     * dan tombol Salin/Bagikan link sebagai jalan cadangan.
     */
    private void showQrDialog(LinkParser.Server server) {
        String link = safe(server.link);
        if (link.trim().isEmpty()) {
            toast("Link server kosong, QR tidak bisa dibuat");
            return;
        }
        QrCode.Result qr;
        try {
            qr = QrCode.encode(link);
        } catch (IllegalArgumentException e) {
            toast(e.getMessage());
            return;
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        wrap.setPadding(pad, dp(12), pad, 0);

        ImageView image = new ImageView(this);
        image.setImageBitmap(qrBitmap(qr));
        image.setBackgroundColor(Color.WHITE);
        image.setPadding(dp(12), dp(12), dp(12), dp(12));
        image.setAdjustViewBounds(true);
        image.setContentDescription("QR link server " + safe(server.name));
        wrap.addView(image, lpMatchWrap());

        TextView warning = text(
                "Pindai dengan HP lain untuk mengimpor profil ini. "
                        + "QR berisi link lengkap termasuk kredensial "
                        + "server — tampilkan hanya ke orang yang kamu "
                        + "percaya. QR versi " + qr.version + ".",
                13, muted, false);
        wrap.addView(warning, lpMatchWrapTop(12));

        showGlass(new AlertDialog.Builder(this)
                .setTitle("QR " + safe(server.name))
                .setView(wrap)
                .setPositiveButton("Salin link", (dialog, which) -> {
                    ClipboardManager cm = (ClipboardManager)
                            getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText(
                                "Link server", link));
                    }
                    toast("Link disalin");
                })
                .setNeutralButton("Bagikan link", (dialog, which) ->
                        shareText("Link server " + safe(server.name), link))
                .setNegativeButton("Tutup", null));
    }

    /** Bitmap QR hitam di atas putih + quiet zone 4 modul. */
    private Bitmap qrBitmap(QrCode.Result qr) {
        int quiet = 4;
        int scale = Math.max(4, 720 / (qr.size + quiet * 2));
        int px = (qr.size + quiet * 2) * scale;
        int[] pixels = new int[px * px];
        for (int y = 0; y < px; y++) {
            int my = y / scale - quiet;
            for (int x = 0; x < px; x++) {
                int mx = x / scale - quiet;
                boolean dark = mx >= 0 && my >= 0
                        && mx < qr.size && my < qr.size
                        && qr.modules[my][mx];
                pixels[y * px + x] = dark ? Color.BLACK : Color.WHITE;
            }
        }
        return Bitmap.createBitmap(pixels, px, px, Bitmap.Config.ARGB_8888);
    }

    private void showRenameDialog(LinkParser.Server server) {
        EditText input = dialogInput("Nama server", safe(server.name), false);
        showGlass(new AlertDialog.Builder(this)
                .setTitle("Ganti nama")
                .setView(dialogWrap(input))
                .setPositiveButton("Simpan", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        toast("Nama tidak boleh kosong");
                        return;
                    }
                    synchronized (storeLock) {
                        List<LinkParser.Server> list = store.list();
                        for (LinkParser.Server s : list) {
                            if (s.id != null && s.id.equals(server.id)) s.name = name;
                        }
                        store.saveAll(list);
                    }
                    LogBus.log("Server diganti nama jadi: " + name);
                    renderServerList();
                })
                .setNegativeButton("Batal", null)
                );
    }

    private void duplicateServer(LinkParser.Server server) {
        try {
            LinkParser.Server copy = LinkParser.parse(safe(server.link));
            copy.name = safe(server.name) + " (salinan)";
            // Duplikat jadi server manual: tidak ikut terhapus/terganti
            // saat subscription diperbarui.
            copy.group = "";
            copy.subId = "";
            copy.pingMs = server.pingMs;
            synchronized (storeLock) {
                List<LinkParser.Server> list = store.list();
                list.add(copy);
                store.saveAll(list);
            }
            LogBus.log("Server diduplikat: " + copy.name);
            toast("Duplikat dibuat sebagai server manual (di luar subscription)");
            renderServerList();
        } catch (Exception e) {
            toast("Gagal duplikat: " + e.getMessage());
        }
    }

    private void showEditLinkDialog(LinkParser.Server server) {
        EditText input = dialogInput("Link server", safe(server.link), true);
        input.setMinLines(3);
        showGlass(new AlertDialog.Builder(this)
                .setTitle("Edit link")
                .setMessage("Link diparse ulang. Id, grup, dan subscription asal "
                        + "dipertahankan; nama mengikuti link baru dan ping direset.")
                .setView(dialogWrap(input))
                .setPositiveButton("Simpan", (dialog, which) -> {
                    try {
                        LinkParser.Server fresh = LinkParser.parse(
                                input.getText().toString().trim());
                        fresh.id = server.id;
                        fresh.group = safe(server.group);
                        fresh.subId = safe(server.subId);
                        fresh.pingMs = -1;
                        synchronized (storeLock) {
                            List<LinkParser.Server> list = store.list();
                            for (int i = 0; i < list.size(); i++) {
                                if (list.get(i).id != null
                                        && list.get(i).id.equals(server.id)) {
                                    list.set(i, fresh);
                                }
                            }
                            store.saveAll(list);
                        }
                        LogBus.log("Link server diedit: " + fresh.name
                                + " (" + subtitleOf(fresh) + ")");
                        toast("Server diperbarui: " + fresh.name);
                        renderServerList();
                    } catch (Exception e) {
                        LogBus.log("Edit link gagal: " + e.getMessage());
                        toast("Link tidak valid: " + e.getMessage());
                    }
                })
                .setNegativeButton("Batal", null)
                );
    }

    private void confirmDeleteServer(LinkParser.Server server) {
        String message = "Hapus server \"" + safe(server.name) + "\"?";
        if (LorongVpnService.running
                && safe(server.name).equals(LorongVpnService.runningServer)) {
            message += "\n\nServer ini sedang tersambung. Tunnel yang jalan tidak "
                    + "langsung putus, tapi servernya hilang dari daftar.";
        }
        showGlass(new AlertDialog.Builder(this)
                .setTitle("Hapus server")
                .setMessage(message)
                .setPositiveButton("Hapus", (dialog, which) -> {
                    synchronized (storeLock) {
                        List<LinkParser.Server> list = store.list();
                        list.removeIf(s -> s.id != null && s.id.equals(server.id));
                        store.saveAll(list);
                        if (server.id != null && server.id.equals(store.selectedId())) {
                            store.setSelectedId("");
                        }
                    }
                    LogBus.log("Server dihapus: " + server.name);
                    renderServerList();
                    renderSubscriptionList();
                })
                .setNegativeButton("Batal", null)
                );
    }

    // ---- Ping latensi TCP (tab Server) ----
    private void pingAllServers() {
        List<LinkParser.Server> servers = store.list();
        if (servers.isEmpty()) {
            toast("Belum ada server untuk di-ping");
            return;
        }
        if (pingAllRunning) return;
        pingAllRunning = true;
        pingAllCancel = false;
        pingAllTotal = servers.size();
        pingAllDone.set(0);
        updatePingAllButton();
        LogBus.log("Ping semua: " + servers.size() + " server, rata-rata "
                + PING_SERVER_SHOTS + " tembakan (latensi TCP langsung)…");
        for (LinkParser.Server server : servers) {
            pingServer(server, false);
        }
    }

    private void cancelPingAll() {
        if (!pingAllRunning || pingAllCancel) return;
        // Tembakan yang sedang jalan selesai dulu (maks timeout
        // 3 detik); tembakan + server berikutnya dihentikan.
        // Hasil yang sudah masuk tetap disimpan.
        pingAllCancel = true;
        updatePingAllButton();
        LogBus.log("Ping semua dibatalkan pengguna; menunggu tembakan "
                + "yang sedang jalan selesai…");
    }

    /**
     * Ping satu server: rata-rata PING_SERVER_SHOTS tembakan.
     * single=true dari menu server (toast hasil); false bagian dari
     * ping semua (progres done/total, bisa dibatalkan).
     */
    private void pingServer(LinkParser.Server server, boolean single) {
        if (single) toast("Ping " + safe(server.name) + " ("
                + PING_SERVER_SHOTS + " tembakan)…");
        pingPool.execute(() -> {
            long[] samples = new long[PING_SERVER_SHOTS];
            int attempted = 0;
            for (int i = 0; i < PING_SERVER_SHOTS; i++) {
                if (!single && pingAllCancel) break;
                if (i > 0 && !sleepGap(() -> !single && pingAllCancel)) break;
                samples[i] = tcpPingMs(server.address, server.port);
                attempted = i + 1;
            }
            PingStats.Stats stats = PingStats.compute(
                    java.util.Arrays.copyOf(samples, attempted));
            // Rata-rata dari yang valid; semua gagal dalam tes penuh
            // = -2 (bukan 0). Dibatalkan sebelum/sebagian tanpa
            // sampel valid: pingMs lama tidak ditimpa.
            if (stats.hasAverage) {
                savePingMs(server.id, stats.average);
            } else if (attempted == PING_SERVER_SHOTS) {
                savePingMs(server.id, -2);
            }
            handler.post(() -> {
                if (single) {
                    String shown = stats.hasAverage
                            ? "rata-rata " + stats.average + " ms ("
                                    + stats.valid + "/" + stats.total
                                    + " berhasil)"
                            : "timeout/gagal (" + stats.valid + "/"
                                    + stats.total + " berhasil)";
                    LogBus.log("Ping " + server.name + ": " + shown
                            + " (latensi TCP, " + PING_SERVER_SHOTS
                            + " tembakan)");
                    toast("Ping " + safe(server.name) + ": " + shown);
                    renderServerList();
                } else {
                    int done = pingAllDone.incrementAndGet();
                    boolean finished = done >= pingAllTotal;
                    if (finished) pingAllRunning = false;
                    updatePingAllButton();
                    // Gambar ulang daftar secukupnya saja supaya tidak
                    // jank saat servernya banyak; hasil akhir selalu
                    // digambar.
                    if (finished
                            || System.currentTimeMillis()
                                    - lastListRenderMs > 800) {
                        renderServerList();
                    }
                    if (finished) {
                        if (pingAllCancel) {
                            LogBus.log("Ping semua dibatalkan ("
                                    + done + "/" + pingAllTotal
                                    + " server diproses; hasil yang masuk "
                                    + "tetap disimpan).");
                            toast("Ping semua dibatalkan");
                        } else {
                            LogBus.log("Ping semua selesai (rata-rata "
                                    + PING_SERVER_SHOTS
                                    + " tembakan, latensi TCP).");
                            toast("Ping semua selesai");
                        }
                    }
                }
            });
        });
    }

    private void updatePingAllButton() {
        if (pingProgressText != null) {
            if (pingAllRunning) {
                pingProgressText.setVisibility(View.VISIBLE);
                pingProgressText.setText("Ping semua: "
                        + pingAllDone.get() + "/" + pingAllTotal
                        + " server selesai (rata-rata "
                        + PING_SERVER_SHOTS + " tembakan)"
                        + (pingAllCancel ? " — membatalkan…" : "…"));
            } else {
                pingProgressText.setVisibility(View.GONE);
            }
        }
        if (pingAllBtn == null) return;
        if (pingAllRunning) {
            // Tombol berubah jadi Batal + progres selesai/total.
            pingAllBtn.setText(pingAllCancel
                    ? "Membatalkan… (" + pingAllDone.get() + "/"
                            + pingAllTotal + ")"
                    : "Batal (" + pingAllDone.get() + "/"
                            + pingAllTotal + ")");
            pingAllBtn.setEnabled(!pingAllCancel);
        } else {
            pingAllBtn.setText("Ping semua");
            pingAllBtn.setEnabled(true);
        }
    }

    /** Latensi TCP connect; -2 bila timeout/gagal. Jalan di thread latar. */
    private long tcpPingMs(String address, int port) {
        long start = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(address, port), PING_TIMEOUT_MS);
            return Math.max(0, (System.nanoTime() - start) / 1_000_000L);
        } catch (Exception e) {
            return -2;
        }
    }

    // ---------------- Subscription ----------------
    private void renderSubscriptionList() {
        renderSubscriptionList(false);
    }

    private void renderSubscriptionList(boolean animateCards) {
        if (subscriptionContainer == null || !"servers".equals(page)) return;
        subscriptionContainer.removeAllViews();
        List<LinkParser.Subscription> subs = store.subscriptions();
        if (subs.isEmpty()) {
            TextView empty = text("Belum ada subscription.", 14, muted, false);
            subscriptionContainer.addView(empty, lpMatchWrapTop(12));
            return;
        }
        Map<String, Integer> counts = new HashMap<>();
        for (LinkParser.Server s : store.list()) {
            if (s.subId != null && !s.subId.isEmpty()) {
                counts.put(s.subId, counts.getOrDefault(s.subId, 0) + 1);
            }
        }
        for (int subIndex = 0; subIndex < subs.size(); subIndex++) {
            LinkParser.Subscription sub = subs.get(subIndex);
            LinearLayout card = card();
            TextView name = text(safe(sub.name), 16, onSurface, true);
            card.addView(name, lpMatchWrap());
            TextView url = text(safe(sub.url), 12, muted, false);
            card.addView(url, lpMatchWrapTop(4));
            String updated = sub.updatedAt > 0
                    ? new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US)
                    .format(new Date(sub.updatedAt))
                    : "belum pernah";
            TextView meta = text("Terakhir diperbarui: " + updated
                    + "  •  " + counts.getOrDefault(sub.id, 0) + " server",
                    13, muted, false);
            card.addView(meta, lpMatchWrapTop(4));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button update = smallButton("Perbarui");
            row.addView(update, lpWrap());
            update.setOnClickListener(v -> {
                List<LinkParser.Subscription> one = new ArrayList<>();
                one.add(sub);
                updateSubscriptions(one);
            });
            Button delete = smallButton("Hapus");
            LinearLayout.LayoutParams deleteLp = lpWrap();
            deleteLp.leftMargin = dp(8);
            row.addView(delete, deleteLp);
            delete.setOnClickListener(v -> confirmDeleteSubscription(sub,
                    counts.getOrDefault(sub.id, 0)));
            card.addView(row, lpMatchWrapTop(10));
            subscriptionContainer.addView(card, lpMatchWrapTop(12));
            if (animateCards && subIndex < 8 && Glass.animationsEnabled(this)) {
                Glass.animateIn(card, subIndex * 50L);
            }
        }
    }

    private void showAddSubscriptionDialog() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        wrap.setPadding(pad, dp(8), pad, 0);
        EditText nameInput = dialogInput("Nama subscription (mis. Akun SG)", "", false);
        wrap.addView(nameInput, lpMatchWrap());
        EditText urlInput = dialogInput("https://… URL subscription", "", true);
        urlInput.setMinLines(2);
        wrap.addView(urlInput, lpMatchWrapTop(10));
        showGlass(new AlertDialog.Builder(this)
                .setTitle("Tambah subscription")
                .setMessage("Setelah ditambah, isinya langsung diunduh. "
                        + "URL bisa berisi token akun — jangan dibagikan.")
                .setView(wrap)
                .setPositiveButton("Tambah & unduh", (dialog, which) -> {
                    String url = urlInput.getText().toString().trim();
                    String name = nameInput.getText().toString().trim();
                    if (!url.startsWith("http://") && !url.startsWith("https://")) {
                        toast("URL harus diawali http:// atau https://");
                        return;
                    }
                    if (name.isEmpty()) {
                        try {
                            String host = new URL(url).getHost();
                            name = host == null || host.isEmpty() ? "Subscription" : host;
                        } catch (Exception e) {
                            name = "Subscription";
                        }
                    }
                    LinkParser.Subscription sub = new LinkParser.Subscription();
                    sub.id = UUID.randomUUID().toString();
                    sub.name = name;
                    sub.url = url;
                    sub.updatedAt = 0;
                    synchronized (storeLock) {
                        List<LinkParser.Subscription> subs = store.subscriptions();
                        subs.add(sub);
                        store.saveSubscriptions(subs);
                    }
                    LogBus.log("Subscription ditambah: " + name);
                    renderSubscriptionList();
                    List<LinkParser.Subscription> one = new ArrayList<>();
                    one.add(sub);
                    updateSubscriptions(one);
                })
                .setNegativeButton("Batal", null)
                );
    }

    private void confirmDeleteSubscription(LinkParser.Subscription sub, int serverCount) {
        showGlass(new AlertDialog.Builder(this)
                .setTitle("Hapus subscription")
                .setMessage("Hapus subscription \"" + safe(sub.name) + "\"?\n\n"
                        + serverCount + " server dari grup ini ikut dihapus. "
                        + "Server manual/duplikat tidak terpengaruh.")
                .setPositiveButton("Hapus", (dialog, which) -> {
                    synchronized (storeLock) {
                        List<LinkParser.Subscription> subs = store.subscriptions();
                        subs.removeIf(s -> s.id != null && s.id.equals(sub.id));
                        store.saveSubscriptions(subs);
                        List<LinkParser.Server> list = store.list();
                        String selectedId = store.selectedId();
                        boolean selectedGone = false;
                        for (LinkParser.Server s : list) {
                            if (sub.id != null && sub.id.equals(s.subId)
                                    && s.id != null && s.id.equals(selectedId)) {
                                selectedGone = true;
                            }
                        }
                        list.removeIf(s -> sub.id != null && sub.id.equals(s.subId));
                        store.saveAll(list);
                        if (selectedGone) store.setSelectedId("");
                    }
                    LogBus.log("Subscription dihapus: " + sub.name
                            + " (beserta server grupnya)");
                    renderSubscriptionList();
                    renderServerList();
                })
                .setNegativeButton("Batal", null)
                );
    }

    /**
     * Unduh + parse subscription satu per satu di thread latar.
     * Gagal unduh/parse/konten kosong: data lama TIDAK dihapus,
     * kegagalan dilaporkan ke log + toast.
     */
    private void updateSubscriptions(List<LinkParser.Subscription> targets) {
        if (subscriptionBusy) {
            toast("Subscription sedang diperbarui, tunggu sebentar…");
            return;
        }
        subscriptionBusy = true;
        toast("Memperbarui subscription…");
        new Thread(() -> {
            List<String> summaries = new ArrayList<>();
            for (LinkParser.Subscription target : targets) {
                summaries.add(updateOneSubscription(target));
            }
            subscriptionBusy = false;
            handler.post(() -> {
                renderSubscriptionList();
                renderServerList();
                if (!isFinishing() && !isDestroyed()) {
                    toast(String.join("\n", summaries));
                }
            });
        }, "lorong-subscription").start();
    }

    /** @return ringkasan hasil untuk toast; detail masuk log. */
    private String updateOneSubscription(LinkParser.Subscription target) {
        String content;
        try {
            content = downloadText(target.url);
        } catch (Exception e) {
            String msg = "Subscription \"" + safe(target.name)
                    + "\" gagal diunduh: " + e.getMessage()
                    + ". Data lama dipertahankan.";
            LogBus.log(msg);
            return msg;
        }
        if (content == null || content.trim().isEmpty()) {
            String msg = "Subscription \"" + safe(target.name)
                    + "\" isinya kosong. Data lama dipertahankan.";
            LogBus.log(msg);
            return msg;
        }
        List<LinkParser.Server> fresh;
        try {
            fresh = LinkParser.parseSubscription(content, target.id, target.name);
        } catch (Exception e) {
            String msg = "Subscription \"" + safe(target.name)
                    + "\" gagal diparse: " + e.getMessage()
                    + ". Data lama dipertahankan.";
            LogBus.log(msg);
            return msg;
        }
        if (fresh == null || fresh.isEmpty()) {
            String msg = "Subscription \"" + safe(target.name)
                    + "\" tidak berisi server yang valid. Data lama dipertahankan.";
            LogBus.log(msg);
            return msg;
        }
        for (LinkParser.Server s : fresh) {
            s.subId = target.id;
            if (s.group == null || s.group.isEmpty()) s.group = target.name;
        }
        synchronized (storeLock) {
            // Subscription bisa saja dihapus pengguna selagi unduhan jalan;
            // jangan hidupkan lagi server grupnya.
            boolean stillExists = false;
            for (LinkParser.Subscription s : store.subscriptions()) {
                if (s.id != null && s.id.equals(target.id)) stillExists = true;
            }
            if (!stillExists) {
                String msg = "Subscription \"" + safe(target.name)
                        + "\" sudah dihapus, hasil unduhan dibuang.";
                LogBus.log(msg);
                return msg;
            }
            List<LinkParser.Server> list = store.list();
            String selectedId = store.selectedId();
            String selectedLink = null;
            for (LinkParser.Server s : list) {
                if (s.id != null && s.id.equals(selectedId)
                        && target.id != null && target.id.equals(s.subId)) {
                    selectedLink = s.link;
                }
            }
            list.removeIf(s -> target.id != null && target.id.equals(s.subId));
            list.addAll(fresh);
            store.saveAll(list);
            if (selectedLink != null) {
                String newSelectedId = "";
                for (LinkParser.Server s : fresh) {
                    if (selectedLink.equals(s.link)) {
                        newSelectedId = s.id;
                        break;
                    }
                }
                // Pilihan dipertahankan bila link yang sama masih ada;
                // kalau hilang, kosongkan supaya jatuh ke server pertama.
                store.setSelectedId(newSelectedId);
            }
            List<LinkParser.Subscription> subs = store.subscriptions();
            for (LinkParser.Subscription s : subs) {
                if (s.id != null && s.id.equals(target.id)) {
                    s.updatedAt = System.currentTimeMillis();
                }
            }
            store.saveSubscriptions(subs);
        }
        String msg = "Subscription \"" + safe(target.name) + "\": "
                + fresh.size() + " server.";
        LogBus.log("Subscription diperbarui: " + target.name
                + " (" + fresh.size() + " server)");
        return msg;
    }

    /**
     * Unduh teks (subscription) dengan batas ukuran. Redirect diikuti
     * manual (maks 5x) karena HttpURLConnection tidak mengikuti
     * redirect beda protokol (http -> https). Thread latar.
     */
    private String downloadText(String urlString) throws Exception {
        String current = urlString;
        for (int redirect = 0; redirect <= 5; redirect++) {
            HttpURLConnection conn =
                    (HttpURLConnection) new URL(current).openConnection();
            conn.setConnectTimeout(SUB_TIMEOUT_MS);
            conn.setReadTimeout(SUB_TIMEOUT_MS);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "Lorong/1.2.0");
            conn.setRequestProperty("Accept", "text/plain, */*");
            try {
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303
                        || code == 307 || code == 308) {
                    String location = conn.getHeaderField("Location");
                    if (location == null || location.trim().isEmpty()) {
                        throw new IllegalStateException(
                                "server redirect (HTTP " + code + ") tanpa tujuan");
                    }
                    current = new URL(new URL(current), location.trim()).toString();
                    continue;
                }
                if (code < 200 || code >= 300) {
                    throw new IllegalStateException("server menjawab HTTP " + code);
                }
                try (InputStream in = conn.getInputStream();
                     ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[16384];
                    int total = 0;
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        total += read;
                        if (total > SUB_MAX_BYTES) {
                            throw new IllegalStateException(
                                    "isi subscription terlalu besar (>8 MB)");
                        }
                        out.write(buffer, 0, read);
                    }
                    return new String(out.toByteArray(), StandardCharsets.UTF_8);
                }
            } finally {
                conn.disconnect();
            }
        }
        throw new IllegalStateException("terlalu banyak redirect dari server subscription");
    }

    // ---------------- Backup / restore ----------------
    private void startBackup() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "lorong-backup.json");
        try {
            startActivityForResult(intent, REQ_BACKUP);
        } catch (ActivityNotFoundException e) {
            toast("Tidak ada aplikasi file untuk menyimpan backup");
        }
    }

    private void startRestore() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/json", "text/plain"});
        try {
            startActivityForResult(intent, REQ_RESTORE);
        } catch (ActivityNotFoundException e) {
            toast("Tidak ada aplikasi file untuk membuka backup");
        }
    }

    private String buildBackupJson() throws Exception {
        JSONObject root = new JSONObject();
        root.put("app", "lorong");
        root.put("version", 1);
        JSONArray servers = new JSONArray();
        synchronized (storeLock) {
            for (LinkParser.Server s : store.list()) {
                JSONObject o = new JSONObject();
                o.put("name", safe(s.name));
                o.put("link", safe(s.link));
                o.put("group", safe(s.group));
                o.put("subId", safe(s.subId));
                o.put("manualEdited", s.manualEdited);
                servers.put(o);
            }
            JSONArray subs = new JSONArray();
            for (LinkParser.Subscription sub : store.subscriptions()) {
                JSONObject o = new JSONObject();
                o.put("name", safe(sub.name));
                o.put("url", safe(sub.url));
                subs.put(o);
            }
            root.put("servers", servers);
            root.put("subscriptions", subs);
        }
        return root.toString(2);
    }

    private void writeBackupTo(Uri uri) {
        new Thread(() -> {
            String message;
            try {
                String json = buildBackupJson();
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new IllegalStateException("file tidak bisa dibuka");
                    out.write(json.getBytes(StandardCharsets.UTF_8));
                }
                message = "Backup tersimpan.";
                LogBus.log("Backup server + subscription tersimpan ke file pilihan pengguna.");
            } catch (Exception e) {
                message = "Backup gagal: " + e.getMessage();
                LogBus.log(message);
            }
            final String shown = message;
            handler.post(() -> {
                if (!isFinishing() && !isDestroyed()) toast(shown);
            });
        }, "lorong-backup").start();
    }

    private void restoreFrom(Uri uri) {
        toast("Membaca file backup…");
        new Thread(() -> {
            String message;
            try {
                String content;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IllegalStateException("file tidak bisa dibuka");
                    content = readAllText(in, SUB_MAX_BYTES);
                }
                message = applyRestore(content);
            } catch (Exception e) {
                message = "Restore gagal: " + e.getMessage();
                LogBus.log(message);
            }
            final String shown = message;
            handler.post(() -> {
                renderServerList();
                renderSubscriptionList();
                if (!isFinishing() && !isDestroyed()) toast(shown);
            });
        }, "lorong-restore").start();
    }

    private String applyRestore(String content) throws Exception {
        JSONObject root = new JSONObject(content);
        JSONArray serverArr = root.optJSONArray("servers");
        JSONArray subArr = root.optJSONArray("subscriptions");
        if (serverArr == null && subArr == null) {
            throw new IllegalArgumentException(
                    "format file tidak dikenal (bukan backup Lorong?)");
        }

        // Parse server di luar kunci; yang invalid dilewati + dihitung.
        List<LinkParser.Server> parsed = new ArrayList<>();
        List<String[]> parsedMeta = new ArrayList<>();
        // {name, group, subId, manualEdited}
        int skipped = 0;
        if (serverArr != null) {
            for (int i = 0; i < serverArr.length(); i++) {
                JSONObject o = serverArr.optJSONObject(i);
                if (o == null) {
                    skipped++;
                    continue;
                }
                try {
                    LinkParser.Server s = LinkParser.parse(o.optString("link", ""));
                    parsed.add(s);
                    parsedMeta.add(new String[]{
                            o.optString("name", ""),
                            o.optString("group", ""),
                            o.optString("subId", ""),
                            String.valueOf(o.optBoolean("manualEdited", false))});
                } catch (Exception e) {
                    skipped++;
                }
            }
        }

        int subsAdded = 0;
        int subsExisting = 0;
        synchronized (storeLock) {
            // Subscription dulu: tambah yang URL-nya belum ada.
            List<LinkParser.Subscription> subs = store.subscriptions();
            Map<String, String> subIdByName = new HashMap<>();
            Set<String> knownUrls = new HashSet<>();
            for (LinkParser.Subscription s : subs) {
                knownUrls.add(safe(s.url));
                if (!safe(s.name).isEmpty()) subIdByName.put(s.name, s.id);
            }
            if (subArr != null) {
                for (int i = 0; i < subArr.length(); i++) {
                    JSONObject o = subArr.optJSONObject(i);
                    if (o == null) continue;
                    String url = o.optString("url", "").trim();
                    String name = o.optString("name", "").trim();
                    if (url.isEmpty()) continue;
                    if (knownUrls.contains(url)) {
                        subsExisting++;
                        continue;
                    }
                    LinkParser.Subscription sub = new LinkParser.Subscription();
                    sub.id = UUID.randomUUID().toString();
                    sub.name = name.isEmpty() ? "Subscription" : name;
                    sub.url = url;
                    sub.updatedAt = 0;
                    subs.add(sub);
                    knownUrls.add(url);
                    subIdByName.put(sub.name, sub.id);
                    subsAdded++;
                }
            }
            store.saveSubscriptions(subs);

            List<LinkParser.Server> list = store.list();
            boolean hadSelection = !store.selectedId().isEmpty();
            for (int i = 0; i < parsed.size(); i++) {
                LinkParser.Server s = parsed.get(i);
                String[] meta = parsedMeta.get(i);
                if (!meta[0].trim().isEmpty()) s.name = meta[0].trim();
                s.manualEdited = Boolean.parseBoolean(meta[3]);
                s.group = meta[1];
                // subId backup berasal dari perangkat lama; petakan lewat
                // nama grup ke subscription yang ada di perangkat ini
                // supaya update subscription nanti mengganti server ini.
                // Server hasil edit manual tidak ditempel lagi ke
                // subscription (hasil edit tidak boleh tertimpa update).
                String mapped = subIdByName.get(meta[1]);
                s.subId = mapped != null ? mapped : meta[2];
                if (s.group.isEmpty() || s.manualEdited) s.subId = "";
                if (s.manualEdited) s.group = "";
                list.add(s);
            }
            store.saveAll(list);
            if (!hadSelection && !parsed.isEmpty()) {
                store.setSelectedId(parsed.get(0).id);
            }
        }
        String message = "Restore selesai: " + parsed.size() + " server masuk, "
                + skipped + " dilewati (link invalid), "
                + subsAdded + " subscription ditambah"
                + (subsExisting > 0 ? ", " + subsExisting + " sudah ada" : "") + ".";
        LogBus.log(message);
        return message;
    }

    private String readAllText(InputStream in, int maxBytes) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        int total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) throw new IllegalStateException("file terlalu besar");
            out.write(buffer, 0, read);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Uri uri = data == null ? null : data.getData();
        switch (requestCode) {
            case REQ_VPN:
                if (resultCode == RESULT_OK) {
                    LinkParser.Server selected = selectedServer();
                    if (selected != null) launchVpnService(selected);
                } else {
                    LogBus.log("Izin VPN ditolak pengguna.");
                    toast("Izin VPN ditolak");
                }
                break;
            case REQ_BACKUP:
                if (resultCode == RESULT_OK && uri != null) writeBackupTo(uri);
                break;
            case REQ_RESTORE:
                if (resultCode == RESULT_OK && uri != null) restoreFrom(uri);
                break;
            case REQ_EXPORT_LOG:
                if (resultCode == RESULT_OK && uri != null) exportLogTo(uri);
                break;
            default:
                break;
        }
    }

    // ---------------- Log ----------------
    private void renderLog() {
        LinearLayout inner = new LinearLayout(this);
        scrollPage(inner);

        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText filterInput = pageInput("Filter kata di log…", false);
        filterInput.setText(logFilter);
        filterInput.setSelection(filterInput.getText().length());
        filterRow.addView(filterInput, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button applyFilter = smallButton("Terapkan");
        LinearLayout.LayoutParams applyLp = lpWrap();
        applyLp.leftMargin = dp(8);
        filterRow.addView(applyFilter, applyLp);
        applyFilter.setOnClickListener(v -> {
            logFilter = filterInput.getText().toString();
            refreshLogText();
        });
        Button clearFilter = smallButton("Bersihkan filter");
        LinearLayout.LayoutParams clearFilterLp = lpWrap();
        clearFilterLp.leftMargin = dp(8);
        filterRow.addView(clearFilter, clearFilterLp);
        clearFilter.setOnClickListener(v -> {
            filterInput.setText("");
            logFilter = "";
            refreshLogText();
        });
        inner.addView(filterRow, lpMatchWrap());

        TextView filterNote = text(
                "Filter hanya mengubah tampilan (log asli tidak dihapus). "
                        + "Salin/Bagikan/Ekspor mengikuti filter yang sedang tampil.",
                12, muted, false);
        inner.addView(filterNote, lpMatchWrapTop(6));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        Button copy = smallButton("Salin");
        row1.addView(copy, weightLp());
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Log Lorong", filteredLogText()));
            }
            toast("Log disalin");
        });
        Button share = smallButton("Bagikan");
        row1.addView(share, weightLpLeft());
        share.setOnClickListener(v -> shareText("Log Lorong", filteredLogText()));
        Button export = smallButton("Ekspor file");
        row1.addView(export, weightLpLeft());
        export.setOnClickListener(v -> startExportLog());
        inner.addView(row1, lpMatchWrapTop(12));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        Button refresh = smallButton("Muat ulang");
        row2.addView(refresh, weightLp());
        refresh.setOnClickListener(v -> refreshLogText());
        Button clear = smallButton("Bersihkan log");
        row2.addView(clear, weightLpLeft());
        clear.setOnClickListener(v -> showGlass(new AlertDialog.Builder(this)
                .setTitle("Bersihkan log")
                .setMessage("Semua log dihapus permanen. Lanjutkan?")
                .setPositiveButton("Bersihkan", (dialog, which) -> {
                    LogBus.clear();
                    refreshLogText();
                })
                .setNegativeButton("Batal", null)
                ));
        Button crashLog = smallButton("Log crash");
        row2.addView(crashLog, weightLpLeft());
        crashLog.setOnClickListener(v ->
                startActivity(new Intent(this, CrashLogActivity.class)));
        inner.addView(row2, lpMatchWrapTop(8));

        LinearLayout logCard = card();
        logEmptyView = emptyState("Log kosong",
                "Belum ada catatan. Aktivitas connect dan error akan muncul di sini.");
        // Teks keadaan kosong bisa diganti saat filter tidak cocok.
        logEmptyText = (TextView) logEmptyView.getChildAt(1);
        logCard.addView(logEmptyView, lpMatchWrap());
        logTruncationNote = text("", 12, muted, false);
        logTruncationNote.setVisibility(View.GONE);
        logCard.addView(logTruncationNote, lpMatchWrap());
        logTextView = text("", 13, onSurface, false);
        logTextView.setTypeface(Typeface.MONOSPACE);
        // Sengaja TIDAK selectable: seleksi teks raksasa mahal di
        // layout/input dan menyumbang lag pindah menu (v1.3.3);
        // tombol Salin/Bagikan/Ekspor sudah mencakup kebutuhan itu.
        logCard.addView(logTextView, lpMatchWrapTop(6));
        inner.addView(logCard, lpMatchWrapTop(16));
        refreshLogText();
    }

    /** Perbarui teks log saja; kotak filter tidak disentuh, tanpa animasi ulang. */
    private void refreshLogText() {
        if (logTextView == null || !"log".equals(page)) return;
        String full = LogBus.text();
        String shown = filteredLogText(full);
        boolean emptyLog = full.trim().isEmpty();
        boolean noMatch = !emptyLog && shown.startsWith("(tidak ada baris log");
        if (emptyLog || noMatch) {
            logTextView.setVisibility(View.GONE);
            if (logTruncationNote != null) {
                logTruncationNote.setVisibility(View.GONE);
            }
            lastLogDisplayText = null;
            if (logEmptyView != null) {
                logEmptyView.setVisibility(View.VISIBLE);
                if (logEmptyText != null) {
                    logEmptyText.setText(emptyLog ? "Log kosong"
                            : "Tidak ada yang cocok");
                }
                if (logEmptyView.getChildCount() > 2
                        && logEmptyView.getChildAt(2) instanceof TextView) {
                    ((TextView) logEmptyView.getChildAt(2)).setText(emptyLog
                            ? "Belum ada catatan. Aktivitas connect dan error "
                                    + "akan muncul di sini."
                            : "Tidak ada baris log yang cocok dengan filter. "
                                    + "Log asli tidak dihapus.");
                }
            }
        } else {
            if (logEmptyView != null) logEmptyView.setVisibility(View.GONE);
            logTextView.setVisibility(View.VISIBLE);
            // Tampilan dibatasi baris terakhir (LogDisplay); teks
            // penuh hasil filter tetap untuk Salin/Bagikan/Ekspor.
            LogDisplay.Result display = LogDisplay.cap(shown);
            if (logTruncationNote != null) {
                logTruncationNote.setText(display.note());
                logTruncationNote.setVisibility(
                        display.truncated ? View.VISIBLE : View.GONE);
            }
            // Jangan setText ulang teks besar yang sama: layout
            // ulang teks log adalah inti lag pindah menu v1.3.3.
            if (!display.text.equals(lastLogDisplayText)) {
                lastLogDisplayText = display.text;
                logTextView.setText(display.text);
            }
        }
    }

    private String filteredLogText() {
        return filteredLogText(LogBus.text());
    }

    private String filteredLogText(String full) {
        String filter = logFilter.trim().toLowerCase(Locale.ROOT);
        if (filter.isEmpty()) return full;
        StringBuilder sb = new StringBuilder();
        for (String line : full.split("\n")) {
            if (line.toLowerCase(Locale.ROOT).contains(filter)) {
                sb.append(line).append('\n');
            }
        }
        return sb.length() == 0
                ? "(tidak ada baris log yang cocok dengan filter)\n" : sb.toString();
    }

    private void startExportLog() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "lorong-log.txt");
        try {
            startActivityForResult(intent, REQ_EXPORT_LOG);
        } catch (ActivityNotFoundException e) {
            toast("Tidak ada aplikasi file untuk menyimpan log");
        }
    }

    private void exportLogTo(Uri uri) {
        final String content = filteredLogText();
        new Thread(() -> {
            String message;
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException("file tidak bisa dibuka");
                out.write(content.getBytes(StandardCharsets.UTF_8));
                message = "Log diekspor ke file.";
            } catch (Exception e) {
                message = "Ekspor log gagal: " + e.getMessage();
            }
            final String shown = message;
            LogBus.log(shown);
            handler.post(() -> {
                if (!isFinishing() && !isDestroyed()) toast(shown);
            });
        }, "lorong-log-export").start();
    }

    // ---------------- Pengaturan ----------------
    private void renderSettings() {
        LinearLayout inner = new LinearLayout(this);
        scrollPage(inner);
        final Settings settings = Settings.load(this);

        TextView note = text(
                "Perubahan pengaturan di halaman ini tersimpan otomatis dan "
                        + "berlaku saat connect berikutnya (koneksi yang sedang "
                        + "jalan tidak berubah).",
                13, muted, false);
        inner.addView(note, lpMatchWrap());

        // ---- Routing ----
        LinearLayout routingCard = card();
        inner.addView(routingCard, lpMatchWrapTop(20));
        routingCard.addView(sectionTitle("Mode routing"), lpMatchWrap());
        RadioGroup routingGroup = new RadioGroup(this);
        routingGroup.setOrientation(RadioGroup.VERTICAL);
        String[][] routingOptions = {
                {"global", "Global (default)",
                        "Semua trafik aplikasi lewat tunnel ke server."},
                {"rule", "Rule",
                        "Sebagian trafik (mis. jaringan lokal) jalan langsung, "
                                + "sisanya lewat tunnel sesuai aturan bawaan."},
                {"direct", "Direct",
                        "Trafik diteruskan langsung tanpa lewat server proxy, "
                                + "walau tunnel tersambung. Buat tes/perbandingan."}};
        for (String[] option : routingOptions) {
            RadioButton radio = radioButton(option[1] + "\n" + option[2]);
            radio.setTag(option[0]);
            radio.setChecked(option[0].equals(settings.routingMode));
            RadioGroup.LayoutParams radioLp = new RadioGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            radioLp.topMargin = dp(8);
            routingGroup.addView(radio, radioLp);
        }
        routingGroup.setOnCheckedChangeListener((group, checkedId) -> {
            View checked = group.findViewById(checkedId);
            if (checked == null || checked.getTag() == null) return;
            settings.routingMode = String.valueOf(checked.getTag());
            settings.save(this);
            LogBus.log("Pengaturan routing: " + settings.routingMode
                    + " (berlaku connect berikutnya)");
        });
        routingCard.addView(routingGroup, lpMatchWrapTop(12));

        // ---- DNS ----
        LinearLayout dnsCard = card();
        inner.addView(dnsCard, lpMatchWrapTop(14));
        dnsCard.addView(sectionTitle("DNS"), lpMatchWrap());
        RadioGroup dnsGroup = new RadioGroup(this);
        dnsGroup.setOrientation(RadioGroup.VERTICAL);
        String[][] dnsOptions = {
                {"cloudflare", "Cloudflare (1.1.1.1)"},
                {"google", "Google (8.8.8.8)"},
                {"custom", "Custom (isi sendiri di bawah)"}};
        for (String[] option : dnsOptions) {
            RadioButton radio = radioButton(option[1]);
            radio.setTag(option[0]);
            radio.setChecked(option[0].equals(settings.dnsMode));
            RadioGroup.LayoutParams radioLp = new RadioGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            radioLp.topMargin = dp(8);
            dnsGroup.addView(radio, radioLp);
        }
        dnsCard.addView(dnsGroup, lpMatchWrapTop(12));

        EditText dnsCustomInput = pageInput("DNS custom, mis. 9.9.9.9 atau dns.contoh.id", false);
        dnsCustomInput.setText(safe(settings.dnsCustom));
        dnsCustomInput.setEnabled("custom".equals(settings.dnsMode));
        dnsCard.addView(dnsCustomInput, lpMatchWrapTop(12));
        Button dnsSaveBtn = secondaryButton("Pakai DNS custom ini");
        dnsSaveBtn.setEnabled("custom".equals(settings.dnsMode));
        dnsCard.addView(dnsSaveBtn, lpMatchWrapTop(10));
        dnsSaveBtn.setOnClickListener(v -> {
            String value = dnsCustomInput.getText().toString().trim();
            if (!isValidDnsHost(value)) {
                toast("Format DNS tidak valid. Isi alamat IP (mis. 9.9.9.9) "
                        + "atau hostname (mis. dns.contoh.id), tanpa https:// dan tanpa port.");
                return;
            }
            settings.dnsCustom = value;
            settings.dnsMode = "custom";
            settings.save(this);
            LogBus.log("Pengaturan DNS custom disimpan (berlaku connect berikutnya)");
            toast("DNS custom disimpan, berlaku connect berikutnya");
        });
        dnsGroup.setOnCheckedChangeListener((group, checkedId) -> {
            View checked = group.findViewById(checkedId);
            if (checked == null || checked.getTag() == null) return;
            String mode = String.valueOf(checked.getTag());
            boolean custom = "custom".equals(mode);
            dnsCustomInput.setEnabled(custom);
            dnsSaveBtn.setEnabled(custom);
            if (custom) {
                if (isValidDnsHost(safe(settings.dnsCustom))) {
                    settings.dnsMode = "custom";
                    settings.save(this);
                    LogBus.log("Pengaturan DNS: custom (berlaku connect berikutnya)");
                } else {
                    toast("Isi DNS custom yang valid lalu tekan "
                            + "\"Pakai DNS custom ini\" supaya aktif");
                }
            } else {
                settings.dnsMode = mode;
                settings.save(this);
                LogBus.log("Pengaturan DNS: " + mode + " (berlaku connect berikutnya)");
            }
        });

        // ---- Switch lain ----
        LinearLayout connectionCard = card();
        inner.addView(connectionCard, lpMatchWrapTop(14));
        connectionCard.addView(sectionTitle("Koneksi"), lpMatchWrap());
        Switch muxSwitch = settingsSwitch(
                "Mux\nGabungkan banyak koneksi dalam satu koneksi ke server. "
                        + "Bisa lebih ringan, tapi tidak semua server cocok.",
                settings.mux);
        connectionCard.addView(muxSwitch, lpMatchWrapTop(12));
        muxSwitch.setOnCheckedChangeListener((button, checked) -> {
            settings.mux = checked;
            settings.save(this);
            LogBus.log("Pengaturan mux: " + (checked ? "nyala" : "mati")
                    + " (berlaku connect berikutnya)");
        });
        Switch reconnectSwitch = settingsSwitch(
                "Sambung ulang otomatis\nBila koneksi putus di tengah jalan, "
                        + "Lorong mencoba menyambung lagi sendiri.",
                settings.autoReconnect);
        connectionCard.addView(reconnectSwitch, lpMatchWrapTop(10));
        reconnectSwitch.setOnCheckedChangeListener((button, checked) -> {
            settings.autoReconnect = checked;
            settings.save(this);
            LogBus.log("Pengaturan sambung ulang otomatis: "
                    + (checked ? "nyala" : "mati"));
        });
        Switch bootSwitch = settingsSwitch(
                "Mulai setelah boot\nSetelah HP menyala ulang, Lorong menyambung "
                        + "sendiri ke server terpilih. Hanya bekerja bila izin VPN "
                        + "sudah pernah diberikan; kalau belum, buka aplikasi dan "
                        + "sambungkan manual dulu sekali.",
                settings.bootStart);
        connectionCard.addView(bootSwitch, lpMatchWrapTop(10));
        bootSwitch.setOnCheckedChangeListener((button, checked) -> {
            settings.bootStart = checked;
            settings.save(this);
            LogBus.log("Pengaturan mulai setelah boot: " + (checked ? "nyala" : "mati"));
        });

        // ---- Tampilan ----
        LinearLayout displayCard = card();
        inner.addView(displayCard, lpMatchWrapTop(14));
        displayCard.addView(sectionTitle("Tampilan"), lpMatchWrap());
        Button themeBtn = secondaryButton(dark ? "Ganti ke terang" : "Ganti ke gelap");
        displayCard.addView(themeBtn, lpMatchWrapTop(12));
        themeBtn.setOnClickListener(v -> toggleTheme("settings"));
        Switch hapticSwitch = settingsSwitch(
                "Getaran sentuh\nGetaran ringan saat ganti tab dan saat "
                        + "menyambung/memutuskan koneksi.",
                settings.haptic);
        displayCard.addView(hapticSwitch, lpMatchWrapTop(10));
        hapticSwitch.setOnCheckedChangeListener((button, checked) -> {
            settings.haptic = checked;
            settings.save(this);
            if (checked) haptic(button);
            LogBus.log("Pengaturan getaran sentuh: " + (checked ? "nyala" : "mati"));
        });

        // ---- Per-app ----
        LinearLayout perAppCard = card();
        inner.addView(perAppCard, lpMatchWrapTop(14));
        perAppCard.addView(sectionTitle("Aplikasi yang lewat VPN"), lpMatchWrap());
        TextView perAppNote = text(
                "Kosong = semua aplikasi lewat VPN. Centang aplikasi tertentu "
                        + "kalau hanya aplikasi itu yang boleh lewat VPN. "
                        + "Berlaku saat connect berikutnya.",
                14, muted, false);
        perAppCard.addView(perAppNote, lpMatchWrapTop(6));

        Set<String> allowed = new HashSet<>(
                uiPrefs.getStringSet("per_app_allowed", new HashSet<>()));
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        Map<String, String> appLabels = new HashMap<>();
        for (ResolveInfo info : pm.queryIntentActivities(launcher, 0)) {
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || appLabels.containsKey(pkg)) continue;
            try {
                ApplicationInfo app = pm.getApplicationInfo(pkg, 0);
                appLabels.put(pkg, String.valueOf(pm.getApplicationLabel(app)));
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        List<String> packages = new ArrayList<>(appLabels.keySet());
        Collections.sort(packages, Comparator.comparing(
                pkg -> appLabels.get(pkg), String.CASE_INSENSITIVE_ORDER));
        for (String pkg : packages) {
            CheckBox box = new CheckBox(this);
            box.setText(appLabels.get(pkg) + "\n" + pkg);
            box.setTextColor(onSurface);
            box.setTextSize(14);
            box.setButtonTintList(ColorStateList.valueOf(accent));
            box.setChecked(allowed.contains(pkg));
            box.setBackground(Glass.drawable(this, dark, 18, surface, false));
            box.setPadding(dp(12), dp(10), dp(12), dp(10));
            box.setOnCheckedChangeListener((button, checked) -> {
                Set<String> current = new HashSet<>(
                        uiPrefs.getStringSet("per_app_allowed", new HashSet<>()));
                if (checked) current.add(pkg);
                else current.remove(pkg);
                uiPrefs.edit().putStringSet("per_app_allowed", current).apply();
                LogBus.log("Per-app: " + current.size() + " aplikasi dipilih.");
            });
            perAppCard.addView(box, lpMatchWrapTop(8));
        }

        TextView about = text(
                "\nLorong v1.2.0 • Mesin Xray core (libv2ray resmi AndroidLibXrayLite). "
                        + "Mendukung VLESS, VMess, Trojan, dan Shadowsocks. "
                        + "Config server tersimpan lokal di HP ini saja.",
                13, muted, false);
        inner.addView(about, lpMatchWrapTop(16));
    }

    /** Validasi sederhana: alamat IPv4/IPv6 atau hostname. */
    private boolean isValidDnsHost(String value) {
        if (value == null) return false;
        String host = value.trim();
        if (host.isEmpty() || host.length() > 253) return false;
        if (host.contains(" ") || host.contains("/") || host.contains("_")) return false;
        if (host.contains(":")) {
            // IPv6 sederhana: hanya hex dan titik dua, minimal dua titik dua.
            return host.matches("[0-9a-fA-F:]+")
                    && host.indexOf(':') != host.lastIndexOf(':');
        }
        String[] labels = host.split("\\.", -1);
        boolean allNumeric = true;
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63) return false;
            if (!label.matches("[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?")) return false;
            if (!label.matches("[0-9]+")) allNumeric = false;
        }
        if (allNumeric) {
            // Deretan angka harus IPv4 yang benar (4 oktet, tiap oktet <= 255).
            if (labels.length != 4) return false;
            for (String label : labels) {
                try {
                    if (Integer.parseInt(label) > 255) return false;
                } catch (NumberFormatException e) {
                    return false;
                }
            }
        }
        return true;
    }

    // ---------------- helper UI ----------------
    private LinearLayout.LayoutParams lpWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams lpMatchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams lpMatchWrapTop(int topMarginDp) {
        LinearLayout.LayoutParams lp = lpMatchWrap();
        lp.topMargin = dp(topMarginDp);
        return lp;
    }

    private LinearLayout.LayoutParams lpMatchHeight(int heightPx) {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, heightPx);
    }

    private LinearLayout.LayoutParams lpMatchHeightTop(int heightPx, int topMarginDp) {
        LinearLayout.LayoutParams lp = lpMatchHeight(heightPx);
        lp.topMargin = dp(topMarginDp);
        return lp;
    }

    private LinearLayout.LayoutParams weightLp() {
        return new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private LinearLayout.LayoutParams weightLpLeft() {
        LinearLayout.LayoutParams lp = weightLp();
        lp.leftMargin = dp(8);
        return lp;
    }

    private LinearLayout card() {
        return card(false);
    }

    private LinearLayout card(boolean selected) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Glass.drawable(this, dark, 26,
                selected ? accent : surface, selected));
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

    private TextView sectionTitle(String value) {
        return text(value, 17, onSurface, true);
    }

    /** Pill kecil berwarna (badge protokol / indikator ping / grup). */
    private TextView pill(String label, int color) {
        TextView view = text(label, 12, color, true);
        stylePill(view, label, color);
        return view;
    }

    private void stylePill(TextView view, String label, int color) {
        view.setText(label);
        view.setTextColor(color);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable bgPill = new GradientDrawable();
        bgPill.setColor(Color.argb(dark ? 52 : 38,
                Color.red(color), Color.green(color), Color.blue(color)));
        bgPill.setCornerRadius(dp(999));
        bgPill.setStroke(Math.max(1, dp(1)), Color.argb(dark ? 110 : 90,
                Color.red(color), Color.green(color), Color.blue(color)));
        view.setBackground(bgPill);
    }

    /** Warna badge per protokol: berbeda tapi tetap harmonis. */
    private int protocolColor(String protocol) {
        String proto = safe(protocol).toLowerCase(Locale.ROOT);
        switch (proto) {
            case "vless":
                return dark ? Color.rgb(110, 180, 255) : Color.rgb(18, 92, 198);
            case "vmess":
                return dark ? Color.rgb(196, 160, 255) : Color.rgb(112, 62, 210);
            case "trojan":
                return dark ? Color.rgb(255, 183, 110) : Color.rgb(186, 92, 2);
            case "shadowsocks":
            case "ss":
                return dark ? Color.rgb(255, 140, 185) : Color.rgb(198, 38, 108);
            default:
                return muted;
        }
    }

    /** Warna indikator ping: hijau <150, kuning 150-400, merah >400/gagal. */
    private int pingColor(long pingMs) {
        if (pingMs >= 0 && pingMs < 150) {
            return dark ? Color.rgb(124, 242, 192) : Color.rgb(8, 110, 70);
        }
        if (pingMs >= 150 && pingMs <= 400) {
            return dark ? Color.rgb(255, 214, 110) : Color.rgb(168, 108, 0);
        }
        if (pingMs > 400 || pingMs == -2) {
            return dark ? Color.rgb(255, 140, 140) : Color.rgb(196, 40, 40);
        }
        return muted; // belum dites
    }

    /** Keadaan kosong: ikon besar + judul + penjelasan (tengah). */
    private LinearLayout emptyState(String title, String description) {
        LinearLayout empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER_HORIZONTAL);
        empty.setPadding(dp(16), dp(22), dp(16), dp(22));
        Glass.IconView icon = new Glass.IconView(this, "empty", muted);
        empty.addView(icon, new LinearLayout.LayoutParams(dp(56), dp(56)));
        TextView titleView = text(title, 16, onSurface, true);
        titleView.setGravity(Gravity.CENTER);
        empty.addView(titleView, lpMatchWrapTop(12));
        TextView descView = text(description, 13, muted, false);
        descView.setGravity(Gravity.CENTER);
        empty.addView(descView, lpMatchWrapTop(5));
        return empty;
    }

    private Button primaryButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setBackground(Glass.primaryDrawable(this, dark, 19, accent));
        button.setTextColor(onAccent);
        button.setPadding(dp(16), dp(10), dp(16), dp(10));
        Glass.pressFeedback(button);
        return button;
    }

    private Button secondaryButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setBackground(Glass.drawable(this, dark, 19, surface, false));
        button.setTextColor(accent);
        button.setPadding(dp(14), dp(9), dp(14), dp(9));
        Glass.pressFeedback(button);
        return button;
    }

    private Button smallButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setBackground(Glass.drawable(this, dark, 16, surface, false));
        button.setTextColor(accent);
        button.setPadding(dp(16), dp(7), dp(16), dp(7));
        Glass.pressFeedback(button);
        return button;
    }

    /** EditText di halaman (mengikuti tema aplikasi). */
    private EditText pageInput(String hint, boolean multiline) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setHintTextColor(muted);
        input.setTextColor(onSurface);
        input.setTextSize(15);
        input.setBackground(Glass.drawable(this, dark, 18, surface, false));
        input.setPadding(dp(14), dp(11), dp(14), dp(11));
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        if (multiline) input.setGravity(Gravity.TOP | Gravity.START);
        return input;
    }

    /**
     * EditText di dialog: latar dialog sekarang kaca mengikuti tema,
     * jadi warna teks disesuaikan tema aplikasi supaya tetap terbaca.
     */
    private EditText dialogInput(String hint, String prefill, boolean multiline) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setHintTextColor(muted);
        input.setTextColor(onSurface);
        input.setTextSize(15);
        input.setBackground(Glass.drawable(this, dark, 16, surface, false));
        input.setPadding(dp(14), dp(11), dp(14), dp(11));
        input.setText(prefill);
        input.setSelection(input.getText().length());
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        if (multiline) input.setGravity(Gravity.TOP | Gravity.START);
        return input;
    }

    private LinearLayout dialogWrap(EditText input) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        wrap.setPadding(pad, dp(8), pad, 0);
        wrap.addView(input, lpMatchWrap());
        return wrap;
    }

    /** Tampilkan AlertDialog dengan latar kaca + dim, teks mengikuti tema. */
    private AlertDialog showGlass(AlertDialog.Builder builder) {
        AlertDialog dialog = builder.create();
        showGlass(dialog);
        return dialog;
    }

    private void showGlass(AlertDialog dialog) {
        dialog.show();
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(
                Glass.drawable(this, dark, 28, surface, false));
        window.setDimAmount(0.45f);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        tintDialogText(window.getDecorView());
        // Item list (menu server) baru dibuat saat layout; tint ulang setelahnya.
        window.getDecorView().post(() -> tintDialogText(window.getDecorView()));
    }

    /** Samakan warna teks dialog bawaan sistem dengan tema kaca. */
    private void tintDialogText(View view) {
        if (view instanceof Button) {
            ((Button) view).setTextColor(accent);
        } else if (view instanceof EditText) {
            ((EditText) view).setTextColor(onSurface);
            ((EditText) view).setHintTextColor(muted);
        } else if (view instanceof TextView) {
            ((TextView) view).setTextColor(onSurface);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                tintDialogText(group.getChildAt(i));
            }
        }
    }

    private RadioButton radioButton(String label) {
        RadioButton radio = new RadioButton(this);
        radio.setText(label);
        radio.setTextColor(onSurface);
        radio.setTextSize(15);
        radio.setButtonTintList(ColorStateList.valueOf(accent));
        radio.setBackground(Glass.drawable(this, dark, 18, surface, false));
        radio.setPadding(dp(12), dp(10), dp(12), dp(10));
        return radio;
    }

    private Switch settingsSwitch(String label, boolean checked) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextColor(onSurface);
        sw.setTextSize(15);
        sw.setChecked(checked);
        sw.setThumbTintList(ColorStateList.valueOf(accent));
        sw.setTrackTintList(ColorStateList.valueOf(outline));
        sw.setBackground(Glass.drawable(this, dark, 18, surface, false));
        sw.setPadding(dp(14), dp(11), dp(14), dp(11));
        return sw;
    }

    private void shareText(String title, String content) {
        if (content == null || content.trim().isEmpty()) {
            toast("Tidak ada yang bisa dibagikan");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, title);
        intent.putExtra(Intent.EXTRA_TEXT, content);
        try {
            startActivity(Intent.createChooser(intent, title));
        } catch (ActivityNotFoundException e) {
            toast("Tidak ada aplikasi untuk berbagi");
        }
    }

    private String subtitleOf(LinkParser.Server s) {
        String protocol = safe(s.protocol);
        return (protocol.isEmpty() ? "?" : protocol.toUpperCase(Locale.ROOT))
                + "  •  " + safe(s.address) + ":" + s.port;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String formatDuration(long ms) {
        if (ms < 0) ms = 0;
        long totalSec = ms / 1000;
        long hours = totalSec / 3600;
        long minutes = (totalSec % 3600) / 60;
        long seconds = totalSec % 60;
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double value = bytes;
        String[] units = {"KB", "MB", "GB", "TB"};
        int unit = -1;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return String.format(new Locale("in", "ID"), "%.1f %s", value, units[unit]);
    }

    private String formatSpeed(double bps) {
        return formatBytes(Math.round(bps)) + "/s";
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
