package com.lorong.vpn;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Ukur latensi TCP lewat SOCKS5 lokal Xray (127.0.0.1:10808) ke
 * target uji tetap ringan 1.1.1.1:443. Handshake SOCKS5 ditulis
 * sendiri (tanpa library): greeting no-auth, lalu CONNECT IPv4.
 *
 * Yang diukur: connect ke SOCKS lokal + handshake + connect dari
 * server proxy ke 1.1.1.1:443, sampai balasan CONNECT sukses.
 * Tidak ada data aplikasi yang diunduh/diunggah sesudahnya;
 * socket langsung ditutup. Ini latensi TCP, bukan ICMP.
 *
 * Murni Java (tanpa Android) supaya handshake-nya bisa dites di
 * JVM melawan SOCKS5 palsu lokal.
 */
public final class Socks5Ping {
    public static final String TARGET_HOST = "1.1.1.1";
    public static final int TARGET_PORT = 443;

    private Socks5Ping() {}

    /** Greeting SOCKS5: versi 5, satu metode, no-auth (0x00). */
    static byte[] greeting() {
        return new byte[]{0x05, 0x01, 0x00};
    }

    /**
     * Request CONNECT ke alamat IPv4 dotted-quad.
     * Format: VER=5 CMD=1 RSV=0 ATYP=1 DST.ADDR(4) DST.PORT(2 BE).
     */
    static byte[] connectRequest(String ipv4, int port) {
        String[] parts = ipv4 == null ? new String[0] : ipv4.split("\\.");
        if (parts.length != 4) {
            throw new IllegalArgumentException("bukan IPv4: " + ipv4);
        }
        byte[] request = new byte[10];
        request[0] = 0x05;
        request[1] = 0x01; // CONNECT
        request[2] = 0x00;
        request[3] = 0x01; // ATYP IPv4
        for (int i = 0; i < 4; i++) {
            int octet;
            try {
                octet = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("bukan IPv4: " + ipv4);
            }
            if (octet < 0 || octet > 255) {
                throw new IllegalArgumentException("bukan IPv4: " + ipv4);
            }
            request[4 + i] = (byte) octet;
        }
        request[8] = (byte) ((port >>> 8) & 0xFF);
        request[9] = (byte) (port & 0xFF);
        return request;
    }

    private static void readFully(InputStream in, byte[] buf) throws IOException {
        int offset = 0;
        while (offset < buf.length) {
            int read = in.read(buf, offset, buf.length - offset);
            if (read < 0) throw new IOException("SOCKS5: balasan terpotong");
            offset += read;
        }
    }

    /**
     * Baca balasan CONNECT SOCKS5 dan pastikan sukses (REP=0).
     * BND.ADDR dibaca sesuai ATYP (IPv4/domain/IPv6) lalu dibuang.
     */
    static void readConnectReply(InputStream in) throws IOException {
        byte[] head = new byte[4];
        readFully(in, head);
        if (head[0] != 0x05) {
            throw new IOException("SOCKS5: versi balasan bukan 5");
        }
        if (head[1] != 0x00) {
            throw new IOException("SOCKS5: CONNECT ditolak, REP="
                    + (head[1] & 0xFF));
        }
        int atyp = head[3] & 0xFF;
        int addrLen;
        switch (atyp) {
            case 0x01: addrLen = 4; break;
            case 0x04: addrLen = 16; break;
            case 0x03: {
                int len = in.read();
                if (len < 0) throw new IOException("SOCKS5: balasan terpotong");
                addrLen = len;
                break;
            }
            default:
                throw new IOException("SOCKS5: ATYP tidak dikenal " + atyp);
        }
        readFully(in, new byte[addrLen + 2]); // BND.ADDR + BND.PORT
    }

    /**
     * Handshake SOCKS5 penuh di atas stream yang sudah tersambung:
     * greeting no-auth, lalu CONNECT, lalu pastikan balasan sukses.
     * Dipisah dari socket supaya byte-nya bisa dites di JVM dengan
     * stream in-memory (VM build mencegat TCP Java, jadi tes socket
     * asli tidak bisa jalan di sini; di HP socket-nya socket biasa).
     */
    public static void handshake(InputStream in, OutputStream out,
                          String targetHost, int targetPort)
            throws IOException {
        out.write(greeting());
        out.flush();
        byte[] method = new byte[2];
        readFully(in, method);
        if (method[0] != 0x05 || method[1] != 0x00) {
            throw new IOException("SOCKS5: no-auth ditolak");
        }
        out.write(connectRequest(targetHost, targetPort));
        out.flush();
        readConnectReply(in);
    }

    /**
     * Satu tembakan lewat tunnel. Mengembalikan milidetik, atau -2
     * bila gagal (timeout, SOCKS lokal tidak menjawab, CONNECT
     * ditolak, dll). Jalan di thread latar.
     */
    public static long measureMs(String socksHost, int socksPort,
                                 String targetHost, int targetPort,
                                 int timeoutMs) {
        long start = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(socksHost, socksPort),
                    timeoutMs);
            socket.setSoTimeout(timeoutMs);
            handshake(socket.getInputStream(), socket.getOutputStream(),
                    targetHost, targetPort);
            return Math.max(0, (System.nanoTime() - start) / 1_000_000L);
        } catch (Exception e) {
            return -2;
        }
    }
}
