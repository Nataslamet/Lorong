package com.lorong.vpn;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;

/**
 * Sambung otomatis setelah HP menyala, bila pengguna mengaktifkan
 * bootStart di Settings. Semua kegagalan hanya dicatat ke LogBus;
 * receiver tidak pernah menampilkan UI dan tidak boleh crash.
 */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        // Receiver exported (wajib untuk BOOT_COMPLETED), jadi tolak
        // intent eksplisit dari aplikasi lain yang bukan broadcast
        // boot asli: BOOT_COMPLETED adalah protected broadcast yang
        // hanya bisa dikirim sistem.
        if (intent == null
                || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        try {
            LogBus.init(context);
            Settings settings = Settings.load(context);
            if (!settings.bootStart) {
                LogBus.log("Boot: auto-start mati, dilewati.");
                return;
            }
            if (VpnService.prepare(context) != null) {
                // Izin VPN belum/tidak lagi diberikan; tanpa UI dari
                // receiver kita tidak bisa memintanya, jadi cukup log.
                LogBus.log("Boot: izin VPN belum diberikan, auto-start dibatalkan. "
                        + "Buka Lorong dan sambungkan manual sekali.");
                return;
            }
            LinkParser.Store store = new LinkParser.Store(context);
            String selectedId = store.selectedId();
            LinkParser.Server server = null;
            for (LinkParser.Server candidate : store.list()) {
                if (candidate.id != null && candidate.id.equals(selectedId)) {
                    server = candidate;
                    break;
                }
            }
            if (server == null) {
                LogBus.log("Boot: tidak ada server terpilih, auto-start dibatalkan.");
                return;
            }
            String config = XrayConfig.build(server.outboundJson, settings.toOptions());
            Intent start = new Intent(context, LorongVpnService.class);
            start.setAction(LorongVpnService.ACTION_START);
            start.putExtra(LorongVpnService.EXTRA_CONFIG, config);
            start.putExtra(LorongVpnService.EXTRA_SERVER_NAME, server.name);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(start);
            } else {
                context.startService(start);
            }
            LogBus.log("Boot: auto-start ke " + server.name + "…");
        } catch (Throwable e) {
            try {
                LogBus.init(context);
                LogBus.log("Boot: auto-start gagal: "
                        + (e.getMessage() == null
                                ? e.getClass().getSimpleName() : e.getMessage()));
            } catch (Throwable ignored) {
                // Receiver tidak boleh crash apa pun yang terjadi.
            }
        }
    }
}
