# BUILD RESULT — Lorong v1.3.2

- Selesai: 2026-12-22 20:26 WIB (mulai 20:19 WIB)
- APK: Lorong-v1.3.2.apk, 19.372.327 byte (±18,47 MiB, +4.096
  byte dari v1.3.1)
- SHA-256: 7ee4d345bed42a98e68cfac76d9088d01ea0f599aa23f495ff933aac22096d2a
- Package com.lorong.vpn, versionName 1.3.2, versionCode 8
- minSdk 26, targetSdk 34, arm64-v8a saja
- Keystore sama (fingerprint sertifikat sama dengan v1.3.1);
  install menimpa, data server utuh.
- Belum di-push/release GitHub: tes A56 dulu.
- Detail + checklist tes: CHANGELOG-v1.3.2.md

## Perubahan v1.3.2 (QR profil + keamanan exported + atribusi)

1. QR link profil (Menu server > Tampilkan QR): encoder QrCode
   tulisan sendiri, mode byte level M versi 1-40, tanpa library
   dan tanpa izin kamera; peringatan kredensial + Salin/Bagikan
   link cadangan. Diverifikasi decoder ZXing di komputer (tidak
   masuk APK): batas kapasitas semua versi + 298/300 link
   realistis acak ter-decode sintetis.
2. CrashLogActivity exported=false; shortcut tekan-lama lewat
   MainActivity extra open_crash_log (redirect sebelum UI
   dibangun) + tombol Log crash di tab Log.
3. BootReceiver menolak intent bukan BOOT_COMPLETED.
4. THIRD_PARTY_NOTICES.md (AndroidLibXrayLite LGPL-3.0,
   Xray-core MPL-2.0, data geo dari AAR) + README diperbarui
   (4 protokol, ukuran 11,4->18,5 MiB = data geo, batasan).
5. Always-on VPN sengaja tidak diaktifkan: service belum
   terbukti sanggup start dari sistem di One UI, kegagalan bisa
   memblokir trafik; butuh versi + tes tersendiri.
6. Tidak dikerjakan: enkripsi config, lisensi kode sendiri
   (keputusan Nata), push/rilis GitHub.

Verifikasi VM: tes JVM 165/165, apksigner v2+v3, zipalign OK,
resources.arsc Stored, manifest exported sesuai rencana, izin
tidak berubah. Belum teruji: semua di atas di Galaxy A56
(checklist di CHANGELOG-v1.3.2.md).

## BUILD RESULT — Lorong v1.3.1 (sebelumnya)


- Selesai: 2026-12-22 14:52 WIB
- APK: Lorong-v1.3.1.apk, 19.368.231 byte (±18,5 MiB)
- SHA-256: bc030de786f9f82e41b08e2e68c8906337d9ee8604fe6ab8015e457ac65c8837
- Package com.lorong.vpn, versionName 1.3.1, versionCode 7
- minSdk 26, targetSdk 34, arm64-v8a saja
- Keystore sama; install menimpa, data server utuh.
- Belum di-push/release GitHub: tes A56 dulu.

## Perubahan v1.3.1 (Tes Ping menonjol)

Permintaan Nata: "buatin test ping juga lah anjir, masa check ip
doang". Ping lama (v1.1.0, sekali tembak, tersembunyi di tab
Server) ditingkatkan jadi fitur utama; logika connect/edit
profil/migrasi data lama tidak berubah, tanpa library baru.

