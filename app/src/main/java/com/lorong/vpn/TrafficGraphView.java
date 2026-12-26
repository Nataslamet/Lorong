package com.lorong.vpn;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Grafik trafik realtime: dua kurva bezier halus (download + upload)
 * dari sampel kecepatan per detik yang diberikan MainActivity.
 * Area di bawah kurva download diisi gradien vertikal accent yang
 * memudar ke transparan, dan sampel download terakhir ditandai
 * titik bercahaya. Framework murni, tanpa library grafik.
 *
 * Sampel disimpan juga di MainActivity supaya grafik tidak hilang
 * saat tema diganti / halaman digambar ulang; view ini hanya
 * menggambar daftar sampel yang diterimanya.
 *
 * Tanpa alokasi Path/Paint baru per frame: semua objek gambar dipakai
 * ulang, shader gradien hanya dibuat ulang saat ukuran/warna berubah.
 */
public final class TrafficGraphView extends View {
    private static final int MAX_SAMPLES = 60;
    /** Skala minimum (byte/detik) supaya garis tidak melonjak karena noise kecil. */
    private static final double MIN_SCALE_BPS = 1024.0;

    private final List<double[]> samples = new ArrayList<>(); // {downBps, upBps}
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint downPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint upPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint downFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path linePath = new Path();
    private final Path fillPath = new Path();
    private final float[] xs = new float[MAX_SAMPLES];
    private final float[] ys = new float[MAX_SAMPLES];

    private int downColor;
    private float density;

