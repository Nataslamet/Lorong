package com.lorong.vpn;

import android.app.Application;
import android.content.Context;

public final class LorongApp extends Application {
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        CrashLog.install(base);
        CrashLog.breadcrumb(base, "attachBaseContext");
    }

    @Override
    public void onCreate() {
        super.onCreate();
        CrashLog.breadcrumb(this, "Application.onCreate");
    }
}
