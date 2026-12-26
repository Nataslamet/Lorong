# Lorong v1.3.2 — changelog + checklist tes A56

- Selesai build: 2026-12-22 20:26 WIB (mulai 20:19 WIB)
- APK: `Lorong-v1.3.2.apk`, 19.372.327 byte (±18,47 MiB,
  naik 4.096 byte dari v1.3.1)
- SHA-256: `7ee4d345bed42a98e68cfac76d9088d01ea0f599aa23f495ff933aac22096d2a`
- Package `com.lorong.vpn`, versionName 1.3.2, versionCode 8,
  minSdk 26, targetSdk 34, arm64-v8a saja
- Keystore sama dengan v1.3.1 (fingerprint sertifikat SHA-256
  `077d2f328913d8429546584eee605e4a4448c7661f6b1897aab992c196de1c01`),
  install menimpa, data server utuh
- Belum di-push/release GitHub: tes A56 dulu

## Perubahan

1. **Fitur baru: QR link profil** (tab Server > Menu server >
   Tampilkan QR). Encoder QR mode byte level M versi 1-40
   tulisan sendiri (`QrCode.java`), tanpa library baru dan tanpa
   izin kamera. Dialog berisi QR hitam-putih + quiet zone,
   peringatan bahwa QR berisi kredensial lengkap, dan tombol
   Salin link / Bagikan link sebagai cadangan.
2. **CrashLogActivity tidak exported lagi.** Aplikasi lain tidak
   bisa membuka layar log crash langsung. Shortcut tekan-lama
   "Log crash" sekarang masuk lewat MainActivity (extra
   `open_crash_log`, diteruskan sebelum UI utama dibangun), dan
   tab Log punya tombol **Log crash**. Catatan jujur: aplikasi
   lain yang sengaja mengirim intent yang sama ke MainActivity
   masih bisa memunculkan layar log (hanya tampil di layar, tidak
   ada data yang dikembalikan ke aplikasi itu).
3. **BootReceiver anti-spoof:** hanya menerima
   `BOOT_COMPLETED` asli (protected broadcast dari sistem);
   intent eksplisit dari aplikasi lain ditolak.
4. **Atribusi pihak ketiga:** `THIRD_PARTY_NOTICES.md` baru
   (AndroidLibXrayLite LGPL-3.0, Xray-core MPL-2.0, catatan data
   geo dari AAR). README diperbarui: 4 protokol, fitur v1.3.1,
   penjelasan ukuran 11,4 -> 18,5 MiB (data geo), batasan jujur.
5. **Always-on VPN sengaja belum diaktifkan**
   (`SUPPORTS_ALWAYS_ON=false` tetap). Service saat ini hanya
   start dari config UI/boot-start; start dari sistem untuk
   Always-on belum teruji di One UI dan kegagalannya bisa
   memblokir semua trafik. Butuh versi tersendiri + tes A56.

## Sengaja tidak dikerjakan di versi ini

- Enkripsi config at-rest (pekerjaan besar terpisah).
- Lisensi kode Lorong sendiri (keputusan Nata, masih pending).
- Push/rilis GitHub (menunggu tes A56 + kata gas dari Nata).

## Verifikasi di komputer (lolos)

- Tes JVM: **165/165 cek** (154 lama + 11 QR baru).
- QR diverifikasi decoder independen (ZXing, hanya di komputer,
  tidak masuk APK): semua batas kapasitas versi 1-40 dan
  298/300 link realistis acak ter-decode sintetis. Dua pola
  sisanya membingungkan decoder uji (bukan data rusak); dialog
  QR menyediakan Salin/Bagikan link sebagai cadangan.
- `apksigner verify` v2+v3 lolos, `zipalign -c` OK,
  `resources.arsc` Stored, sertifikat sama dengan v1.3.1.
- Manifest APK: CrashLogActivity `exported=false`,
  LorongVpnService `exported=false` + BIND_VPN_SERVICE,
  BootReceiver `exported=true` (wajib BOOT_COMPLETED),
  MainActivity `exported=true` (launcher). Izin tidak berubah,
  tidak ada izin baru.

## Checklist tes di Galaxy A56

- [ ] Install menimpa v1.3.1, data server/subscription utuh
- [ ] Connect server biasa, IP publik berubah; disconnect normal
- [ ] Tes Ping Beranda (langsung + lewat tunnel) tetap jalan
- [ ] Tab Server > Menu > Tampilkan QR: QR muncul, pindai pakai
      HP/kamera lain, hasil pindai = link server yang sama
- [ ] QR server dengan link panjang (VMess/Reality) tetap bisa
      dipindai; tombol Salin link + Bagikan link di dialog jalan
- [ ] Tekan lama ikon Lorong > Log crash: layar log terbuka
- [ ] Tab Log > tombol Log crash: layar log terbuka
- [ ] (Opsional) Aplikasi lain tidak bisa membuka log crash
      langsung — tidak ada jalur UI untuk ini, cukup pastikan
      shortcut + tombol di atas jalan
- [ ] Routing Aturan + Global regression singkat

Kalau ada yang gagal: salin log crash (shortcut Log crash >
Salin) atau log koneksi, kirim ke Muse sebelum coba-coba lain.
