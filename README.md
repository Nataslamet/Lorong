# Lorong — VPN tunnel VLESS / VMess / Trojan / Shadowsocks

![Logo Lorong](assets/logo.svg)

Empat protokol dalam satu aplikasi: VLESS, VMess, Trojan, dan
Shadowsocks, dengan subscription, routing geo, edit profil
(port + bug host), Tes Ping, dan QR link profil.

Aplikasi VPN tunnel Android dengan mesin **Xray core** resmi
(`libv2ray.aar` dari rilis 2dust/AndroidLibXrayLite v26.12.11,
terpin SHA-256 di `deps.lock`). Protokol VLESS/VMess dijalankan
core-nya, bukan ditulis ulang.

## Riwayat versi

- **v1.3.3** (2026-12-25, ±18,5 MiB, terkonfirmasi oke di Galaxy
  A56 Nata 2026-12-26): perbaikan lag halaman Log — tampilan
  dibatasi 150 baris terakhir (Salin/Bagikan/Ekspor tetap seluruh
  log), teks log tidak lagi selectable, refresh tidak menggambar
  ulang bila isi sama, persist log di-debounce di latar. Detail
  di `CHANGELOG-v1.3.3.md`.
- **v1.3.2** (2026-12-22):
  **QR link profil** (tab Server > Menu > Tampilkan QR): QR mode
  byte level M versi 1-40 dibuat encoder tulisan sendiri
  (`QrCode.java`, tanpa library dan tanpa izin kamera), dengan
  peringatan kredensial + tombol Salin/Bagikan link sebagai
  cadangan; hasil encoder diverifikasi decoder QR independen di
  komputer (link realistis 298/300 ter-decode sintetis; sisanya
  pola yang membingungkan decoder uji, bukan data rusak — kalau
  QR susah dipindai, pakai Salin/Bagikan link). Keamanan:
  `CrashLogActivity` tidak `exported` lagi (aplikasi lain tidak
  bisa membuka layar log crash langsung; shortcut tekan-lama
  masuk lewat MainActivity, dan ada tombol Log crash di tab Log);
  `BootReceiver` menolak intent yang bukan `BOOT_COMPLETED` asli.
  Dokumentasi: `THIRD_PARTY_NOTICES.md` (atribusi
  AndroidLibXrayLite LGPL-3.0 + Xray-core MPL-2.0), README
  diperbarui. Always-on VPN sengaja **belum** diaktifkan (lihat
  Batasan jujur). Config masih tanpa enkripsi dan lisensi kode
  Lorong sendiri masih keputusan pemilik proyek — dua-duanya
  pekerjaan terpisah, tidak diselipkan di versi ini.