1. Beranda: kartu kaca "Tes Ping" (ikon denyut outline baru)
   sejajar kartu Status & IP publik. Ketuk Tes Ping = 5 tembakan
   per jalur, jeda 250 ms, timeout 3 detik per tembakan, hasil
   per tembakan tampil berjalan + animasi titik di tombol,
   tombol Tes Ping nonaktif selama tes + tombol Batal muncul
   (tembakan yang sedang connect selesai dulu maks 3 detik,
   tembakan berikutnya berhenti, hasil masuk tetap tampil).
   Belum ada server terpilih = pesan jujur, bukan crash.
   - "Ping langsung": TCP connect ke alamat:port server
     terpilih tanpa tunnel (aplikasi sendiri dikecualikan dari
     VPN, jadi benar-benar langsung). Ringkasan rata-rata/min/
     maks/jitter + x/5 berhasil; rata-rata disimpan ke pingMs
     server (pill kartu Beranda + tab Server). Semua gagal tes
     penuh = pingMs -2, rata-rata tidak pernah ditampilkan 0;
     dibatalkan tanpa sampel valid tidak menimpa pingMs lama.
   - "Lewat tunnel": hanya saat tersambung, 5 tembakan TCP
     connect ke 1.1.1.1:443 lewat SOCKS lokal 127.0.0.1:10808,
     handshake SOCKS5 tulisan sendiri (Socks5Ping, tanpa
     library). Tidak tersambung = label "Lewat tunnel:
     sambungkan dulu", bukan angka palsu; hasil lama dibersihkan
     saat tunnel putus. UI menyebut ini latensi TCP, bukan ICMP,
     dan hanya TCP connect tanpa unduh data (hemat kuota).
2. Tab Server: ping semua + ping satu server (menu) kini
   rata-rata 3 tembakan per server (pool 4 thread yang ada,
   jeda 250 ms). Ping semua menampilkan progres selesai/total
   (teks progres + tombol berubah jadi "Batal (x/y)"); batal
   menghentikan tembakan/server berikutnya, hasil yang sudah
   masuk tetap disimpan, tombol pulih jadi "Ping semua".
   Pill warna hijau<150/kuning150-400/merah>400/gagal dan urut
   tercepat tetap.
3. Statistik murni tanpa Android di PingStats.java (rata-rata/
   min/maks/jitter antar sampel valid berurutan, sampel gagal
   dilewati bukan 0, format ringkasan + rincian per tembakan,
   label jalur). Semua jaringan di thread latar; hasil yang
   datang setelah ganti tab tidak menyentuh view mati (teks
   hasil disimpan di field, view di-null-kan saat ganti halaman).
4. Penyesuaian config supaya label jujur: routing mode
   "Langsung" kini rule pertama inboundTag socks -> proxy
   (Tes Ping lewat tunnel + Cek IP tetap lewat server walau
   trafik lain direct; mode Global/Aturan tidak berubah), dan
   sniffing dimatikan di inbound SOCKS lokal saja (TUN tetap)
   supaya CONNECT tanpa payload tidak menunggu timeout sniff
   TLS yang menggelembungkan angka lewat tunnel.

## Verifikasi di VM (lolos)

- Tes JVM diperluas: 154/154 cek (121 lama + 33 baru: statistik
  ping 5/5 + gagal di tengah + semua gagal tanpa rata-rata 0 +
  satu valid + kosong/null, format + rincian per tembakan,
  label jalur langsung/tunnel/sambungkan dulu, handshake SOCKS5
  in-memory byte persis + REP ditolak + no-auth ditolak +
  balasan terpotong + ATYP domain/IPv6, rule routing direct
  socks->proxy, inbound socks tanpa sniffing + TUN tetap).
  Catatan: handshake dites in-memory karena TCP Java di VM ini
  dicegat sandbox (connect localhost dijawab pihak lain,
  accept() tidak pernah jalan) — socket asli melawan Xray core
  belum teruji, butuh A56.
- apksigner v2+v3, zipalign OK, resources.arsc Stored, .so
  Deflate (extractNativeLibs=true), cek geo SHA lolos, badging
  1.3.1/7, izin sama seperti sebelumnya.
- Audit dex: 150 kelas terdefinisi, 0 kelas non-framework hilang.
- Ukuran: core 11,37 MiB + geo 6,98 MiB + dex 0,09 MiB =
  18,47 MiB (19.368.231 byte, naik ±8 KB dari v1.3.0).

## Belum teruji (butuh Galaxy A56 Nata)

