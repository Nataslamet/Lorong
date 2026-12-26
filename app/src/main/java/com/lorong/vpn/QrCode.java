package com.lorong.vpn;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Encoder QR Code mode byte, level koreksi error M, versi 1-40.
 * Ditulis sendiri (tanpa library) supaya APK tidak membengkak:
 * hanya dipakai untuk menampilkan QR link profil agar bisa dipindai
 * HP lain, tanpa izin kamera. Kelas murni tanpa dependensi Android
 * supaya bisa dites di JVM; kebenaran hasil diverifikasi dengan
 * decoder QR independen di tes (bukan bagian APK).
 *
 * Tabel blok/ECC per versi mengikuti tabel standar QR (level M).
 */
public final class QrCode {

    public static final class Result {
        /** modules[y][x], true = modul gelap. Tanpa quiet zone. */
        public final boolean[][] modules;
        public final int version;
        public final int size;
        public final int mask;

        Result(boolean[][] modules, int version, int mask) {
            this.modules = modules;
            this.version = version;
            this.size = modules.length;
            this.mask = mask;
        }
    }

    // Level M, indeks 0 = versi 1.
    private static final int[] ECC_PER_BLOCK = {
            10, 16, 26, 18, 24, 16, 18, 22, 22, 26,
            30, 22, 22, 24, 24, 28, 28, 26, 26, 26,
            26, 28, 28, 28, 28, 28, 28, 28, 28, 28,
            28, 28, 28, 28, 28, 28, 28, 28, 28, 28};
    private static final int[] NUM_BLOCKS = {
            1, 1, 1, 2, 2, 4, 4, 4, 5, 5,
            5, 8, 9, 9, 10, 10, 11, 13, 14, 16,
            17, 17, 18, 20, 21, 23, 25, 26, 28, 29,
            31, 33, 35, 37, 38, 40, 43, 45, 47, 49};

    private QrCode() {}

    /** Kapasitas byte mode byte level M untuk versi tertentu. */
    public static int capacityBytes(int version) {
        int dataCodewords = dataCodewords(version);
        int countBits = version <= 9 ? 8 : 16;
        return (dataCodewords * 8 - 4 - countBits) / 8;
    }

    private static int dataCodewords(int version) {
        return totalCodewords(version)
                - ECC_PER_BLOCK[version - 1] * NUM_BLOCKS[version - 1];
    }

    private static int totalCodewords(int version) {
        int result = (16 * version + 128) * version + 64;
        if (version >= 2) {
            int numAlign = version / 7 + 2;
            result -= (25 * numAlign - 10) * numAlign - 55;
            if (version >= 7) result -= 36;
        }
        return result / 8;
    }

    /**
     * Encode teks UTF-8 jadi matriks QR versi terkecil yang muat.
     *
     * @throws IllegalArgumentException bila teks kosong atau lebih
     *         panjang dari kapasitas versi 40-M (2.331 byte).
     */
    public static Result encode(String text) {
        if (text == null || text.isEmpty()) {
            throw new IllegalArgumentException("Teks QR kosong");
        }
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int version = -1;
        for (int v = 1; v <= 40; v++) {
            if (data.length <= capacityBytes(v)) {
                version = v;
                break;
            }
        }
        if (version < 0) {
            throw new IllegalArgumentException(
                    "Link terlalu panjang untuk QR (" + data.length
                            + " byte, maks " + capacityBytes(40) + ")");
        }
        byte[] dataCodewords = buildDataCodewords(data, version);
        byte[] allCodewords = addEccAndInterleave(dataCodewords, version);
        return drawMatrix(allCodewords, version, -1);
    }

    // ---- Data codewords ----

    private static byte[] buildDataCodewords(byte[] data, int version) {
        int capacityBits = dataCodewords(version) * 8;
        BitBuffer bits = new BitBuffer();
        bits.append(0b0100, 4); // mode byte
        bits.append(data.length, version <= 9 ? 8 : 16);
        for (byte b : data) bits.append(b & 0xFF, 8);
        // Terminator + ratakan ke byte + pad EC 11 bergantian.
        bits.append(0, Math.min(4, capacityBits - bits.length()));
        bits.append(0, (8 - bits.length() % 8) % 8);
        for (int pad = 0xEC; bits.length() < capacityBits; pad ^= 0xEC ^ 0x11) {
            bits.append(pad, 8);
        }
        return bits.toBytes();
    }

    private static final class BitBuffer {
        private final List<Boolean> bits = new ArrayList<>();

