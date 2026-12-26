package com.lorong.vpn;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * Pengaturan pengguna Lorong, tersimpan di SharedPreferences
 * "lorong_settings" (prefs yang sama dengan dark/per_app_allowed;
 * save() hanya menulis key milik kelas ini, tidak menimpa key lain).
 */
public final class Settings {
    private static final String PREF = "lorong_settings";

    /** "global" | "rule" | "direct" */
    public String routingMode = "global";
    /** "cloudflare" | "google" | "custom" */
    public String dnsMode = "cloudflare";
    public String dnsCustom = "";
    public boolean mux = false;
    public boolean autoReconnect = false;
    public boolean bootStart = false;
    /** Getaran sentuh ringan (ganti tab, connect/disconnect). */
    public boolean haptic = true;

    public static Settings load(Context context) {
        Settings s = new Settings();
        SharedPreferences prefs =
                context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        s.routingMode = prefs.getString("routing_mode", s.routingMode);
        if (!"global".equals(s.routingMode)
                && !"rule".equals(s.routingMode)
                && !"direct".equals(s.routingMode)) {
            s.routingMode = "global";
        }
        s.dnsMode = prefs.getString("dns_mode", s.dnsMode);
        if (!"cloudflare".equals(s.dnsMode)
                && !"google".equals(s.dnsMode)
                && !"custom".equals(s.dnsMode)) {
            s.dnsMode = "cloudflare";
        }
        String custom = prefs.getString("dns_custom", "");
        s.dnsCustom = custom == null ? "" : custom;
        s.mux = prefs.getBoolean("mux", false);
        s.autoReconnect = prefs.getBoolean("auto_reconnect", false);
        s.bootStart = prefs.getBoolean("boot_start", false);
        s.haptic = prefs.getBoolean("haptic", true);
        return s;
    }

    public void save(Context context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("routing_mode", routingMode)
                .putString("dns_mode", dnsMode)
                .putString("dns_custom", dnsCustom == null ? "" : dnsCustom)
                .putBoolean("mux", mux)
                .putBoolean("auto_reconnect", autoReconnect)
                .putBoolean("boot_start", bootStart)
                .putBoolean("haptic", haptic)
                .apply();
    }

    /** Daftar server DNS sesuai dnsMode; tidak pernah kosong. */
    public List<String> dnsServers() {
        List<String> out = new ArrayList<>();
        if ("google".equals(dnsMode)) {
            out.add("8.8.8.8");
            out.add("8.8.4.4");
        } else if ("custom".equals(dnsMode)
                && dnsCustom != null && !dnsCustom.trim().isEmpty()) {
            out.add(dnsCustom.trim());
        } else {
            // cloudflare, juga fallback custom kosong / mode tak dikenal
            out.add("1.1.1.1");
            out.add("1.0.0.1");
        }
        return out;
    }

    public XrayConfig.Options toOptions() {
        XrayConfig.Options options = new XrayConfig.Options();
        options.routingMode = routingMode;
        options.dnsServers = dnsServers();
        options.mux = mux;
        return options;
    }
}