Tes Ping Beranda saat putus (langsung jalan, lewat tunnel =
sambungkan dulu), saat tersambung (dua jalur tampil angka;
handshake SOCKS5 melawan Xray core asli), batal di tengah tes,
ping semua + progres x/y + batal, ping satu server rata-rata 3,
server mati tampil gagal bukan 0, routing Langsung + Tes Ping
lewat tunnel tetap lewat server, plus sisa checklist
v1.1.0/v1.2.0/v1.3.0 yang belum terkonfirmasi di perangkat.

---

## BUILD RESULT — Lorong v1.3.0 (sebelumnya)

- Selesai: 2026-12-22 13:52 WIB
- APK: Lorong-v1.3.0.apk, 19.360.039 byte (±18,5 MiB)
- SHA-256: 208e4754e7fc9fa394da22a716552da32255c12c8ebb83d3fdd0dfed8a86b320
- Package com.lorong.vpn, versionName 1.3.0, versionCode 6
- minSdk 26, targetSdk 34, arm64-v8a saja
- Keystore sama; install menimpa, data server utuh.
- Belum di-push/release GitHub: tes A56 dulu.

## Perubahan v1.3.0

1. Logo nomor 8 pilihan Nata (lorong origami biru berlipat, flat,
   bukan liquid glass) digambar ulang vektor:
   drawable/ic_launcher_foreground.xml + background adaptive icon,
   drawable/ic_launcher_legacy.xml, PNG legacy mipmap-mdpi..xxxhdpi
   (ic_launcher + ic_launcher_round), logo final assets/logo.png
   (512px) + assets/logo.svg untuk README.
2. Edit profil (Menu > Edit profil) + Tambah profil manual:
   LinkParser.Profile (fromServer/validate/toLink) +
   createManual/applyEdit. Formulir kaca 3 bagian (Dasar / Bug &
   TLS / Lanjutan), Port sejajar alamat dengan keyboard angka,
   Bug host (SNI) dan Bug host (Host header) dua field terpisah
   menonjol di bagian Bug & TLS, field tampil/sembunyi mengikuti
   protokol/transport/keamanan (chip pilihan). Validasi per field
   dengan pesan jelas, dialog tetap terbuka saat gagal, tidak ada
   simpan setengah. Simpan menyusun link baru lalu mem-parse-nya
   sendiri: outbound = hasil parse link tersimpan. Id + status
   terpilih dipertahankan, ping direset, tanda manualEdited
   (pill "Edit manual", ikut backup/restore). Edit server
   subscription melepasnya jadi manual (group/subId dikosongkan,
   peringatan di formulir sebelum simpan) supaya update
   subscription tidak menimpa hasil edit. Bug kosong = alamat
   server ditulis eksplisit (serverName/Host/authority), tidak
   ada field kosong; dibaca balik ke formulir tampil kosong lagi.
   grpc bug Host masuk authority (baru di streamSettings).
3. Tema gelap jauh lebih gelap (masukan Nata dari v1.2.0 di HP:
   "dark modenya ga dark bgt, kurang dark"): latar gradien
   mendekati hitam (3,8,8 -> 1,3,4), alpha blob gelap 125..65 ->
   40..18, isi kartu kaca gelap nyaris hitam (bukan putih
   translusen), lingkaran connect gelap, palet surface/muted/
   outline lebih gelap; tepi specular + highlight tetap, teks
   tetap terang kontras. Tema terang tidak diubah.

## Verifikasi di VM (lolos)

- Tes JVM diperluas: 121/121 cek (73 lama + 48 baru: edit port 4
  protokol + parse-ulang konsisten, bug SNI tls/reality, bug Host
  ws/grpc-authority/httpupgrade/xhttp, bug kosong = alamat tanpa
  field kosong, validasi port/UUID/alamat/bug-tanpa-TLS, tambah
  manual 4 protokol, edit subscription lepas manual + roundtrip
  manualEdited).
- apksigner v2+v3, zipalign OK, resources.arsc Stored, .so Deflate,
  cek geo SHA lolos, badging 1.3.0/6, ikon adaptive terdaftar,
  izin sama seperti v1.1.0.
- Audit dex: 132 kelas terdefinisi, 0 kelas non-framework hilang.
- Ukuran: core 11,37 MiB + geo 6,98 MiB + dex 0,09 MiB = 18,46 MiB.

