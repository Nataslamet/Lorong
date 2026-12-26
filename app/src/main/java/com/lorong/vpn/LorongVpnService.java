package com.lorong.vpn;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.TrafficStats;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import go.Seq;
import libv2ray.CoreCallbackHandler;
import libv2ray.CoreController;
import libv2ray.Libv2ray;

/**
 * VpnService + Xray core (libv2ray resmi AndroidLibXrayLite).
 * TUN fd diserahkan langsung ke core; tidak ada tun2socks terpisah.
 *
 * Auto-reconnect: bila Settings.autoReconnect aktif, thread monitor
 * memeriksa core tiap 5 detik setelah koneksi berhasil. Core yang mati
 * sendiri disambung ulang (config + server sama) maks 3 kali jeda 3
 * detik. Start awal yang gagal TIDAK di-reconnect. Stop oleh pengguna
 * (ACTION_STOP/onRevoke/onDestroy) menaikkan sessionGen sehingga
 * monitor dan percobaan reconnect yang sedang menunggu langsung batal.
 */
public final class LorongVpnService extends VpnService {
    public static final String ACTION_START = "com.lorong.vpn.START";
    public static final String ACTION_STOP = "com.lorong.vpn.STOP";
    public static final String EXTRA_CONFIG = "config";
    public static final String EXTRA_SERVER_NAME = "server_name";

    private static final String CHANNEL_ID = "lorong_vpn";
    private static final int NOTIF_ID = 1001;

    // Ukuran geo data dari deps/libv2ray.aar (SHA-256 diverifikasi
    // build.sh). Dipakai untuk memutuskan ekstrak ulang dari assets.
    private static final long GEOIP_SIZE = 16_427_050L;
    private static final long GEOSITE_SIZE = 11_723_643L;

    private static final long MONITOR_INTERVAL_MS = 5_000L;
    private static final long RECONNECT_DELAY_MS = 3_000L;
    private static final int RECONNECT_MAX_ATTEMPTS = 3;

    public static volatile boolean running = false;
    public static volatile String runningServer = "";
    public static volatile String lastError = "";
    /** Waktu core berhasil start (epoch ms); 0 bila tidak tersambung. */
    public static volatile long connectedAtMs = 0;
    /** Baseline TrafficStats uid saat tersambung; -1 bila UNSUPPORTED. */
    public static volatile long sessionRxBaseline = 0;
    public static volatile long sessionTxBaseline = 0;

    private volatile ParcelFileDescriptor tunInterface;
    private volatile CoreController coreController;
    private static boolean envInitialized = false;

