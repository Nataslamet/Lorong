package com.lorong.vpn;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

import go.Seq;
import libv2ray.CoreCallbackHandler;
import libv2ray.CoreController;
import libv2ray.Libv2ray;

/**
 * VpnService + Xray core (libv2ray resmi AndroidLibXrayLite).
 * TUN fd diserahkan langsung ke core; tidak ada tun2socks terpisah.
 */
public final class LorongVpnService extends VpnService {
    public static final String ACTION_START = "com.lorong.vpn.START";
    public static final String ACTION_STOP = "com.lorong.vpn.STOP";
    public static final String EXTRA_CONFIG = "config";
    public static final String EXTRA_SERVER_NAME = "server_name";

    private static final String CHANNEL_ID = "lorong_vpn";
    private static final int NOTIF_ID = 1001;

    public static volatile boolean running = false;
    public static volatile String runningServer = "";
    public static volatile String lastError = "";

    private ParcelFileDescriptor tunInterface;
    private CoreController coreController;
    private static boolean envInitialized = false;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        LogBus.init(this);
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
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
        startForeground(NOTIF_ID, buildNotification("Menyambungkan…"));
        new Thread(() -> startTunnel(config, serverName == null ? "" : serverName),
                "lorong-start").start();
        return START_STICKY;
    }

    private synchronized void startTunnel(String config, String serverName) {
        try {
            if (running) {
                LogBus.log("Sudah tersambung, start kedua diabaikan.");
                return;
            }
            lastError = "";
            LogBus.log("Menyiapkan interface VPN…");
            Builder builder = new Builder();
            builder.setSession("Lorong");
            builder.setMtu(1500);
            builder.addAddress("172.19.0.1", 30);
            builder.addRoute("0.0.0.0", 0);
            builder.addDnsServer("1.1.1.1");
            builder.addDnsServer("8.8.8.8");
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
            running = true;
            runningServer = serverName;
            LogBus.log("TERSAMBUNG ke " + serverName);
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification("Tersambung • " + serverName));
        } catch (Throwable e) {
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            LogBus.log("GAGAL connect: " + lastError);
            cleanup();
            stopForeground(true);
            stopSelf();
        }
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
        stopTunnel();
        stopSelf();
        super.onRevoke();
    }

    @Override
    public void onDestroy() {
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
