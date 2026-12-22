# Lorong — VPN tunnel VLESS / VMess

Nama kerja sementara, belum final. Ganti nama aplikasi cukup di
`app/src/main/res/values/strings.xml` (`app_name`).

Aplikasi VPN tunnel Android dengan mesin **Xray core** resmi
(`libv2ray.aar` dari rilis 2dust/AndroidLibXrayLite v26.12.11,
terpin SHA-256 di `deps.lock`). Protokol VLESS/VMess dijalankan
core-nya, bukan ditulis ulang.

## Riwayat versi

- **v1.0.2 terkonfirmasi connect** (2026-12-22): di Galaxy A56,
  tunnel tersambung dan IP publik berubah dari IP langsung ke IP
  server. Ini versi pertama yang terbukti jalan di perangkat.
- **v1.0.2** (2026-12-21): fix connect + APK lebih kecil, fitur sama.
  v1.0.1 terinstall di A56 tapi connect VMess gagal
  `invalid UUID: ` (kosong): outbound dibangun flat
  `settings{address,port,users}`, padahal Xray minta
  `settings.vnext[0]{address,port,users}`. Parser VLESS+VMess
  diperbaiki, server lama terimpor dimigrasi otomatis saat dimuat
  (parse ulang dari link asli, id/nama dipertahankan, tidak perlu
  impor ulang). Sekalian `libgojni.so` dikompres Deflate di APK
  (manifest `extractNativeLibs="true"`, Android mengekstrak saat
  install): APK 34,9 MB → 11,97 MB. `resources.arsc` tetap Stored.
  Tes regresi JVM di `tests/jvm/` (24 cek, UUID dummy).
- **v1.0.1** (2026-12-21): fix install saja, fitur sama persis v1.0.
  v1.0 gagal install di Galaxy A56 ("Aplikasi tidak diinstal" setelah
  tap "Tetap instal" di Play Protect) karena `resources.arsc` ikut
  terkompresi Deflate saat rakit APK manual — Android menolaknya di
  targetSdk 34. v1.0.1 menyimpannya Stored (tanpa kompresi), dan
  `build.sh` gagal otomatis bila `resources.arsc` tidak Stored
  (sejak v1.0.2 cek ini tidak lagi mewajibkan `.so` Stored).
- **v1.0** (2026-12-21): rilis pertama, tidak bisa diinstall (di atas).

## Fitur v1.0

- Impor link `vless://` dan `vmess://` (tempel), daftar server lokal,
  pilih/hapus server.
- Connect/disconnect lewat Android VpnService; TUN fd diserahkan
  langsung ke Xray core (inbound `tun`), tanpa tun2socks terpisah.
- Status koneksi, cek IP publik (langsung vs lewat tunnel via SOCKS
  lokal 127.0.0.1:10808), log koneksi bisa disalin.
- Per-app: kosong = semua aplikasi lewat VPN; centang aplikasi
  tertentu untuk mode hanya-aplikasi-itu.
- Tema terang/gelap, bahasa Indonesia.
- Log crash framework-only ke Download/Lorong-crash.log + shortcut
  tekan-lama "Log crash".

## Batasan jujur

- **arm64-v8a saja** (Galaxy A56 aman). ABI lain tidak disertakan.
- geoip/geosite `.dat` tidak dibundel (config v1 tidak memakai aturan
  geo), hemat ~28 MB.
- UDP (termasuk Minecraft Bedrock) **belum dijanjikan tembus**;
  belum teruji di perangkat.
- Belum ada: QR scan, subscription, routing rules, speed test,
  auto-reconnect, IPv6.
- Config server tersimpan lokal tanpa enkripsi (SharedPreferences).

## Build

`libv2ray.aar` tidak ikut di repo ini (biner besar). Ambil dari
rilis resmi
[2dust/AndroidLibXrayLite v26.12.11](https://github.com/2dust/AndroidLibXrayLite/releases/tag/v26.12.11),
taruh sebagai `deps/libv2ray.aar`, dan pastikan SHA-256-nya cocok
dengan yang terpin di `deps.lock` sebelum build.

Di VM Muse: `./build.sh` (aapt2 + javac + d8 manual, Gradle tidak
bisa jalan di sandbox VM). Proyek Gradle disertakan untuk mesin
normal; `libv2ray.aar` di `deps/` dirujuk sebagai flat file
dependency.

Keystore lokal `lorong-release.keystore`, password di
`.keystore-password` (chmod 600) — jangan commit keduanya.

## Kontributor

- **Nata** ([Nataslamet](https://github.com/Nataslamet)) — pemilik
  proyek, penguji di Galaxy A56.
- **Muse** — menulis kode, build, dan dokumentasi bersama Nata.
