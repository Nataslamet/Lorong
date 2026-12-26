package com.lorong.vpn;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/**
 * Komponen "Liquid Glass" untuk Lorong v1.2.0.
 *
 * Framework Android murni (tanpa AndroidX/library): latar mesh blob
 * beranimasi sangat pelan, permukaan kaca translusen dengan specular
 * stroke + highlight atas, ikon outline digambar Canvas, tombol
 * connect lingkaran kaca, dan util animasi sentuh/masuk.
 *
 * Catatan batasan:
 * - Blur latar memakai RenderEffect (API 31+); di bawah itu blob
 *   radial-gradient tetap lembut tapi tanpa blur tambahan.
 * - Semua animasi menghormati Settings.Global.ANIMATOR_DURATION_SCALE
 *   == 0 (gambar statis, tanpa invalidate berulang).
 * - Warna latar di belakang BackgroundView sebaiknya senada dengan
 *   gradien dasarnya supaya tepi layar menyatu.
 */
public final class Glass {

    private Glass() {
    }

    // ------------------------------------------------------------------
    // Helper warna / ukuran
    // ------------------------------------------------------------------

    private static float dp(Context c, float value) {
        return value * c.getResources().getDisplayMetrics().density;
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(Math.max(0, Math.min(255, alpha)),
                Color.red(color), Color.green(color), Color.blue(color));
    }

