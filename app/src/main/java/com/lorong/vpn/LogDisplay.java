package com.lorong.vpn;

/**
 * Pemotongan teks log untuk TAMPILAN saja (murni, tanpa Android,
 * bisa dites JVM).
 *
 * Pelajaran v1.3.3: halaman Log menampilkan seluruh log (sampai
 * 400 baris/60.000 char) dalam satu TextView selectable; mengukur
 * dan me-layout teks sebesar itu di UI thread bikin pindah menu
 * dari Log menunggu 2-5 detik di Galaxy A56 (kadang-kadang, cache
 * dingin). Tampilan kini dibatasi baris terakhir; teks penuh hasil
 * filter tetap dipakai Salin/Bagikan/Ekspor.
 */
public final class LogDisplay {
    /** Batas baris yang dirender di layar. */
    public static final int MAX_DISPLAY_LINES = 150;

    private LogDisplay() {}

    public static final class Result {
        /** Teks yang dirender (maks MAX_DISPLAY_LINES baris terakhir). */
        public final String text;
        public final int shownLines;
        public final int totalLines;
        public final boolean truncated;

        Result(String text, int shownLines, int totalLines) {
            this.text = text;
            this.shownLines = shownLines;
            this.totalLines = totalLines;
            this.truncated = shownLines < totalLines;
        }

        /** Keterangan jujur di UI; kosong bila tidak dipotong. */
        public String note() {
            if (!truncated) return "";
            return "Menampilkan " + shownLines + " baris terakhir dari "
                    + totalLines + " baris. Salin/Bagikan/Ekspor tetap "
                    + "seluruh log hasil filter.";
        }
    }

    /**
     * Potong {@code fullText} (hasil filter, baris dipisah '\n')
     * menjadi maks {@code maxLines} baris terakhir. Baris kosong di
     * ujung (newline penutup) tidak dihitung sebagai baris.
     */
    public static Result cap(String fullText, int maxLines) {
        if (fullText == null || fullText.isEmpty()) {
            return new Result("", 0, 0);
        }
        // Hitung baris tanpa split array besar: pindai dari belakang
        // cari awal baris ke-maxLines dari akhir, sekalian hitung total.
        int total = 0;
        int cutIndex = 0;
        int seenFromEnd = 0;
        int end = fullText.length();
        // Abaikan newline penutup tunggal di ujung.
        if (end > 0 && fullText.charAt(end - 1) == '\n') end--;
        for (int i = end - 1; i >= 0; i--) {
            if (fullText.charAt(i) == '\n') {
                total++;
                seenFromEnd++;
                if (seenFromEnd == maxLines) cutIndex = i + 1;
            }
        }
        total++; // baris pertama (tanpa newline di depannya)
        if (total <= maxLines) {
            return new Result(fullText, total, total);
        }
        return new Result(fullText.substring(cutIndex), maxLines, total);
    }

    public static Result cap(String fullText) {
        return cap(fullText, MAX_DISPLAY_LINES);
    }
}
