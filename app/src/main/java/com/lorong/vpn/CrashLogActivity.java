package com.lorong.vpn;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Penampil log crash framework murni: extends android.app.Activity,
 * tema framework, UI programatis, tanpa AndroidX/Material/layout XML.
 * Sengaja tidak menyentuh library apa pun supaya tetap bisa dibuka
 * walau MainActivity crash total saat start.
 */
public class CrashLogActivity extends Activity {

    private TextView logView;
    private String logText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int pad = dp(16);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Log crash Lorong");
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title, matchWrap());

        TextView hint = new TextView(this);
        hint.setText("Salin atau bagikan log ini untuk diagnosis. "
                + "Salinannya juga ada di folder Download sebagai Lorong-crash.log.");
        hint.setTextSize(13f);
        hint.setPadding(0, dp(6), 0, dp(12));
        root.addView(hint, matchWrap());

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);

        Button copy = new Button(this);
        copy.setText("Salin");
        copy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                CrashLog.copyToClipboard(CrashLogActivity.this, logText);
                Toast.makeText(CrashLogActivity.this,
                        "Log crash disalin", Toast.LENGTH_SHORT).show();
            }
        });
        buttons.addView(copy, weightWrap());

        Button share = new Button(this);
        share.setText("Bagikan");
        share.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent intent = new Intent(Intent.ACTION_SEND);
                intent.setType("text/plain");
                intent.putExtra(Intent.EXTRA_SUBJECT, "Log crash Lorong");
                intent.putExtra(Intent.EXTRA_TEXT, logText);
                startActivity(Intent.createChooser(intent, "Bagikan log crash"));
            }
        });
        buttons.addView(share, weightWrap());

        Button clear = new Button(this);
        clear.setText("Hapus");
        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                CrashLog.clear(CrashLogActivity.this);
                refresh();
                Toast.makeText(CrashLogActivity.this,
                        "Log crash dihapus", Toast.LENGTH_SHORT).show();
            }
        });
        buttons.addView(clear, weightWrap());
        root.addView(buttons, matchWrap());

        logView = new TextView(this);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextSize(11f);
        logView.setTextIsSelectable(true);
        logView.setPadding(0, dp(12), 0, 0);

        ScrollView scroll = new ScrollView(this);
        // ScrollView extends FrameLayout: child memakai FrameLayout.LayoutParams.
        scroll.addView(logView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        logText = CrashLog.read(this);
        if (logText.trim().isEmpty()) {
            logText = "(belum ada log crash tercatat)";
        }
        if (logView != null) logView.setText(logText);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams weightWrap() {
        return new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