- **v1.3.1** (2026-12-22, ±18,5 MiB, belum rilis — tes perangkat
  dulu): **Tes Ping** menonjol di Beranda sejajar Cek IP publik
  (permintaan Nata: "buatin test ping juga lah anjir, masa check
  ip doang"). Dua jalur berlabel jujur, masing-masing 5 tembakan
  latensi TCP (bukan ICMP), hanya TCP connect tanpa unduh data:
  **Ping langsung** ke alamat:port server terpilih (hasil per
  tembakan + rata-rata/min/maks/jitter + x/5 berhasil; rata-rata
  disimpan ke pingMs server), dan **Lewat tunnel** ke
  1.1.1.1:443 via SOCKS lokal 127.0.0.1:10808 dengan handshake
  SOCKS5 tulisan sendiri (tanpa library) — saat tidak tersambung
  tampil "sambungkan dulu", bukan angka palsu. Tombol nonaktif
  selama tes + tombol Batal. Tab Server: ping semua dan ping
  satu server kini rata-rata 3 tembakan, ping semua menampilkan
  progres selesai/total dan bisa dibatalkan (hasil yang sudah
  masuk tetap disimpan); urut tercepat + pill warna tetap.
  Semua gagal tampil "gagal", tidak pernah rata-rata 0.
  Penyesuaian config: routing mode Langsung memberi rule
  inbound SOCKS -> proxy supaya jalur lewat tunnel/Cek IP tetap
  jujur lewat server, dan sniffing dimatikan di inbound SOCKS
  lokal (TUN tetap) supaya angka lewat tunnel tidak kegedean
  timeout sniff. Statistik di kelas murni `PingStats` +
  `Socks5Ping`, dites JVM.
- **v1.3.0** (2026-12-22, ±18,5 MiB, belum rilis — tes perangkat
  dulu): logo baru pilihan Nata nomor 8 (lorong origami lipatan
  kertas nuansa biru, flat — bukan liquid glass) sebagai adaptive
  icon + ikon legacy PNG per densitas; sumber di `assets/logo.png`
  dan `assets/logo.svg`. **Edit profil** server (Menu > Edit
  profil): formulir lengkap Dasar / Bug & TLS / Lanjutan — nama,
  alamat, **Port** (keyboard angka, tervalidasi 1-65535),
  UUID/password, transport, path/serviceName, keamanan,
  **Bug host (SNI)** dan **Bug host (Host header)** sebagai dua
  field terpisah (kosong = pakai alamat server), flow, alterId,
  method Shadowsocks, allowInsecure, Reality pbk/sid/spx. Simpan
  memvalidasi per field, menyusun ulang link + outbound (link hasil
  edit parse-ulang konsisten), id/status terpilih dipertahankan,
  ping direset. Server subscription yang diedit dilepas jadi
  manual bertanda pill "Edit manual" supaya perbarui subscription
  tidak menimpanya. **Tambah profil manual** dengan formulir yang
  sama (pilih protokol) untuk membuat profil tanpa link. Tema
  gelap jauh lebih gelap atas masukan Nata: latar mendekati hitam,
  blob gradien jauh lebih redup, kartu kaca gelap dengan tepi
  specular tetap terlihat; tema terang tidak berubah.
- **v1.2.0** (2026-12-22, ±18,4 MiB, belum rilis — tes perangkat
  dulu): rombak tampilan **Liquid Glass** gaya iOS 26, logika
  connect/parser/routing tidak berubah. Latar gradien mesh hidup
  (blur asli API 31+, di bawahnya blob radial lembut), kartu/
  tombol/dialog kaca translusen specular, tombol connect lingkaran
  kaca bercincin status (denyut saat tersambung, busur berputar
  saat menyambung), navigasi bawah kapsul kaca melayang dengan
  indikator meluncur, ikon outline gambar sendiri, animasi
  halaman/kartu stagger, tekan tombol membal, ikon tema
  matahari/bulan berputar, grafik trafik bezier gradien.
  Poles: kartu server terpilih di Beranda + ganti server cepat
  (bottom sheet), IP publik dicek otomatis sekali setelah
  tersambung, badge protokol + pill ping berwarna, keadaan
  kosong berikon, getaran sentuh (bisa dimatikan).
- **v1.1.0** (2026-12-22, ±18,4 MiB, belum rilis — tes perangkat
  dulu): paket fitur gaya HTTP Custom. Beranda tombol connect besar
  + durasi + grafik trafik realtime (TrafficStats UID aplikasi);
  protokol `trojan://` dan `ss://` (SIP002 + legacy, plugin ss
  belum didukung); subscription (unduh/parse base64 atau polos,
  label grup, perbarui); routing Global (default) / Aturan
  (iklan diblokir via geosite:category-ads-all, geoip:private +
  geoip:id direct; geoip/geosite .dat kini dibundel dari
  libv2ray.aar, itulah sebab ukuran naik dari 11,97 MB) / Langsung;
  ping latensi TCP + urut tercepat; DNS Cloudflare/Google/custom,
  mux, auto-reconnect maks 3x, mulai setelah boot (default mati);
  kelola server (cari, ganti nama, duplikat, edit/bagikan link,
  backup/restore JSON); log filter/bagikan/ekspor.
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

## Fitur

- Impor link `vless://`, `vmess://`, `trojan://`, `ss://` (tempel,
  boleh banyak baris), daftar server lokal dengan cari, ping
  latensi TCP, urut tercepat, ganti nama, duplikat, edit/bagikan
  link, backup/restore JSON.
- Edit profil per server (port, bug host SNI + Host header
  terpisah, transport, keamanan, dll) dan tambah profil manual
  tanpa link; edit server subscription melepasnya jadi manual
  bertanda "Edit manual".
- Subscription: tambah URL, unduh, server masuk berlabel grup,
  perbarui kapan saja; gagal unduh tidak menghapus data lama.
- Connect/disconnect lewat Android VpnService; TUN fd diserahkan
  langsung ke Xray core (inbound `tun`), tanpa tun2socks terpisah.
  Beranda menampilkan durasi, grafik trafik realtime, kecepatan
  dan total sesi (TrafficStats UID aplikasi).
- Routing Global / Aturan (geo) / Langsung, DNS pilihan, mux,
  auto-reconnect, mulai setelah boot, per-app VPN.
- Tes Ping di Beranda (5 tembakan latensi TCP langsung ke server
  terpilih + lewat tunnel ke 1.1.1.1:443 via SOCKS lokal saat
  tersambung; rata-rata/min/maks/jitter, bisa dibatalkan) dan
  ping rata-rata 3 tembakan di tab Server dengan progres + batal.
  Bukan ICMP, hanya TCP connect tanpa unduh data.
- QR link profil per server (Menu > Tampilkan QR) untuk dipindai
  HP lain, tanpa izin kamera; berisi kredensial, jadi ada
  peringatan + cadangan Salin/Bagikan link.
- Cek IP publik, log koneksi filter/salin/bagikan/ekspor, log crash
  framework-only ke Download/Lorong-crash.log + shortcut
  tekan-lama "Log crash" + tombol Log crash di tab Log.
- Tema terang/gelap, bahasa Indonesia.

## Batasan jujur

- **arm64-v8a saja** (Galaxy A56 aman). ABI lain tidak disertakan.
- UDP (termasuk Minecraft Bedrock) **belum dijanjikan tembus**;
  belum teruji di perangkat.
- Belum ada: QR scan kamera (QR hanya ditampilkan, bukan
  dipindai), SSH/OpenVPN/payload injection, speed test, IPv6.
  Plugin Shadowsocks belum didukung.
- Always-on VPN (VPN selalu aktif dari pengaturan sistem) belum
  didukung: `SUPPORTS_ALWAYS_ON=false`. Alasannya, service saat
  ini hanya start dari config yang dikirim UI/boot-start;
  start dari sistem untuk Always-on belum teruji di One UI, dan
  kegagalan start pada mode itu bisa memblokir semua trafik.
  Auto-reconnect + mulai setelah boot adalah pengganti sementara;
  Always-on butuh versi tersendiri yang dites di perangkat.
- Config server tersimpan lokal tanpa enkripsi (SharedPreferences);
  file backup JSON berisi kredensial server, simpan baik-baik.
- Angka trafik adalah trafik UID aplikasi Lorong (termasuk koneksi
  core ke server), bukan volume tunnel murni.

## Ukuran APK

v1.0.2 berukuran ±11,4 MiB. Sejak v1.1.0 ukurannya ±18,5 MiB:
kenaikan ±7 MiB itu data geo `geoip.dat` + `geosite.dat`
(terkompresi di APK) untuk routing mode Aturan, bukan padding.
Sisanya didominasi Xray core (`libgojni.so` arm64 terkompresi
±11 MiB); kode aplikasi sendiri hanya puluhan KB. Update tetap
diusahakan sekecil mungkin karena diunduh pakai data seluler.

## Lisensi

Komponen pihak ketiga yang dibundel (AndroidLibXrayLite
LGPL-3.0, Xray-core MPL-2.0, data geo dari AAR) diatribusikan di
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Lisensi kode
Lorong sendiri belum diputuskan pemilik proyek.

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
