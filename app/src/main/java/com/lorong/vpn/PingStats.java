package com.lorong.vpn;

/**
 * Statistik tes ping latensi TCP, murni tanpa Android supaya bisa
 * dites di JVM (tests/jvm/TestMain.java).
 *
 * Sampel adalah milidetik hasil satu tembakan TCP connect;
 * nilai negatif (konvensi aplikasi: -2) berarti tembakan gagal
 * (timeout/refused). Kegagalan tidak pernah dihitung sebagai 0 ms:
 * rata-rata hanya dari sampel valid, dan bila semua gagal tidak
 * ada rata-rata sama sekali (hasAverage=false).
 */
public final class PingStats {
    private PingStats() {}

    public static final class Stats {
        /** Jumlah tembakan yang dicoba (panjang array sampel). */
        public final int total;
        /** Jumlah tembakan yang berhasil (sampel >= 0). */
        public final int valid;
        /** true bila ada minimal satu sampel valid. */
        public final boolean hasAverage;
        /** Rata-rata sampel valid (dibulatkan); -1 bila tidak ada. */
        public final long average;
        /** Sampel valid terkecil; -1 bila tidak ada. */
        public final long min;
        /** Sampel valid terbesar; -1 bila tidak ada. */
        public final long max;
        /**
         * Jitter sederhana: rata-rata selisih absolut antar sampel
         * valid yang berurutan (sampel gagal di tengah dilewati,
         * jadi yang dibandingkan adalah valid sebelumnya dengan
         * valid berikutnya). 0 bila sampel valid kurang dari 2.
         */
        public final long jitter;

        Stats(int total, int valid, long average, long min, long max,
              long jitter) {
            this.total = total;
            this.valid = valid;
            this.hasAverage = valid > 0;
            this.average = average;
            this.min = min;
            this.max = max;
            this.jitter = jitter;
        }
    }

    public static Stats compute(long[] samples) {
        if (samples == null) samples = new long[0];
        int valid = 0;
        long sum = 0;
        long min = -1;
        long max = -1;
        long prevValid = -1;
        long jitterSum = 0;
        int jitterPairs = 0;
        for (long sample : samples) {
            if (sample < 0) continue; // gagal: bukan 0 ms
            valid++;
            sum += sample;
            if (min < 0 || sample < min) min = sample;
            if (sample > max) max = sample;
            if (prevValid >= 0) {
                jitterSum += Math.abs(sample - prevValid);
                jitterPairs++;
            }
            prevValid = sample;
        }
        if (valid == 0) {
            return new Stats(samples.length, 0, -1, -1, -1, 0);
        }
        long average = Math.round((double) sum / valid);
        long jitter = jitterPairs == 0 ? 0
                : Math.round((double) jitterSum / jitterPairs);
        return new Stats(samples.length, valid, average, min, max, jitter);
    }

    /**
     * Ringkasan satu baris, mis.
     * "rata-rata 87 ms • min 80 • maks 95 • jitter 4 ms • 5/5 berhasil".
     * Semua gagal: "gagal semua • 0/5 berhasil" (tanpa rata-rata 0).
     */
    public static String format(Stats stats) {
        if (stats == null || !stats.hasAverage) {
            int total = stats == null ? 0 : stats.total;
            return "gagal semua • 0/" + total + " berhasil";
        }
        return "rata-rata " + stats.average + " ms"
                + " • min " + stats.min
                + " • maks " + stats.max
                + " • jitter " + stats.jitter + " ms"
                + " • " + stats.valid + "/" + stats.total + " berhasil";
    }

    /**
     * Rincian per tembakan, mis. "#1 80 ms • #2 gagal • #3 95 ms".
     * Hanya {@code attempted} tembakan pertama yang ditampilkan,
     * supaya hasil sebagian (dibatalkan di tengah) tetap jujur.
     */
    public static String shotsLabel(long[] samples, int attempted) {
        if (samples == null || attempted <= 0) return "";
        int shown = Math.min(attempted, samples.length);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < shown; i++) {
            if (i > 0) sb.append(" • ");
            sb.append('#').append(i + 1).append(' ');
            if (samples[i] >= 0) sb.append(samples[i]).append(" ms");
            else sb.append("gagal");
        }
        return sb.toString();
    }

    // ---- Label jalur (jujur soal apa yang diukur) ----

    /** Ping TCP langsung ke alamat:port server, tanpa tunnel. */
    public static String directLabel() {
        return "Ping langsung";
    }

    public static String directHint(String address, int port) {
        return "TCP connect ke " + address + ":" + port
                + " tanpa tunnel (latensi TCP, bukan ICMP).";
    }

    /** Jalur lewat tunnel hanya terukur saat sedang tersambung. */
    public static String tunnelLabel(boolean connected) {
        return connected ? "Lewat tunnel" : "Lewat tunnel: sambungkan dulu";
    }

    public static String tunnelHint(boolean connected) {
        if (!connected) {
            return "Sambungkan dulu untuk mengukur jalur lewat tunnel "
                    + "ke " + Socks5Ping.TARGET_HOST + ":"
                    + Socks5Ping.TARGET_PORT + " via server.";
        }
        return "TCP connect ke " + Socks5Ping.TARGET_HOST + ":"
                + Socks5Ping.TARGET_PORT
                + " lewat SOCKS lokal via server (latensi TCP, bukan ICMP).";
    }
}
