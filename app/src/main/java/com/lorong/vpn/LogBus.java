package com.lorong.vpn;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Log koneksi sederhana: di memori + tersimpan, bisa disalin dari UI. */
public final class LogBus {
    private static final String PREF = "lorong_log";
    private static final String KEY = "text";
    private static final int MAX_CHARS = 60_000;
    private static final List<String> LINES = new ArrayList<>();
    private static Context appContext;

    private LogBus() {}

    public static synchronized void init(Context context) {
        appContext = context.getApplicationContext();
        if (LINES.isEmpty()) {
            String saved = prefs().getString(KEY, "");
            if (saved != null && !saved.isEmpty()) {
                for (String line : saved.split("\n")) LINES.add(line);
            }
        }
    }

    public static synchronized void log(String message) {
        String stamp = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        LINES.add(stamp + "  " + message);
        while (LINES.size() > 400) LINES.remove(0);
        persist();
    }

    public static synchronized String text() {
        StringBuilder sb = new StringBuilder();
        for (String line : LINES) sb.append(line).append('\n');
        return sb.toString();
    }

    public static synchronized void clear() {
        LINES.clear();
        persist();
    }

    private static SharedPreferences prefs() {
        return appContext.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static void persist() {
        if (appContext == null) return;
        String text = text();
        if (text.length() > MAX_CHARS) text = text.substring(text.length() - MAX_CHARS);
        prefs().edit().putString(KEY, text).apply();
    }
}
