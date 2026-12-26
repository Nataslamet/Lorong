# Lorong v1.3.3 — changelog + checklist tes A56

- Selesai build: 2026-12-25 21:48 WIB
- APK: `Lorong-v1.3.3.apk`, 19.372.327 byte (±18,47 MiB,
  sama persis dengan v1.3.2)
- SHA-256: `0cd8d588d443dced48aec88c24270cb7c7c31c00d7cfc8e2d4c5f13d1b068839`
- Package `com.lorong.vpn`, versionName 1.3.3, versionCode 9,
  minSdk 26, targetSdk 34, arm64-v8a saja, keystore sama
- Belum di-push/release GitHub: tes A56 dulu

## Masalah (laporan Nata, A56, 25 Des 21:42 WIB)

Di halaman Log, pindah ke Pengaturan/menu lain kadang menunggu
2-5 detik (kambuh 1-2x, jarang; setelah ganti-ganti menu sembuh).

Akar di kode: halaman Log merender SELURUH log (LogBus maks
400 baris/60.000 char) dalam satu TextView `textIsSelectable`
di ScrollView, dan `showPage()` membongkar + membangun ulang
halaman tujuan sinkron di UI thread tiap pindah menu. Mengukur/
me-layout teks sebesar itu (apalagi selectable, cache dingin)
adalah jedanya. Penyumbang kedua: `LogBus.persist()` membangun
ulang string sampai 60k char + edit SharedPreferences di thread
pemanggil (sering UI) untuk setiap baris log.

## Perubahan

1. **Tampilan log dibatasi 150 baris terakhir** (`LogDisplay.java`,
   murni + dites JVM). Bila dipotong, UI menampilkan keterangan
   "Menampilkan 150 baris terakhir dari N baris. Salin/Bagikan/
   Ekspor tetap seluruh log hasil filter." Filter tetap bekerja
   atas seluruh log; hasil filter yang ditampilkan juga dibatasi;
   Salin/Bagikan/Ekspor tetap teks penuh hasil filter.
2. **Teks log tidak lagi selectable** (tombol Salin sudah ada).
3. **`refreshLogText()` tidak setText ulang** bila teks tampil
   tidak berubah sejak render terakhir, dan tidak lagi membangun
   `LogBus.text()` dua kali per refresh.
4. **Persist log di-debounce 1,5 detik** di thread latar
   (`LogBus.schedulePersist`); format tersimpan tidak berubah.
   `clear()` tetap persist seketika. Trade-off: proses dibunuh
   mendadak bisa kehilangan baris dalam jendela debounce terakhir
   (maks ~1,5 detik); crash log terpisah tidak terpengaruh.
5. Cache halaman SENGAJA tidak dipakai: risiko ghosting/stale
   view (pelajaran lama) lebih besar daripada untungnya setelah
   teks tampil dipotong.

## Verifikasi di komputer (lolos)

- Tes JVM: **174/174 cek** (165 lama + 9 LogDisplay baru: batas
  baris, baris terakhir yang tampil, keterangan, teks penuh
  salin/ekspor tidak terpotong, pas-di-batas, hasil filter
  panjang dibatasi, kosong/null aman).
- `verify-apk.sh`: apksigner, badging 1.3.3/9, zipalign,
  `resources.arsc` Stored — semua lulus. Izin tidak berubah.

## Checklist tes A56 (khusus lag)

- [ ] Install menimpa, profil/subscription/log lama tetap ada.
- [ ] Isi log panjang dulu: connect/disconnect + Tes Ping +
      Ping semua beberapa kali sampai log ratusan baris.
- [ ] Buka Log: tampil maks 150 baris terakhir + keterangan
      potong (bila log >150 baris); Salin lalu tempel di tempat
      lain — isinya tetap seluruh log.
- [ ] Dari Log pindah ke Pengaturan, Beranda, Server, balik ke
      Log, ulangi beberapa kali: catat jeda terlama (target:
      tidak ada lagi tunggu 2-5 detik).
- [ ] Filter kata di log tetap bekerja; Bersihkan log tetap
      kosong setelah aplikasi dibuka ulang.
- [ ] Connect: IP publik berubah; disconnect bersih.

## Batasan jujur

Lag hanya terbukti hilang di Galaxy A56 Nata; di komputer yang
terbukti hanya batas render + tes logika. Bila jeda masih muncul,
catat menu tujuan + panjang log saat kejadian sebelum perbaikan
berikutnya.
