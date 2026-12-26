# AGENTS.md — Lorong

Baca juga `~/AGENTS.md` dan skill `coding-workflow-nata` +
`android_apk_build` sebelum mengubah proyek ini.

## Tujuan

VPN tunnel Android VLESS/VMess/Trojan/Shadowsocks berbasis Xray core
resmi (`libv2ray.aar`, terpin SHA-256 di `deps.lock`), dengan
subscription, routing, edit profil (port + bug host), Tes Ping, QR
link profil.

- Package: `com.lorong.vpn`, arm64-v8a saja, minSdk 26, targetSdk 34.
- Versi terakhir diketahui: **v1.3.3** (versionCode 9, selesai
  2026-12-25 21:48 WIB, terkonfirmasi oke di Galaxy A56 Nata
  2026-12-26, push + release GitHub atas izin eksplisitnya).
  Cek changelog terbaru (`CHANGELOG-v*.md`) sebelum mengutip status.
- Build: `./build.sh` (manual; Gradle tidak jalan di VM ini).
  Tes JVM di `tests/` bila ada.
- Verifikasi APK: `~/workspace/tools/verify-apk.sh Lorong-v<versi>.apk`.

## Batas keras

- **Tanpa janji UDP/Bedrock.** Jangan mengklaim UDP, Minecraft
  Bedrock, atau game tertentu pasti jalan lewat tunnel.
- Validasi config Xray utuh terhadap skema upstream, termasuk wrapper
  bersarang (`settings.vnext[0]` untuk VLESS/VMess). Config tanpa
  wrapper pernah membuat UUID terbaca kosong dan gagal connect.
  Perbaikan format config harus memigrasi entri tersimpan dengan
  parse ulang link asli.
- QR/link profil berisi kredensial lengkap: selalu beri peringatan,
  sediakan Salin/Bagikan sebagai cadangan. Kredensial tidak pernah
  masuk chat/log/changelog/memori.
- `CrashLogActivity` tidak `exported`.
- `resources.arsc` wajib Stored (pelajaran gagal install v1.0).
  Jangan menyalahkan ketukan/keamanan Nata sebelum artefak dicek.
- Bukti connect adalah IP publik berubah di A56, bukan tes komputer.
- **Jangan render log/teks raksasa utuh di UI.** Halaman Log pernah
  menampilkan 400 baris/60k char dalam satu TextView selectable;
  pindah menu dari Log menunggu 2-5 detik di A56 (laporan Nata
  25 Des 2026). Tampilan dibatasi 150 baris terakhir (`LogDisplay`),
  teks log tidak selectable, refresh tidak setText ulang bila sama,
  persist `LogBus` di-debounce di latar. Salin/ekspor tetap penuh.
- Keystore sama untuk semua versi; password tidak pernah
  ditampilkan/dicatat. Jaga ukuran APK sekecil mungkin.
- Jangan push/release GitHub tanpa izin eksplisit Nata untuk Lorong.

## Checklist tes Galaxy A56 (tiap versi)

- [ ] Install menimpa, profil/subscription lama tetap.
- [ ] Connect: IP publik berubah; disconnect bersih.
- [ ] Tes Ping jalan (langsung dan via tunnel bila terhubung).
- [ ] Edit profil/port/bug host tersimpan benar.
- [ ] Fitur baru versi ini sesuai changelog.
- [ ] Bila gagal/crash: kirim log sebelum perbaikan berikutnya.