## Belum teruji (butuh Galaxy A56 Nata)

Ikon baru di launcher, formulir edit profil (port/bug) + connect
sesudahnya, tambah profil manual, edit server subscription,
dark mode benar-benar gelap + teks terbaca, plus sisa checklist
v1.1.0/v1.2.0 yang belum terkonfirmasi di perangkat.

---

## BUILD RESULT — Lorong v1.2.0 (sebelumnya)

- Selesai: 2026-12-22 10:39 WIB
- APK: Lorong-v1.2.0.apk, 19.338.372 byte (±18,4 MiB)
- SHA-256: 88eda5dcb2fa7b24d7f11ae088bca775c0eb876c3952eb5f385fdb57b6f8bd6b
- Package com.lorong.vpn, versionName 1.2.0, versionCode 5
- minSdk 26, targetSdk 34, arm64-v8a saja
- Keystore sama; install menimpa, data server utuh.
- Belum di-push/release GitHub: tes A56 dulu.

## Perubahan v1.2.0 (Liquid Glass)

Tampilan + animasi + poles UX; logika connect/parser/routing/
subscription/backup/ping/log tidak diubah. Komponen baru Glass.java
(framework murni, tanpa library): BackgroundView gradien mesh hidup
(5 blob radial geser pelan siklus 24 dtk, RenderEffect blur API
31+, berhenti di onPause/detach, hormati animator scale 0),
drawable kaca translusen specular + highlight, 13 ikon outline
Canvas, ConnectView lingkaran kaca (cincin denyut tersambung,
busur berputar menyambung/memutuskan, transisi warna 350ms),
pressFeedback membal, animateIn, haptic.

MainActivity: shell FrameLayout latar kaca + header ikon tema
berputar + bottom nav kapsul melayang indikator meluncur;
transisi halaman satu halaman tampil (lama dibuang seketika)
+ stagger kartu; Beranda status pill + ConnectView 220dp + kartu
server terpilih (bottom sheet ganti cepat) + IP otomatis sekali
per sesi; Server badge protokol/pill ping berwarna/ketuk kartu
pilih/keadaan kosong berikon; Log kosong berikon; Pengaturan
kartu per bagian + switch getaran sentuh (Settings.haptic,
default nyala); dialog berlatar kaca. TrafficGraphView bezier +
area gradien + titik bercahaya.

## Verifikasi di VM (lolos)

- Tes JVM: 73/73 cek tetap lolos.
- apksigner v2+v3, zipalign OK, resources.arsc Stored, .so Deflate.
- Audit dex: 123 kelas terdefinisi, 0 kelas non-framework hilang.
- Badging 1.2.0/5, izin sama seperti v1.1.0.
- Ukuran: core 11,37 MiB + geo 6,98 MiB + dex 0,08 MiB = 18,44 MiB.

## Belum teruji (butuh Galaxy A56 Nata)

Rasa/kontras kaca di perangkat, ghosting transisi tab, toggle
tema bolak-balik, connect Global regresi, grafik gerak, bottom
sheet ganti server, plus semua fitur v1.1.0 yang juga belum
terkonfirmasi di perangkat.

---

## BUILD RESULT — Lorong v1.1.0 (sebelumnya)

- Selesai: 2026-12-22 10:16:45 WIB
- APK: Lorong-v1.1.0.apk, 19.317.892 byte (±18,4 MiB)
- SHA-256: 0ff4b202624cdcf7f8de772ab833b412c31aa4803912d3c365aa08c729793ae2
- Package com.lorong.vpn, versionName 1.1.0, versionCode 4
- minSdk 26, targetSdk 34, arm64-v8a saja
- Anggaran Nata maks 133 MB adalah plafon, bukan target; tidak ada
  padding. Ukuran tumbuh hanya dari geo data nyata (di bawah).
- Keystore sama dengan v1.0.2; install menimpa, data server utuh.
- Belum di-push/release GitHub: tes A56 dulu.

## Ukuran komponen (terkompresi di APK)