        void append(int value, int length) {
            for (int i = length - 1; i >= 0; i--) {
                bits.add(((value >>> i) & 1) != 0);
            }
        }

        int length() {
            return bits.size();
        }

        byte[] toBytes() {
            byte[] out = new byte[bits.size() / 8];
            for (int i = 0; i < bits.size(); i++) {
                if (bits.get(i)) out[i / 8] |= (byte) (1 << (7 - i % 8));
            }
            return out;
        }
    }

    // ---- Reed-Solomon + interleave ----

    private static byte[] addEccAndInterleave(byte[] data, int version) {
        int numBlocks = NUM_BLOCKS[version - 1];
        int eccLen = ECC_PER_BLOCK[version - 1];
        int total = totalCodewords(version);
        int numShortBlocks = numBlocks - total % numBlocks;
        int shortBlockLen = total / numBlocks;

        List<byte[]> blocks = new ArrayList<>();
        byte[] divisor = reedSolomonDivisor(eccLen);
        int offset = 0;
        for (int i = 0; i < numBlocks; i++) {
            int dataLen = shortBlockLen - eccLen + (i >= numShortBlocks ? 1 : 0);
            byte[] block = new byte[dataLen + eccLen];
            System.arraycopy(data, offset, block, 0, dataLen);
            offset += dataLen;
            byte[] ecc = reedSolomonRemainder(block, dataLen, divisor);
            System.arraycopy(ecc, 0, block, dataLen, eccLen);
            blocks.add(block);
        }

        byte[] result = new byte[total];
        int pos = 0;
        int maxDataLen = shortBlockLen - eccLen + 1;
        for (int i = 0; i < maxDataLen; i++) {
            for (int b = 0; b < numBlocks; b++) {
                byte[] block = blocks.get(b);
                int dataLen = block.length - eccLen;
                if (i < dataLen) result[pos++] = block[i];
            }
        }
        for (int i = 0; i < eccLen; i++) {
            for (int b = 0; b < numBlocks; b++) {
                byte[] block = blocks.get(b);
                result[pos++] = block[block.length - eccLen + i];
            }
        }
        return result;
    }