    /** Campur dua warna ARGB; f=0 -> a, f=1 -> b. */
    private static int mix(int a, int b, float f) {
        f = Math.max(0f, Math.min(1f, f));
        return Color.argb(
                Math.round(Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * f),
                Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    /** True bila animasi sistem tidak dimatikan (skala animator > 0). */
    public static boolean animationsEnabled(Context c) {
        try {
            float scale = Settings.Global.getFloat(c.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return scale > 0f;
        } catch (Exception e) {
            return true;
        }
    }

    // ------------------------------------------------------------------
    // BackgroundView: gradien dasar + blob warna lembut bergeser pelan
    // ------------------------------------------------------------------

    public static final class BackgroundView extends View {
        private static final long CYCLE_MS = 24000L;
        private static final long FRAME_MS = 33L;

        // {xFrac, yFrac, radiusFrac(dari sisi terpanjang), fase, kecepatan, ampX, ampY}
        private static final float[][] BLOBS = {
                {0.16f, 0.14f, 0.52f, 0.0f, 1.00f, 0.10f, 0.06f},
                {0.86f, 0.24f, 0.48f, 1.7f, 0.80f, 0.08f, 0.09f},
                {0.72f, 0.78f, 0.55f, 3.4f, 0.65f, 0.11f, 0.07f},
                {0.14f, 0.86f, 0.46f, 5.1f, 0.90f, 0.07f, 0.08f},
                {0.48f, 0.48f, 0.40f, 2.6f, 0.55f, 0.09f, 0.10f},
        };
        private static final int[] BLOB_RGB_DARK = {
                Color.rgb(20, 184, 166),   // teal
                Color.rgb(59, 130, 246),   // biru
                Color.rgb(139, 92, 246),   // violet
                Color.rgb(16, 185, 129),   // emerald
                Color.rgb(110, 231, 183),  // mint
        };
        // v1.3.0: blob tema gelap jauh lebih redup (Nata: dark mode
        // v1.2.0 "ga dark bgt, kurang dark") — latar mendekati hitam,
        // blob hanya sisa warna tipis.
        private static final int[] BLOB_ALPHA_DARK = {40, 32, 26, 30, 18};
        private static final int[] BLOB_RGB_LIGHT = {
                Color.rgb(167, 243, 208),  // mint pastel
                Color.rgb(186, 230, 253),  // sky pastel
                Color.rgb(221, 214, 254),  // lavender pastel
                Color.rgb(254, 215, 170),  // peach pastel
                Color.rgb(204, 251, 241),  // teal sangat muda
        };
        private static final int[] BLOB_ALPHA_LIGHT = {185, 175, 165, 155, 150};

        private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean dark;
        private boolean running;
        private boolean framePosted;
        private long animStartUptime;
        private long frozenElapsedMs;

        private final Runnable frameRunnable = new Runnable() {
            @Override
            public void run() {
                framePosted = false;
                if (!running || !isAttachedToWindow()) return;
                invalidate();
                scheduleFrame();
            }
        };

        public BackgroundView(Context context, boolean dark) {
            super(context);
            this.dark = dark;
            setClickable(false);
            setFocusable(false);
            if (Build.VERSION.SDK_INT >= 31) {
                // Blur besar supaya mesh blob menyatu lembut.
                // TileMode.CLAMP: tepi tidak memudar ke transparan.
                float r = dp(context, 48f);
                setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP));
            }
        }

        public void setDark(boolean dark) {
            if (this.dark == dark) return;
            this.dark = dark;
            rebuildBaseGradient(getWidth(), getHeight());
            invalidate();
        }

        /** Mulai geser blob pelan (siklus ~24 detik). Aman dipanggil berulang. */
        public void start() {
            if (running) return;
            running = true;
            animStartUptime = SystemClock.uptimeMillis() - frozenElapsedMs;
            if (animationsEnabled(getContext())) {
                scheduleFrame();
            }
            invalidate();
        }

        /** Berhenti total; posisi blob membeku di tempat terakhir. */
        public void stop() {
            if (running) {
                frozenElapsedMs = SystemClock.uptimeMillis() - animStartUptime;
            }
            running = false;
            removeCallbacks(frameRunnable);
            framePosted = false;
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (running && animationsEnabled(getContext())) {
                animStartUptime = SystemClock.uptimeMillis() - frozenElapsedMs;
                scheduleFrame();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            if (running) {
                frozenElapsedMs = SystemClock.uptimeMillis() - animStartUptime;
            }
            removeCallbacks(frameRunnable);
            framePosted = false;
            super.onDetachedFromWindow();
        }

        private void scheduleFrame() {
            if (framePosted || !running || !isAttachedToWindow()) return;
            if (!animationsEnabled(getContext())) return;
            framePosted = true;
            postDelayed(frameRunnable, FRAME_MS);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            rebuildBaseGradient(w, h);
        }

        private void rebuildBaseGradient(int w, int h) {
            if (w <= 0 || h <= 0) return;
            int top;
            int mid;
            int bottom;
            if (dark) {
                top = Color.rgb(3, 8, 8);       // mendekati hitam
                mid = Color.rgb(2, 5, 6);
                bottom = Color.rgb(1, 3, 4);
            } else {
                top = Color.rgb(247, 254, 249); // putih kehijauan
                mid = Color.rgb(240, 253, 244);
                bottom = Color.rgb(231, 246, 240);
            }
            basePaint.setShader(new LinearGradient(0, 0, 0, h,
                    new int[]{top, mid, bottom},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            if (basePaint.getShader() == null) rebuildBaseGradient(w, h);
            canvas.drawRect(0, 0, w, h, basePaint);

            long elapsed = running
                    ? SystemClock.uptimeMillis() - animStartUptime
                    : frozenElapsedMs;
            double t = (elapsed % CYCLE_MS) / (double) CYCLE_MS * Math.PI * 2.0;
            float longest = Math.max(w, h);
            int[] rgbs = dark ? BLOB_RGB_DARK : BLOB_RGB_LIGHT;
            int[] alphas = dark ? BLOB_ALPHA_DARK : BLOB_ALPHA_LIGHT;
            for (int i = 0; i < BLOBS.length; i++) {
                float[] b = BLOBS[i];
                double phase = t * b[4] + b[3];
                float cx = (b[0] + (float) Math.sin(phase) * b[5]) * w;
                float cy = (b[1] + (float) Math.cos(phase * 0.9) * b[6]) * h;
                float radius = b[2] * longest;
                int center = withAlpha(rgbs[i], alphas[i]);
                int edge = withAlpha(rgbs[i], 0);
                blobPaint.setShader(new RadialGradient(cx, cy, radius,
                        new int[]{center, withAlpha(rgbs[i], alphas[i] / 2), edge},
                        new float[]{0f, 0.55f, 1f},
                        Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, cy, radius, blobPaint);
            }
            blobPaint.setShader(null);
        }
    }

    // ------------------------------------------------------------------
    // Drawable permukaan kaca
    // ------------------------------------------------------------------

    /**
     * Permukaan kaca translusen: gradien isi, specular stroke
     * (terang di atas, memudar ke bawah), highlight lengkung tipis
     * di tepi atas bagian dalam. tintColor 0 = tanpa tint;
     * selected = stroke tint/accent lebih kuat 1.5dp.
     */
    public static Drawable drawable(Context c, boolean dark, int radiusDp,
                                    int tintColor, boolean selected) {
        return new GlassDrawable(c, dark, radiusDp, tintColor, selected, false);
    }

    /** Kaca berwarna accent (tombol utama): gradien accent translusen-kuat. */
    public static Drawable primaryDrawable(Context c, boolean dark, int radiusDp,
                                           int accentColor) {
        return new GlassDrawable(c, dark, radiusDp, accentColor, false, true);
    }

    private static final class GlassDrawable extends Drawable {
        private final boolean dark;
        private final float radiusPx;
        private final int tintColor;
        private final boolean selected;
        private final boolean primary;
        private final float density;

        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path clipPath = new Path();
        private int alpha = 255;

        GlassDrawable(Context c, boolean dark, int radiusDp,
                      int tintColor, boolean selected, boolean primary) {
            this.dark = dark;
            this.density = c.getResources().getDisplayMetrics().density;
            this.radiusPx = radiusDp * density;
            this.tintColor = tintColor;
            this.selected = selected;
            this.primary = primary;
            fillPaint.setStyle(Paint.Style.FILL);
            strokePaint.setStyle(Paint.Style.STROKE);
            highlightPaint.setStyle(Paint.Style.STROKE);
            highlightPaint.setStrokeWidth(Math.max(1f, 1.1f * density));
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            rebuildShaders(bounds);
        }

        private void rebuildShaders(Rect b) {
            if (b.width() <= 0 || b.height() <= 0) return;
            float top = b.top;
            float bottom = b.bottom;

            int fillTop;
            int fillBottom;
            if (primary) {
                int accent = tintColor != 0 ? tintColor : Color.rgb(20, 184, 166);
                fillTop = withAlpha(mix(accent, Color.WHITE, dark ? 0.22f : 0.14f),
                        dark ? 222 : 232);
                fillBottom = withAlpha(mix(accent, Color.BLACK, dark ? 0.10f : 0.04f),
                        dark ? 196 : 212);
            } else if (dark) {
                // Kartu kaca gelap: isi nyaris hitam kehijauan, bukan
                // putih translusen terang seperti v1.2.0. Tepi specular
                // di bawah tetap terang supaya kaca masih terbaca.
                int baseTop = withAlpha(Color.rgb(20, 30, 27), 185);
                int baseBottom = withAlpha(Color.rgb(9, 15, 14), 205);
                if (tintColor != 0) {
                    baseTop = withAlpha(
                            mix(Color.rgb(14, 22, 20), tintColor, 0.28f), 195);
                    baseBottom = withAlpha(
                            mix(Color.rgb(7, 12, 11), tintColor, 0.18f), 212);
                }
                fillTop = baseTop;
                fillBottom = baseBottom;
            } else {
                int baseTop = withAlpha(Color.WHITE, 150);
                int baseBottom = withAlpha(Color.WHITE, 110);
                if (tintColor != 0) {
                    baseTop = withAlpha(mix(Color.WHITE, tintColor, 0.30f), 162);
                    baseBottom = withAlpha(mix(Color.WHITE, tintColor, 0.30f), 124);
                }
                fillTop = baseTop;
                fillBottom = baseBottom;
            }
            fillPaint.setShader(new LinearGradient(0, top, 0, bottom,
                    fillTop, fillBottom, Shader.TileMode.CLAMP));

            // Specular stroke: terang di atas -> transparan di bawah.
            int strokeTop;
            int strokeBottom;
            if (selected && tintColor != 0) {
                strokeTop = withAlpha(mix(tintColor, Color.WHITE, 0.25f), 235);
                strokeBottom = withAlpha(tintColor, 90);
                strokePaint.setStrokeWidth(1.5f * density);
            } else if (primary) {
                strokeTop = withAlpha(Color.WHITE, dark ? 190 : 215);
                strokeBottom = withAlpha(Color.WHITE, 36);
                strokePaint.setStrokeWidth(1f * density);
            } else {
                strokeTop = withAlpha(Color.WHITE, dark ? 145 : 205);
                strokeBottom = withAlpha(Color.WHITE, dark ? 16 : 42);
                strokePaint.setStrokeWidth(1f * density);
            }
            strokePaint.setShader(new LinearGradient(0, top, 0, bottom,
                    strokeTop, strokeBottom, Shader.TileMode.CLAMP));

            // Highlight tepi atas: putih memudar sebelum tengah.
            int hiAlpha = primary ? 170 : (dark ? 70 : 150);
            highlightPaint.setShader(new LinearGradient(0, top, 0,
                    top + b.height() * 0.55f,
                    withAlpha(Color.WHITE, hiAlpha),
                    withAlpha(Color.WHITE, 0),
                    Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            if (fillPaint.getShader() == null) rebuildShaders(b);
            float strokeW = strokePaint.getStrokeWidth();
            float inset = strokeW / 2f;
            rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
            float radius = Math.min(radiusPx, Math.min(rect.width(), rect.height()) / 2f);

            fillPaint.setAlpha(alpha);
            strokePaint.setAlpha(alpha);
            highlightPaint.setAlpha(alpha);

            canvas.drawRoundRect(rect, radius, radius, fillPaint);

            // Highlight lengkung tipis di dalam tepi atas (hanya paruh atas).
            float hiInset = inset + 1.2f * density;
            RectF hiRect = new RectF(b.left + hiInset, b.top + hiInset,
                    b.right - hiInset, b.bottom - hiInset);
            float hiRadius = Math.max(0f, radius - hiInset);
            canvas.save();
            clipPath.reset();
            clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW);
            canvas.clipPath(clipPath);
            canvas.clipRect(b.left, b.top, b.right, b.top + b.height() * 0.55f);
            canvas.drawRoundRect(hiRect, hiRadius, hiRadius, highlightPaint);
            canvas.restore();

            canvas.drawRoundRect(rect, radius, radius, strokePaint);
        }

        @Override
        public void setAlpha(int alpha) {
            this.alpha = Math.max(0, Math.min(255, alpha));
            invalidateSelf();
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter colorFilter) {
            fillPaint.setColorFilter(colorFilter);
            strokePaint.setColorFilter(colorFilter);
            highlightPaint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }

        @Override
        public int getIntrinsicWidth() {
            return -1;
        }

        @Override
        public int getIntrinsicHeight() {
            return -1;
        }
    }

    // ------------------------------------------------------------------
    // IconView: ikon outline digambar Canvas di kotak logis 24
    // ------------------------------------------------------------------

    /**
     * Ikon outline (garis ~1.8dp, ujung membulat) diskalakan ke
     * ukuran view. Nama: home, server, log, settings, sun, moon,
     * power, chevron, check, globe, empty, refresh, shield.
     * Nama tak dikenal digambar sebagai lingkaran putus (empty).
     */
    public static final class IconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF oval = new RectF();
        private String icon;
        private int color;

        public IconView(Context c, String icon, int color) {
            super(c);
            this.icon = icon != null ? icon : "empty";
            this.color = color;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            fillPaint.setStyle(Paint.Style.FILL);
            setClickable(false);
            setFocusable(false);
            setContentDescription(this.icon);
        }

        public void setIcon(String icon) {
            this.icon = icon != null ? icon : "empty";
            setContentDescription(this.icon);
            invalidate();
        }

        public void setColor(int color) {
            this.color = color;
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int def = Math.round(dp(getContext(), 24f));
            setMeasuredDimension(resolveSize(def, widthMeasureSpec),
                    resolveSize(def, heightMeasureSpec));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight());
            if (size <= 0) return;
            float scale = size / 24f;
            float density = getResources().getDisplayMetrics().density;
            paint.setColor(color);
            fillPaint.setColor(color);
            // Ketebalan konsisten ~1.8dp berapa pun ukuran view-nya.
            paint.setStrokeWidth(1.8f * density / scale);
            paint.setPathEffect(null);

            canvas.save();
            canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
            canvas.scale(scale, scale);
            drawIcon(canvas);
            canvas.restore();
        }

        private void line(Canvas canvas, float x1, float y1, float x2, float y2) {
            canvas.drawLine(x1, y1, x2, y2, paint);
        }

        private void dot(Canvas canvas, float cx, float cy, float r) {
            canvas.drawCircle(cx, cy, r, fillPaint);
        }

        private void drawIcon(Canvas canvas) {
            path.reset();
            switch (icon) {
                case "home":
                    path.moveTo(4f, 11f);
                    path.lineTo(12f, 4f);
                    path.lineTo(20f, 11f);
                    path.moveTo(6.5f, 9.3f);
                    path.lineTo(6.5f, 20f);
                    path.lineTo(17.5f, 20f);
                    path.lineTo(17.5f, 9.3f);
                    path.moveTo(10f, 20f);
                    path.lineTo(10f, 14.5f);
                    path.lineTo(14f, 14.5f);
                    path.lineTo(14f, 20f);
                    canvas.drawPath(path, paint);
                    break;
                case "server":
                    oval.set(4f, 3.8f, 20f, 10.4f);
                    canvas.drawRoundRect(oval, 2f, 2f, paint);
                    oval.set(4f, 13.6f, 20f, 20.2f);
                    canvas.drawRoundRect(oval, 2f, 2f, paint);
                    dot(canvas, 7.4f, 7.1f, 1.15f);
                    dot(canvas, 7.4f, 16.9f, 1.15f);
                    line(canvas, 11f, 7.1f, 16.6f, 7.1f);
                    line(canvas, 11f, 16.9f, 16.6f, 16.9f);
                    break;
                case "log":
                    line(canvas, 9f, 6f, 20f, 6f);
                    line(canvas, 9f, 12f, 20f, 12f);
                    line(canvas, 9f, 18f, 20f, 18f);
                    dot(canvas, 5.2f, 6f, 1.15f);
                    dot(canvas, 5.2f, 12f, 1.15f);
                    dot(canvas, 5.2f, 18f, 1.15f);
                    break;
                case "settings":
                    line(canvas, 4f, 8f, 12.2f, 8f);
                    line(canvas, 17.8f, 8f, 20f, 8f);
                    canvas.drawCircle(15f, 8f, 2.7f, paint);
                    line(canvas, 4f, 16f, 6.2f, 16f);
                    line(canvas, 11.8f, 16f, 20f, 16f);
                    canvas.drawCircle(9f, 16f, 2.7f, paint);
                    break;
                case "sun":
                    canvas.drawCircle(12f, 12f, 4.2f, paint);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.PI / 4.0 * i;
                        float cos = (float) Math.cos(a);
                        float sin = (float) Math.sin(a);
                        line(canvas, 12f + cos * 6.3f, 12f + sin * 6.3f,
                                12f + cos * 8.4f, 12f + sin * 8.4f);
                    }
                    break;
                case "moon": {
                    Path outer = new Path();
                    outer.addCircle(11.5f, 12f, 8.5f, Path.Direction.CW);
                    Path inner = new Path();
                    inner.addCircle(16.8f, 8.2f, 7.2f, Path.Direction.CW);
                    outer.op(inner, Path.Op.DIFFERENCE);
                    canvas.drawPath(outer, paint);
                    break;
                }
                case "power":
                    oval.set(5f, 5f, 19f, 19f);
                    canvas.drawArc(oval, -50f, 260f, false, paint);
                    line(canvas, 12f, 3.4f, 12f, 11f);
                    break;
                case "chevron":
                    path.moveTo(9f, 5f);
                    path.lineTo(16f, 12f);
                    path.lineTo(9f, 19f);
                    canvas.drawPath(path, paint);
                    break;
                case "check":
                    path.moveTo(4.5f, 12.8f);
                    path.lineTo(9.5f, 17.6f);
                    path.lineTo(19.5f, 6.6f);
                    canvas.drawPath(path, paint);
                    break;
                case "globe":
                    canvas.drawCircle(12f, 12f, 8.5f, paint);
                    oval.set(8.2f, 3.5f, 15.8f, 20.5f);
                    canvas.drawOval(oval, paint);
                    line(canvas, 3.6f, 12f, 20.4f, 12f);
                    break;
                case "refresh":
                    oval.set(4.5f, 4.5f, 19.5f, 19.5f);
                    canvas.drawArc(oval, 30f, 300f, false, paint);
                    path.moveTo(19.1f, 3.9f);
                    path.lineTo(18.9f, 8.2f);
                    path.lineTo(14.9f, 5.4f);
                    canvas.drawPath(path, paint);
                    break;
                case "shield":
                    path.moveTo(12f, 3f);
                    path.lineTo(19f, 5.6f);
                    path.lineTo(19f, 11f);
                    path.cubicTo(19f, 16f, 16f, 19.4f, 12f, 21f);
                    path.cubicTo(8f, 19.4f, 5f, 16f, 5f, 11f);
                    path.lineTo(5f, 5.6f);
                    path.close();
                    canvas.drawPath(path, paint);
                    path.reset();
                    path.moveTo(8.9f, 11.9f);
                    path.lineTo(11.1f, 14.1f);
                    path.lineTo(15.3f, 9.6f);
                    canvas.drawPath(path, paint);
                    break;
                case "pulse":
                    // Garis denyut (Tes Ping): datar, naik, turun, datar.
                    path.moveTo(2.5f, 12f);
                    path.lineTo(7.5f, 12f);
                    path.lineTo(10.5f, 5f);
                    path.lineTo(14f, 19f);
                    path.lineTo(16.5f, 12f);
                    path.lineTo(21.5f, 12f);
                    canvas.drawPath(path, paint);
                    break;
                case "empty":
                default:
                    paint.setPathEffect(new DashPathEffect(
                            new float[]{2.6f, 2.2f}, 0f));
                    canvas.drawCircle(12f, 12f, 8f, paint);
                    paint.setPathEffect(null);
                    dot(canvas, 12f, 12f, 1.2f);
                    break;
            }
        }
    }

    // ------------------------------------------------------------------
    // ConnectView: lingkaran kaca besar tombol sambung/putus
    // ------------------------------------------------------------------

    /**
     * Lingkaran kaca di tengah view (diameter = min(lebar, tinggi)).
     * State: 0 terputus (cincin redup diam), 1 menyambung dan
     * 3 memutuskan (busur berputar), 2 tersambung (cincin accent
     * penuh + denyut halus siklus ~2,4 detik). Ikon power di tengah
     * atas, label di bawahnya di dalam lingkaran. Warna antar state
     * bertransisi ~350ms. Animasi hanya saat attach dan state butuh
     * gerak; berhenti saat detach / animator scale 0.
     */
    public static final class ConnectView extends View {
        public static final int STATE_DISCONNECTED = 0;
        public static final int STATE_CONNECTING = 1;
        public static final int STATE_CONNECTED = 2;
        public static final int STATE_DISCONNECTING = 3;

        private static final long TRANSITION_MS = 350L;
        private static final long PULSE_MS = 2400L;
        private static final long SPIN_MS = 1100L;

        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private final Path clipPath = new Path();

        private boolean dark = true;
        private int accentColor = Color.rgb(20, 184, 166);
        private int textColor = Color.WHITE;
        private int state = STATE_DISCONNECTED;
        private String label = "";

        // Warna yang sedang ditampilkan (diinterpolasi saat transisi).
        private int shownRing;
        private int shownIcon;
        private int shownFillTint;
        private int fromRing;
        private int fromIcon;
        private int fromFillTint;
        private int toRing;
        private int toIcon;
        private int toFillTint;
        private long transitionStart;
        private boolean transitioning;
        private boolean framePosted;

        // Cache shader gradien isi/specular.
        private int shaderKey;
        private float shaderTop;
        private float shaderBottom;

        private final Runnable frameRunnable = new Runnable() {
            @Override
            public void run() {
                framePosted = false;
                if (!needsAnimation()) return;
                invalidate();
                scheduleFrame();
            }
        };

        public ConnectView(Context c) {
            super(c);
            fillPaint.setStyle(Paint.Style.FILL);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(dp(c, 1f));
            highlightPaint.setStyle(Paint.Style.STROKE);
            highlightPaint.setStrokeWidth(Math.max(1f, dp(c, 1.2f)));
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeCap(Paint.Cap.ROUND);
            glowPaint.setStyle(Paint.Style.FILL);
            iconPaint.setStyle(Paint.Style.STROKE);
            iconPaint.setStrokeCap(Paint.Cap.ROUND);
            iconPaint.setStrokeJoin(Paint.Join.ROUND);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextAlign(Paint.Align.CENTER);
            setClickable(true);
            setFocusable(true);
            snapColors();
        }

        public void setDark(boolean dark, int accentColor, int textColor) {
            this.dark = dark;
            this.accentColor = accentColor;
            this.textColor = textColor;
            shaderKey = 0;
            snapColors();
            invalidate();
        }

        /** 0 terputus, 1 menyambung, 2 tersambung, 3 memutuskan. */
        public void setState(int state) {
            int s = Math.max(0, Math.min(3, state));
            if (s == this.state && !transitioning) {
                invalidate();
                return;
            }
            this.state = s;
            computeTargets();
            if (animationsEnabled(getContext())) {
                fromRing = shownRing;
                fromIcon = shownIcon;
                fromFillTint = shownFillTint;
                transitionStart = SystemClock.uptimeMillis();
                transitioning = true;
            } else {
                snapColors();
            }
            scheduleFrame();
            invalidate();
        }

        public void setLabel(String label) {
            this.label = label != null ? label : "";
            setContentDescription(this.label);
            invalidate();
        }

        private void computeTargets() {
            switch (state) {
                case STATE_CONNECTED:
                    toRing = withAlpha(accentColor, 255);
                    toIcon = accentColor;
                    toFillTint = withAlpha(accentColor, dark ? 64 : 52);
                    break;
                case STATE_CONNECTING:
                case STATE_DISCONNECTING:
                    toRing = withAlpha(accentColor, 210);
                    toIcon = mix(textColor, accentColor, 0.65f);
                    toFillTint = withAlpha(accentColor, dark ? 40 : 34);
                    break;
                case STATE_DISCONNECTED:
                default:
                    toRing = withAlpha(textColor, dark ? 64 : 84);
                    toIcon = withAlpha(textColor, dark ? 190 : 210);
                    toFillTint = withAlpha(Color.WHITE, dark ? 30 : 96);
                    break;
            }
        }

        private void snapColors() {
            computeTargets();
            shownRing = toRing;
            shownIcon = toIcon;
            shownFillTint = toFillTint;
            transitioning = false;
        }

        private void updateTransition() {
            if (!transitioning) return;
            float f = (SystemClock.uptimeMillis() - transitionStart)
                    / (float) TRANSITION_MS;
            if (f >= 1f) {
                snapColors();
                return;
            }
            float eased = 1f - (1f - f) * (1f - f); // decelerate
            shownRing = mix(fromRing, toRing, eased);
            shownIcon = mix(fromIcon, toIcon, eased);
            shownFillTint = mix(fromFillTint, toFillTint, eased);
        }

        private boolean needsAnimation() {
            return isAttachedToWindow()
                    && animationsEnabled(getContext())
                    && (state != STATE_DISCONNECTED || transitioning);
        }

        private void scheduleFrame() {
            if (framePosted || !needsAnimation()) return;
            framePosted = true;
            postDelayed(frameRunnable, 16L);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            scheduleFrame();
        }

        @Override
        protected void onDetachedFromWindow() {
            removeCallbacks(frameRunnable);
            framePosted = false;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int def = Math.round(dp(getContext(), 190f));
            setMeasuredDimension(resolveSize(def, widthMeasureSpec),
                    resolveSize(def, heightMeasureSpec));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            updateTransition();
            Context ctx = getContext();
            float cx = w / 2f;
            float cy = h / 2f;
            float diameter = Math.min(w, h);
            float outerR = diameter / 2f - dp(ctx, 5f);
            float ringR = outerR - dp(ctx, 2f);
            float circleR = ringR - dp(ctx, 11f);
            if (circleR <= 0) return;
            long now = SystemClock.uptimeMillis();
            boolean animate = animationsEnabled(ctx);

            // Cincin luar sesuai state.
            ringPaint.setStrokeWidth(dp(ctx, 3f));
            if (state == STATE_CONNECTED) {
                if (animate) {
                    float phase = (now % PULSE_MS) / (float) PULSE_MS;
                    float pulseR = circleR + dp(ctx, 4f)
                            + phase * dp(ctx, 10f);
                    ringPaint.setColor(withAlpha(accentColor,
                            Math.round(120f * (1f - phase))));
                    ringPaint.setStrokeWidth(dp(ctx, 2f));
                    canvas.drawCircle(cx, cy, pulseR, ringPaint);
                    ringPaint.setStrokeWidth(dp(ctx, 3f));
                }
                ringPaint.setColor(shownRing);
                canvas.drawCircle(cx, cy, ringR, ringPaint);
            } else if (state == STATE_CONNECTING || state == STATE_DISCONNECTING) {
                ringPaint.setColor(withAlpha(textColor, dark ? 36 : 52));
                canvas.drawCircle(cx, cy, ringR, ringPaint);
                float start = animate
                        ? (now % SPIN_MS) / (float) SPIN_MS * 360f : -90f;
                if (state == STATE_DISCONNECTING) start = -start;
                ringPaint.setColor(shownRing);
                oval.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
                canvas.drawArc(oval, start, 105f, false, ringPaint);
            } else {
                ringPaint.setColor(shownRing);
                canvas.drawCircle(cx, cy, ringR, ringPaint);
            }

            // Isi kaca: gradien translusen bertint state.
            float top = cy - circleR;
            float bottom = cy + circleR;
            int key = shownFillTint * 31 + (dark ? 1 : 0);
            if (key != shaderKey || top != shaderTop || bottom != shaderBottom) {
                shaderKey = key;
                shaderTop = top;
                shaderBottom = bottom;
                int fillTop = mix(dark
                                ? withAlpha(Color.rgb(16, 26, 23), 190)
                                : withAlpha(Color.WHITE, 150),
                        shownFillTint, 0.75f);
                int fillBottom = mix(dark
                                ? withAlpha(Color.rgb(8, 14, 13), 205)
                                : withAlpha(Color.WHITE, 108),
                        withAlpha(shownFillTint, Color.alpha(shownFillTint) / 2),
                        0.75f);
                fillPaint.setShader(new LinearGradient(0, top, 0, bottom,
                        fillTop, fillBottom, Shader.TileMode.CLAMP));
                strokePaint.setShader(new LinearGradient(0, top, 0, bottom,
                        withAlpha(Color.WHITE, dark ? 150 : 220),
                        withAlpha(Color.WHITE, dark ? 18 : 48),
                        Shader.TileMode.CLAMP));
                highlightPaint.setShader(new LinearGradient(0, top, 0,
                        cy - circleR * 0.1f,
                        withAlpha(Color.WHITE, dark ? 85 : 170),
                        withAlpha(Color.WHITE, 0),
                        Shader.TileMode.CLAMP));
            }
            canvas.drawCircle(cx, cy, circleR, fillPaint);

            // Highlight lengkung tipis di dalam tepi atas.
            canvas.save();
            clipPath.reset();
            clipPath.addCircle(cx, cy, circleR, Path.Direction.CW);
            canvas.clipPath(clipPath);
            canvas.clipRect(cx - circleR, top, cx + circleR, cy - circleR * 0.1f);
            canvas.drawCircle(cx, cy, circleR - dp(ctx, 1.6f), highlightPaint);
            canvas.restore();

            canvas.drawCircle(cx, cy, circleR - strokePaint.getStrokeWidth() / 2f,
                    strokePaint);

            // Ikon power di tengah atas.
            float iconCy = cy - circleR * 0.20f;
            float iconR = circleR * 0.30f;
            iconPaint.setColor(shownIcon);
            iconPaint.setStrokeWidth(Math.max(dp(ctx, 2.6f), circleR * 0.048f));
            oval.set(cx - iconR, iconCy - iconR, cx + iconR, iconCy + iconR);
            canvas.drawArc(oval, -50f, 260f, false, iconPaint);
            canvas.drawLine(cx, iconCy - iconR * 1.22f, cx, iconCy - iconR * 0.18f,
                    iconPaint);

            // Label di bawah ikon, di dalam lingkaran.
            if (!label.isEmpty()) {
                float textSize = TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_SP, 16f,
                        getResources().getDisplayMetrics());
                textPaint.setTextSize(textSize);
                float maxWidth = circleR * 1.55f;
                float measured = textPaint.measureText(label);
                if (measured > maxWidth && measured > 0) {
                    textPaint.setTextSize(textSize * maxWidth / measured);
                }
                textPaint.setColor(withAlpha(textColor, 242));
                float textY = cy + circleR * 0.52f;
                canvas.drawText(label, cx, textY, textPaint);
            }
        }
    }

    // ------------------------------------------------------------------
    // Util animasi sentuh / masuk / haptik
    // ------------------------------------------------------------------

    /**
     * Tekan: scale 0,96 (120ms); lepas: kembali 1,0 spring ringan
     * (OvershootInterpolator, 260ms). Return false supaya klik tetap
     * jalan (view diasumsikan clickable, mis. punya OnClickListener).
     */
    public static void pressFeedback(final View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (!animationsEnabled(view.getContext())) {
                    view.animate().cancel();
                    view.setScaleX(1f);
                    view.setScaleY(1f);
                    return false;
                }
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        view.animate().cancel();
                        view.animate()
                                .scaleX(0.96f).scaleY(0.96f)
                                .setDuration(120L)
                                .setInterpolator(new DecelerateInterpolator())
                                .start();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().cancel();
                        view.animate()
                                .scaleX(1f).scaleY(1f)
                                .setDuration(260L)
                                .setInterpolator(new OvershootInterpolator(1.4f))
                                .start();
                        break;
                    default:
                        break;
                }
                return false;
            }
        });
    }

    /** Muncul halus: alpha 0->1 + geser naik 28dp->0, 380ms. */
    public static void animateIn(View v, long delayMs) {
        v.animate().cancel();
        if (!animationsEnabled(v.getContext())) {
            v.setAlpha(1f);
            v.setTranslationY(0f);
            return;
        }
        v.setAlpha(0f);
        v.setTranslationY(dp(v.getContext(), 28f));
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(380L)
                .setStartDelay(Math.max(0L, delayMs))
                .setInterpolator(new DecelerateInterpolator())
                .setListener(null)
                .start();
    }

    /** Getar ketuk ringan bila diaktifkan di pengaturan. */
    public static void haptic(View v, boolean enabled) {
        if (!enabled) return;
        try {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        } catch (Exception ignored) {
            // Haptik tidak tersedia di perangkat ini; abaikan.
        }
    }
}