    public TrafficGraphView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(Math.max(1f, 0.75f * density));
        downPaint.setStyle(Paint.Style.STROKE);
        downPaint.setStrokeWidth(2.5f * density);
        downPaint.setStrokeJoin(Paint.Join.ROUND);
        downPaint.setStrokeCap(Paint.Cap.ROUND);
        upPaint.setStyle(Paint.Style.STROKE);
        upPaint.setStrokeWidth(2f * density);
        upPaint.setStrokeJoin(Paint.Join.ROUND);
        upPaint.setStrokeCap(Paint.Cap.ROUND);
        downFillPaint.setStyle(Paint.Style.FILL);
        glowPaint.setStyle(Paint.Style.FILL);
        textPaint.setTextSize(13f * density);
        setColors(Color.rgb(124, 242, 192), Color.rgb(255, 167, 38),
                Color.argb(70, 150, 170, 160), Color.rgb(164, 184, 174));
    }

    /** Warna mengikuti tema terang/gelap dari MainActivity. */
    public void setColors(int downColor, int upColor, int gridColor, int textColor) {
        this.downColor = downColor;
        downPaint.setColor(downColor);
        upPaint.setColor(upColor);
        gridPaint.setColor(gridColor);
        textPaint.setColor(textColor);
        rebuildFillShader();
        invalidate();
    }

    /** Ganti seluruh sampel (mis. setelah halaman digambar ulang). */
    public void setSamples(List<double[]> newSamples) {
        samples.clear();
        if (newSamples != null) {
            int from = Math.max(0, newSamples.size() - MAX_SAMPLES);
            for (int i = from; i < newSamples.size(); i++) {
                double[] s = newSamples.get(i);
                samples.add(new double[]{Math.max(0, s[0]), Math.max(0, s[1])});
            }
        }
        invalidate();
    }

    /** Tambah satu sampel kecepatan (byte/detik). */
    public void addSample(double downBps, double upBps) {
        samples.add(new double[]{Math.max(0, downBps), Math.max(0, upBps)});
        while (samples.size() > MAX_SAMPLES) samples.remove(0);
        invalidate();
    }

    public void clearSamples() {
        samples.clear();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildFillShader();
    }

    /** Gradien area download: accent cukup pekat di atas -> transparan di bawah. */
    private void rebuildFillShader() {
        int h = getHeight();
        if (h <= 0) {
            downFillPaint.setShader(null);
            downFillPaint.setColor(Color.argb(36,
                    Color.red(downColor), Color.green(downColor), Color.blue(downColor)));
            return;
        }
        float pad = 6f * density;
        int topColor = Color.argb(96,
                Color.red(downColor), Color.green(downColor), Color.blue(downColor));
        int midColor = Color.argb(38,
                Color.red(downColor), Color.green(downColor), Color.blue(downColor));
        int bottomColor = Color.argb(0,
                Color.red(downColor), Color.green(downColor), Color.blue(downColor));
        downFillPaint.setShader(new LinearGradient(0, pad, 0, h - pad,
                new int[]{topColor, midColor, bottomColor},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;
        float pad = 6f * density;
        float left = pad;
        float right = width - pad;
        float top = pad;
        float bottom = height - pad;
        if (right <= left || bottom <= top) return;

        // Garis bantu horizontal tipis (atas, tengah, bawah).
        for (int i = 0; i <= 2; i++) {
            float y = top + (bottom - top) * i / 2f;
            canvas.drawLine(left, y, right, y, gridPaint);
        }

        if (samples.isEmpty()) {
            String msg = "Belum ada sampel — grafik jalan saat tersambung";
            float textWidth = textPaint.measureText(msg);
            float x = Math.max(left, (width - textWidth) / 2f);
            float y = height / 2f + textPaint.getTextSize() / 3f;
            canvas.drawText(msg, x, y, textPaint);
            return;
        }

        double max = MIN_SCALE_BPS;
        for (double[] s : samples) {
            max = Math.max(max, Math.max(s[0], s[1]));
        }
        // Beri ruang napas di atas puncak.
        max *= 1.15;

        // Download: area gradien dulu, lalu kurvanya, lalu titik bercahaya.
        int count = computePoints(0, left, right, top, bottom, max);
        buildCurve(count);
        if (count > 1) {
            fillPath.set(linePath);
            fillPath.lineTo(xs[count - 1], bottom);
            fillPath.lineTo(xs[0], bottom);
            fillPath.close();
            canvas.drawPath(fillPath, downFillPaint);
            canvas.drawPath(linePath, downPaint);
        }
        drawGlowDot(canvas, xs[count - 1], ys[count - 1]);

        // Upload: kurva saja, sedikit lebih tipis.
        count = computePoints(1, left, right, top, bottom, max);
        if (count > 1) {
            buildCurve(count);
            canvas.drawPath(linePath, upPaint);
        } else if (count == 1) {
            glowPaint.setColor(upPaint.getColor());
            canvas.drawCircle(xs[0], ys[0], 2.2f * density, glowPaint);
        }
    }

    /**
     * Isi xs/ys untuk satu seri, rata kanan (sampel terakhir selalu
     * di tepi kanan). Mengembalikan jumlah titik.
     */
    private int computePoints(int index, float left, float right,
                              float top, float bottom, double max) {
        int count = samples.size();
        float step = (right - left) / (float) (MAX_SAMPLES - 1);
        float startX = right - step * (count - 1);
        for (int i = 0; i < count; i++) {
            xs[i] = count == 1 ? right : startX + step * i;
            double value = samples.get(i)[index];
            ys[i] = (float) (bottom - (bottom - top) * (value / max));
        }
        return count;
    }

    /** Kurva bezier cubic halus dengan titik kontrol horizontal. */
    private void buildCurve(int count) {
        linePath.reset();
        if (count == 0) return;
        linePath.moveTo(xs[0], ys[0]);
        for (int i = 1; i < count; i++) {
            float midX = (xs[i - 1] + xs[i]) / 2f;
            linePath.cubicTo(midX, ys[i - 1], midX, ys[i], xs[i], ys[i]);
        }
    }

    /** Titik bercahaya di sampel download terakhir: halo + inti terang. */
    private void drawGlowDot(Canvas canvas, float x, float y) {
        int r = Color.red(downColor);
        int g = Color.green(downColor);
        int b = Color.blue(downColor);
        glowPaint.setColor(Color.argb(52, r, g, b));
        canvas.drawCircle(x, y, 7f * density, glowPaint);
        glowPaint.setColor(Color.argb(120, r, g, b));
        canvas.drawCircle(x, y, 4f * density, glowPaint);
        glowPaint.setColor(downColor);
        canvas.drawCircle(x, y, 2.4f * density, glowPaint);
        glowPaint.setColor(Color.argb(235, 255, 255, 255));
        canvas.drawCircle(x, y, 1.1f * density, glowPaint);
    }
}