    /**
     * Generasi sesi: naik pada tiap ACTION_START dan tiap stop oleh
     * pengguna/sistem. Thread start/monitor membawa gen-nya; bila gen
     * sudah berganti, pekerjaan lama batal dan tidak menyentuh TUN.
     */
    private volatile int sessionGen = 0;
    private volatile boolean stopRequested = true;
    private volatile Thread monitorThread;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        LogBus.init(this);
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            requestStop();
            stopTunnel();
            stopSelf();
            return START_NOT_STICKY;
        }
        String config = intent == null ? null : intent.getStringExtra(EXTRA_CONFIG);
        String serverName = intent == null ? "" : intent.getStringExtra(EXTRA_SERVER_NAME);
        if (config == null) {
            LogBus.log("Start tanpa config, diabaikan.");
            stopSelf();
            return START_NOT_STICKY;
        }
        stopRequested = false;
        final int gen = ++sessionGen;
        final String name = serverName == null ? "" : serverName;
        startForeground(NOTIF_ID, buildNotification("Menyambungkan…"));
        new Thread(() -> startTunnel(config, name, gen, false), "lorong-start").start();
        return START_STICKY;
    }

    /** Tandai stop pengguna/sistem: batalkan monitor + reconnect. */
    private void requestStop() {
        stopRequested = true;
        sessionGen++;
        Thread monitor = monitorThread;
        if (monitor != null) monitor.interrupt();
    }

    /**
     * Satu percobaan connect. Tersinkronisasi penuh supaya tidak pernah
     * ada dua TUN; thread monitor tidak memegang lock saat tidur, jadi
     * stop pengguna hanya menunggu percobaan yang sedang berjalan,
     * tidak deadlock.
     *
     * @return true bila tersambung. Kegagalan start awal mengurus
     *         stopForeground/stopSelf sendiri; kegagalan percobaan
     *         reconnect diserahkan ke monitor (retry / menyerah).
     */
    private synchronized boolean startTunnel(String config, String serverName,
                                             int gen, boolean reconnectAttempt) {
        if (gen != sessionGen || stopRequested) {
            LogBus.log("Start dibatalkan (sudah dihentikan/digantikan sesi baru).");
            return false;
        }
        try {
            if (running) {
                LogBus.log("Sudah tersambung, start kedua diabaikan.");
                return true;
            }
            lastError = "";
            Settings settings = Settings.load(this);
            LogBus.log("Menyiapkan interface VPN… (routing=" + settings.routingMode
                    + ", dns=" + settings.dnsMode + ", mux=" + settings.mux + ")");

            if ("rule".equals(settings.routingMode)) {
                // Aturan geo butuh geoip.dat/geosite.dat di folder env
                // core. Gagal ekstrak = gagal connect dengan pesan
                // jelas, bukan jalan diam-diam tanpa geo.
                ensureGeoData();
            }

            Builder builder = new Builder();
            builder.setSession("Lorong");
            builder.setMtu(1500);
            builder.addAddress("172.19.0.1", 30);
            builder.addRoute("0.0.0.0", 0);
            List<String> dnsServers = settings.dnsServers();
            for (int i = 0; i < dnsServers.size() && i < 2; i++) {
                builder.addDnsServer(dnsServers.get(i));
            }
            LogBus.log("DNS interface: " + dnsServers);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false);
            }
            applyPerApp(builder);

            tunInterface = builder.establish();
            if (tunInterface == null) {
                throw new IllegalStateException(
                        "Interface VPN gagal dibuat (izin VPN belum diberikan?)");
            }
            LogBus.log("Interface VPN jadi, fd=" + tunInterface.getFd());

            initCoreEnv();
            String version = Libv2ray.checkVersionX();
            LogBus.log("Xray core: " + version);

            coreController = Libv2ray.newCoreController(new CoreCallbackHandler() {
                @Override
                public long startup() {
                    LogBus.log("Core callback: startup");
                    return 0;
                }

                @Override
                public long shutdown() {
                    LogBus.log("Core callback: shutdown");
                    return 0;
                }

                @Override
                public long onEmitStatus(long status, String message) {
                    LogBus.log("Core status " + status + ": " + message);
                    return 0;
                }
            });
            coreController.startLoop(config, tunInterface.getFd());
            if (!coreController.getIsRunning()) {
                throw new IllegalStateException("Xray core gagal start (cek config server)");
            }
            if (gen != sessionGen || stopRequested) {
                // Stop/sesi baru datang saat core start: jangan klaim
                // tersambung atas nama sesi lama.
                LogBus.log("Core start tapi sesi sudah berganti, dibersihkan.");
                cleanup();
                return false;
            }
            running = true;
            runningServer = serverName;
            connectedAtMs = System.currentTimeMillis();
            long rx = TrafficStats.getUidRxBytes(Process.myUid());
            long tx = TrafficStats.getUidTxBytes(Process.myUid());
            sessionRxBaseline = rx == TrafficStats.UNSUPPORTED ? -1 : rx;
            sessionTxBaseline = tx == TrafficStats.UNSUPPORTED ? -1 : tx;
            LogBus.log("TERSAMBUNG ke " + serverName);
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification("Tersambung • " + serverName));
            if (!reconnectAttempt && settings.autoReconnect) {
                startMonitorLocked(config, serverName, gen);
            }
            return true;
        } catch (Throwable e) {
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            LogBus.log("GAGAL connect: " + lastError);
            cleanup();
            if (!reconnectAttempt && gen == sessionGen && !stopRequested) {
                stopForeground(true);
                stopSelf();
            }
            return false;
        }
    }

    /** Panggil hanya sambil memegang lock (dari startTunnel). */
    private void startMonitorLocked(String config, String serverName, int gen) {
        Thread old = monitorThread;
        if (old != null && old.isAlive()) old.interrupt();
        Thread monitor = new Thread(
                () -> monitorLoop(config, serverName, gen), "lorong-monitor");
        monitor.setDaemon(true);
        monitorThread = monitor;
        monitor.start();
        LogBus.log("Auto-reconnect aktif: core dipantau tiap 5 detik.");
    }

    private void monitorLoop(String config, String serverName, int gen) {
        while (gen == sessionGen && !stopRequested) {
            if (!sleepInterruptibly(MONITOR_INTERVAL_MS)) return;
            if (gen != sessionGen || stopRequested) return;
            CoreController controller = coreController;
            if (controller != null && controller.getIsRunning()) continue;

            // Core mati sendiri setelah pernah tersambung.
            LogBus.log("Core mati sendiri, mencoba auto-reconnect ke "
                    + serverName + "…");
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NOTIF_ID, buildNotification("Menyambungkan ulang…"));
            }
            boolean reconnected = false;
            for (int attempt = 1; attempt <= RECONNECT_MAX_ATTEMPTS; attempt++) {
                if (!sleepInterruptibly(RECONNECT_DELAY_MS)) return;
                if (gen != sessionGen || stopRequested) return;
                LogBus.log("Auto-reconnect percobaan " + attempt + "/"
                        + RECONNECT_MAX_ATTEMPTS + "…");
                synchronized (this) {
                    if (gen != sessionGen || stopRequested) return;
                    // Bersihkan TUN/core lama sebelum buat yang baru,
                    // supaya tidak pernah ada dua TUN.
                    cleanup();
                }
                // startTunnel tersinkronisasi dan mengecek gen lagi di
                // dalam lock; stop pengguna di antaranya membatalkan.
                if (startTunnel(config, serverName, gen, true)) {
                    reconnected = true;
                    LogBus.log("Auto-reconnect berhasil pada percobaan " + attempt + ".");
                    break;
                }
                if (gen != sessionGen || stopRequested) return;
            }
            if (!reconnected) {
                LogBus.log("Auto-reconnect menyerah setelah "
                        + RECONNECT_MAX_ATTEMPTS + " percobaan.");
                synchronized (this) {
                    if (gen == sessionGen && !stopRequested) {
                        cleanup();
                        stopForeground(true);
                        stopSelf();
                    }
                }
                return;
            }
            // Tersambung lagi: lanjut memantau untuk kematian berikutnya.
        }
    }

    /** @return false bila diinterupsi (stop pengguna/sesi berganti). */
    private boolean sleepInterruptibly(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException e) {
            return false;
        }
    }

    /**
     * Ekstrak geoip.dat + geosite.dat dari assets APK ke files/xray/
     * (folder env core) bila belum ada atau ukurannya beda dari yang
     * dibundel. Kegagalan apa pun dilempar sebagai IOException dengan
     * pesan jelas supaya connect gagal, bukan jalan tanpa geo.
     */
    private void ensureGeoData() throws IOException {
        File dir = new File(getFilesDir(), "xray");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Folder geo tidak bisa dibuat: " + dir);
        }
        ensureGeoFile(dir, "geoip.dat", GEOIP_SIZE);
        ensureGeoFile(dir, "geosite.dat", GEOSITE_SIZE);
    }

    private void ensureGeoFile(File dir, String name, long expectedSize)
            throws IOException {
        File dest = new File(dir, name);
        if (dest.isFile() && dest.length() == expectedSize) {
            LogBus.log("Geo " + name + " sudah ada (" + expectedSize + " byte).");
            return;
        }
        LogBus.log("Mengekstrak geo " + name + " dari APK…");
        File tmp = new File(dir, name + ".tmp");
        long written = 0;
        try (InputStream in = getAssets().open(name);
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                written += read;
            }
            out.flush();
        } catch (IOException e) {
            tmp.delete();
            throw new IOException("Ekstrak geo " + name + " gagal: "
                    + e.getMessage(), e);
        }
        if (written != expectedSize) {
            tmp.delete();
            throw new IOException("Ekstrak geo " + name + " gagal: ukuran "
                    + written + " byte, seharusnya " + expectedSize + " byte");
        }
        if (dest.exists() && !dest.delete()) {
            tmp.delete();
            throw new IOException("Geo lama " + name + " tidak bisa diganti");
        }
        if (!tmp.renameTo(dest)) {
            tmp.delete();
            throw new IOException("Geo " + name + " tidak bisa dipindah ke " + dest);
        }
        LogBus.log("Geo " + name + " terekstrak (" + written + " byte).");
    }

    private void applyPerApp(Builder builder) {
        SharedPreferences prefs = getSharedPreferences("lorong_settings", MODE_PRIVATE);
        Set<String> allowed = prefs.getStringSet("per_app_allowed", new HashSet<>());
        if (allowed == null || allowed.isEmpty()) {
            // Semua aplikasi lewat VPN kecuali Lorong sendiri
            // (supaya koneksi core ke server tidak muter ke tunnel sendiri).
            try {
                builder.addDisallowedApplication(getPackageName());
            } catch (PackageManager.NameNotFoundException ignored) {
            }
            LogBus.log("Mode aplikasi: semua aplikasi lewat VPN.");
        } else {
            int count = 0;
            for (String pkg : allowed) {
                if (pkg.equals(getPackageName())) continue;
                try {
                    builder.addAllowedApplication(pkg);
                    count++;
                } catch (PackageManager.NameNotFoundException ignored) {
                }
            }
            LogBus.log("Mode aplikasi: hanya " + count + " aplikasi pilihan lewat VPN.");
        }
    }

    private synchronized void initCoreEnv() {
        if (envInitialized) return;
        Seq.setContext(getApplicationContext());
        File dir = new File(getFilesDir(), "xray");
        if (!dir.exists()) dir.mkdirs();
        Libv2ray.initCoreEnv(dir.getAbsolutePath(), "");
        envInitialized = true;
        LogBus.log("Core env siap di " + dir.getAbsolutePath());
    }

    private synchronized void stopTunnel() {
        LogBus.log("Memutus koneksi…");
        cleanup();
        stopForeground(true);
        LogBus.log("Terputus.");
    }

    private void cleanup() {
        running = false;
        runningServer = "";
        connectedAtMs = 0;
        try {
            if (coreController != null && coreController.getIsRunning()) {
                coreController.stopLoop();
            }
        } catch (Throwable e) {
            LogBus.log("stopLoop error: " + e.getMessage());
        }
        coreController = null;
        try {
            if (tunInterface != null) tunInterface.close();
        } catch (Throwable ignored) {
        }
        tunInterface = null;
    }

    @Override
    public void onRevoke() {
        LogBus.log("Izin VPN dicabut sistem.");
        requestStop();
        stopTunnel();
        stopSelf();
        super.onRevoke();
    }

    @Override
    public void onDestroy() {
        requestStop();
        cleanup();
        super.onDestroy();
    }

    private Notification buildNotification(String text) {
        NotificationManager nm = (NotificationManager)
                getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Status VPN Lorong", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(channel);
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, LorongVpnService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle("Lorong VPN")
                .setContentText(text)
                .setContentIntent(openPending)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel,
                        "Putuskan", stopPending).build())
                .build();
    }
}