- lib/arm64-v8a/libgojni.so (Xray core): 11.922.488 byte (11,37 MiB)
- assets/geosite.dat: 3.842.691 byte (3,66 MiB)
- assets/geoip.dat: 3.477.153 byte (3,32 MiB)
- classes.dex: 61.730 byte (0,06 MiB)
- Total APK: 19.317.892 byte (18,42 MiB), naik dari 11,97 MB v1.0.2
  semata karena geoip+geosite untuk routing mode Aturan.

Geo data diambil dari assets di dalam libv2ray.aar yang sama
(2dust/AndroidLibXrayLite v26.12.11), SHA-256 hasil ekstrak ditanam
di build.sh + deps.lock dan diverifikasi tiap build:
geoip.dat ac3e7bb9…, geosite.dat 47af8437….

Catatan kategori geo terverifikasi dari file-nya langsung (parse
protobuf): geoip punya ID + PRIVATE, geosite punya
CATEGORY-ADS-ALL, tetapi geosite TIDAK punya kategori ID — rule
geosite:id sengaja tidak dipakai karena akan membuat core gagal
start. Domain Indonesia tertangkap rule geoip:id (IPIfNonMatch).

## Fitur baru v1.1.0

1. Beranda: tombol connect besar, status + durasi, grafik trafik
   realtime upload/download + kecepatan + total sesi
   (TrafficStats UID aplikasi, dilabeli apa adanya).
2. Protokol trojan:// dan ss:// (SIP002 + legacy; plugin ss
   ditolak jujur) selain vless/vmess.
3. Subscription: tambah/perbarui/hapus, unduh + parse base64/polos,
   label grup, kegagalan tidak menghapus data lama.
4. Routing Global (default, perilaku v1.0.2) / Aturan
   (geosite:category-ads-all diblokir, geoip:private+geoip:id
   direct) / Langsung. Geo .dat diekstrak ke folder core hanya
   saat mode Aturan.
5. Ping latensi TCP per server + ping semua + urut tercepat.
6. Pengaturan: DNS Cloudflare/Google/custom, mux, auto-reconnect
   (maks 3x, hanya bila core mati setelah pernah tersambung),
   mulai setelah boot (izin baru RECEIVE_BOOT_COMPLETED; hanya
   bila izin VPN sudah pernah diberikan, default mati).
7. Kelola server: cari, ganti nama, duplikat, edit link, bagikan
   link, backup/restore JSON lewat pemilih file sistem.
8. Log: filter, salin/bagikan/ekspor mengikuti filter, bersihkan.

Di luar cakupan: QR scan kamera, SSH/OpenVPN/payload injection,
speed test, IPv6.

## Verifikasi di VM (lolos)

- Tes JVM diperluas: 73/73 cek (vnext lama, trojan, ss 3 varian +
  plugin ditolak, subscription base64/polos, routing 3 mode, mux,
  DNS custom, migrasi server lama + group/subId/pingMs).
- apksigner verify v2+v3, zipalign -c -p 4 OK, resources.arsc
  Stored, .so Deflate (extractNativeLibs=true).
- Audit dex: 106 kelas terdefinisi, 0 kelas non-framework hilang.
- Badging: 1.1.0/4, izin lama + RECEIVE_BOOT_COMPLETED saja.

## Belum teruji (butuh Galaxy A56 Nata)

Semua fitur baru di perangkat: grafik trafik, trojan/ss connect,
subscription server nyata, routing Aturan/Langsung, ping, backup/
restore picker One UI, auto-reconnect, auto-start boot, UDP/
Minecraft Bedrock (tetap tidak dijanjikan).

## Riwayat

- v1.0.2 selesai 2026-12-21 11:50:20 WIB, 11.969.494 byte;
  terkonfirmasi connect di A56 2026-12-22, rilis GitHub Latest.
- v1.0.1 selesai 2026-12-21 11:34:11 WIB, gagal connect invalid UUID.
- v1.0 selesai 2026-12-21 11:25:52 WIB, gagal install
  (resources.arsc terkompresi).