    private static byte[] reedSolomonDivisor(int degree) {
        byte[] result = new byte[degree];
        result[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < result.length; j++) {
                result[j] = (byte) reedSolomonMultiply(result[j] & 0xFF, root);
                if (j + 1 < result.length) result[j] ^= result[j + 1];
            }
            root = reedSolomonMultiply(root, 0x02);
        }
        return result;
    }

    private static byte[] reedSolomonRemainder(byte[] data, int dataLen,
                                               byte[] divisor) {
        byte[] result = new byte[divisor.length];
        for (int i = 0; i < dataLen; i++) {
            int factor = (data[i] & 0xFF) ^ (result[0] & 0xFF);
            System.arraycopy(result, 1, result, 0, result.length - 1);
            result[result.length - 1] = 0;
            for (int j = 0; j < result.length; j++) {
                result[j] ^= (byte) reedSolomonMultiply(
                        divisor[j] & 0xFF, factor);
            }
        }
        return result;
    }

    private static int reedSolomonMultiply(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            if (((y >>> i) & 1) != 0) z ^= x;
        }
        return z;
    }

    // ---- Gambar matriks ----

    /** Untuk tes JVM: paksa mask tertentu (-1 = pilih otomatis). */
    static Result encodeWithMask(String text, int forcedMask) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int version = -1;
        for (int v = 1; v <= 40; v++) {
            if (data.length <= capacityBytes(v)) { version = v; break; }
        }
        if (version < 0) throw new IllegalArgumentException("terlalu panjang");
        return drawMatrix(addEccAndInterleave(
                buildDataCodewords(data, version), version), version, forcedMask);
    }

    private static Result drawMatrix(byte[] codewords, int version,
                                     int forcedMask) {
        int size = version * 4 + 17;
        boolean[][] modules = new boolean[size][size];
        boolean[][] function = new boolean[size][size];
        drawFunctionPatterns(modules, function, version);

        // Coba 8 mask, pilih penalti terkecil (aturan standar QR).
        boolean[][] best = null;
        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            if (forcedMask >= 0 && mask != forcedMask) continue;
            boolean[][] candidate = copyOf(modules);
            drawCodewords(candidate, function, codewords, mask);
            drawFormatBits(candidate, mask);
            int penalty = penaltyScore(candidate);
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                best = candidate;
                bestMask = mask;
            }
        }
        return new Result(best, version, bestMask);
    }

    private static boolean[][] copyOf(boolean[][] src) {
        boolean[][] out = new boolean[src.length][];
        for (int i = 0; i < src.length; i++) out[i] = src[i].clone();
        return out;
    }

    private static void setFunction(boolean[][] modules, boolean[][] function,
                                    int x, int y, boolean dark) {
        if (x < 0 || x >= modules.length || y < 0 || y >= modules.length) return;
        modules[y][x] = dark;
        function[y][x] = true;
    }

    private static void drawFunctionPatterns(boolean[][] modules,
                                             boolean[][] function,
                                             int version) {
        int size = modules.length;
        // Timing patterns.
        for (int i = 0; i < size; i++) {
            setFunction(modules, function, 6, i, i % 2 == 0);
            setFunction(modules, function, i, 6, i % 2 == 0);
        }
        // Finder patterns + separator (3 sudut).
        drawFinder(modules, function, 3, 3);
        drawFinder(modules, function, size - 4, 3);
        drawFinder(modules, function, 3, size - 4);
        // Alignment patterns.
        int[] align = alignmentPositions(version);
        for (int y : align) {
            for (int x : align) {
                if (!((x == align[0] && y == align[0])
                        || (x == align[0] && y == align[align.length - 1])
                        || (x == align[align.length - 1] && y == align[0]))) {
                    drawAlignment(modules, function, x, y);
                }
            }
        }
        // Cadangan area format bits (diisi per mask) + modul gelap.
        drawFormatBits(modules, 0);
        for (int i = 0; i < 9; i++) {
            function[8][i] = true;
            function[i][8] = true;
        }
        for (int i = 0; i < 8; i++) {
            function[8][size - 1 - i] = true;
            function[size - 1 - i][8] = true;
        }
        // Version info (versi >= 7).
        if (version >= 7) {
            int rem = version;
            for (int i = 0; i < 12; i++) {
                rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
            }
            int bits = version << 12 | rem;
            for (int i = 0; i < 18; i++) {
                boolean dark = ((bits >>> i) & 1) != 0;
                setFunction(modules, function, size - 11 + i % 3, i / 3, dark);
                setFunction(modules, function, i / 3, size - 11 + i % 3, dark);
            }
        }
    }

    private static void drawFinder(boolean[][] modules, boolean[][] function,
                                   int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                setFunction(modules, function, cx + dx, cy + dy,
                        dist != 2 && dist != 4);
            }
        }
    }

    private static void drawAlignment(boolean[][] modules,
                                      boolean[][] function, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                setFunction(modules, function, cx + dx, cy + dy,
                        Math.max(Math.abs(dx), Math.abs(dy)) != 1);
            }
        }
    }

    private static int[] alignmentPositions(int version) {
        if (version == 1) return new int[0];
        int num = version / 7 + 2;
        int size = version * 4 + 17;
        int step = version == 32 ? 26
                : (version * 4 + num * 2 + 1) / (num * 2 - 2) * 2;
        int[] result = new int[num];
        result[0] = 6;
        int pos = size - 7;
        for (int i = num - 1; i >= 1; i--, pos -= step) {
            result[i] = pos;
        }
        return result;
    }

    private static void drawFormatBits(boolean[][] modules, int mask) {
        int size = modules.length;
        int data = (0b00 << 3) | mask; // level M = 00
        int rem = data;
        for (int i = 0; i < 10; i++) {
            rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        }
        int bits = ((data << 10) | rem) ^ 0x5412;
        // Salinan pertama di sekitar finder kiri atas.
        for (int i = 0; i <= 5; i++) {
            modules[8][i] = getBit(bits, i);
        }
        modules[8][7] = getBit(bits, 6);
        modules[8][8] = getBit(bits, 7);
        modules[7][8] = getBit(bits, 8);
        for (int i = 9; i < 15; i++) {
            modules[14 - i][8] = getBit(bits, i);
        }
        // Salinan kedua: kanan atas + kiri bawah.
        for (int i = 0; i < 8; i++) {
            modules[8][size - 1 - i] = getBit(bits, i);
        }
        for (int i = 8; i < 15; i++) {
            modules[size - 15 + i][8] = getBit(bits, i);
        }
        modules[size - 8][8] = true; // modul gelap selalu
    }

    private static boolean getBit(int value, int index) {
        return ((value >>> index) & 1) != 0;
    }

    private static void drawCodewords(boolean[][] modules,
                                      boolean[][] function,
                                      byte[] codewords, int mask) {
        int size = modules.length;
        int bitIndex = 0;
        int totalBits = codewords.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? size - 1 - vert : vert;
                    if (!function[y][x]) {
                        boolean dark = false;
                        if (bitIndex < totalBits) {
                            dark = getBit(codewords[bitIndex / 8] & 0xFF,
                                    7 - bitIndex % 8);
                            bitIndex++;
                        }
                        if (maskCondition(mask, x, y)) dark = !dark;
                        modules[y][x] = dark;
                    }
                }
            }
        }
    }

    private static boolean maskCondition(int mask, int x, int y) {
        switch (mask) {
            case 0: return (x + y) % 2 == 0;
            case 1: return y % 2 == 0;
            case 2: return x % 3 == 0;
            case 3: return (x + y) % 3 == 0;
            case 4: return (x / 3 + y / 2) % 2 == 0;
            case 5: return (x * y) % 2 + (x * y) % 3 == 0;
            case 6: return ((x * y) % 2 + (x * y) % 3) % 2 == 0;
            case 7: return ((x + y) % 2 + (x * y) % 3) % 2 == 0;
            default: throw new IllegalArgumentException("mask " + mask);
        }
    }

    // ---- Skor penalti mask (aturan standar QR) ----

    private static int penaltyScore(boolean[][] m) {
        int size = m.length;
        int score = 0;
        // Aturan 1 + 3 per baris dan kolom, memakai riwayat run
        // untuk pola mirip finder (rasio 1:1:3:1:1).
        for (int y = 0; y < size; y++) {
            score += linePenalty(m[y], size);
            boolean[] column = new boolean[size];
            for (int x = 0; x < size; x++) column[x] = m[x][y];
            score += linePenalty(column, size);
        }
        // Aturan 2: blok 2x2 sewarna.
        for (int y = 0; y < size - 1; y++) {
            for (int x = 0; x < size - 1; x++) {
                boolean c = m[y][x];
                if (c == m[y][x + 1] && c == m[y + 1][x]
                        && c == m[y + 1][x + 1]) {
                    score += 3;
                }
            }
        }
        // Aturan 4: keseimbangan gelap/terang.
        int dark = 0;
        for (boolean[] row : m) {
            for (boolean cell : row) if (cell) dark++;
        }
        int total = size * size;
        int k = (Math.abs(dark * 20 - total * 10) + total - 1) / total - 1;
        score += k * 10;
        return score;
    }

    private static int linePenalty(boolean[] line, int size) {
        // Daftar run bergantian terang/gelap, diawali dan diakhiri
        // run terang virtual (quiet zone) sepanjang ukuran matriks.
        List<Integer> runs = new ArrayList<>();
        List<Boolean> colors = new ArrayList<>();
        runs.add(size);
        colors.add(false);
        boolean color = line[0];
        int run = 1;
        for (int i = 1; i < line.length; i++) {
            if (line[i] == color) {
                run++;
            } else {
                runs.add(run);
                colors.add(color);
                color = line[i];
                run = 1;
            }
        }
        runs.add(run);
        colors.add(color);
        runs.add(size);
        colors.add(false);
        // Gabungkan run terang virtual dengan run terang di tepi.
        if (!colors.get(1)) {
            runs.set(0, runs.get(0) + runs.get(1));
            runs.remove(1);
            colors.remove(1);
        }
        int last = runs.size() - 1;
        if (!colors.get(last - 1)) {
            runs.set(last, runs.get(last) + runs.get(last - 1));
            runs.remove(last - 1);
            colors.remove(last - 1);
        }

        int score = 0;
        // Aturan 1: run 5+ sewarna.
        for (int i = 1; i < runs.size() - 1; i++) {
            int len = runs.get(i);
            if (len >= 5) score += len - 2;
        }
        // Aturan 3: pola gelap-terang-gelap-terang-gelap rasio
        // 1:1:3:1:1 dengan ruang terang >= 4n di salah satu sisi
        // dan >= n di sisi lain.
        for (int i = 0; i + 6 < runs.size(); i++) {
            if (colors.get(i)) continue; // harus mulai run terang
            int n = runs.get(i + 1);
            if (n > 0
                    && runs.get(i + 2) == n
                    && runs.get(i + 3) == n * 3
                    && runs.get(i + 4) == n
                    && runs.get(i + 5) == n
                    && ((runs.get(i) >= n * 4 && runs.get(i + 6) >= n)
                        || (runs.get(i + 6) >= n * 4 && runs.get(i) >= n))) {
                score += 40;
            }
        }
        return score;
    }
}
