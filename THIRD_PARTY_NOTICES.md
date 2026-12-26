# Atribusi pihak ketiga — Lorong

Lorong membundel komponen pihak ketiga berikut. File ini adalah
atribusi dan ringkasan lisensi; teks lisensi resmi masing-masing
proyek yang berlaku.

## AndroidLibXrayLite (libv2ray.aar)

- Proyek: 2dust/AndroidLibXrayLite
  <https://github.com/2dust/AndroidLibXrayLite>
- Versi yang dipakai: rilis v26.12.11, terpin SHA-256 di
  `deps.lock` (`deps/libv2ray.aar` tidak ikut di repo, diambil dari
  rilis resmi).
- Lisensi: **GNU Lesser General Public License v3.0 (LGPL-3.0)**.
  Teks lisensi: <https://www.gnu.org/licenses/lgpl-3.0.html>
- Pemakaian di Lorong: library dipakai apa adanya tanpa modifikasi
  sebagai mesin tunnel (kelas `libv2ray.*` + `libgojni.so` arm64).
  Source library tersedia di repo upstream di atas.

## Xray-core

- Proyek: XTLS/Xray-core <https://github.com/XTLS/Xray-core>
- Lisensi: **Mozilla Public License 2.0 (MPL-2.0)**.
  Teks lisensi: <https://www.mozilla.org/MPL/2.0/>
- Pemakaian di Lorong: Xray-core adalah mesin di dalam
  AndroidLibXrayLite di atas (protokol VLESS/VMess/Trojan/
  Shadowsocks dijalankan core ini, bukan ditulis ulang di Lorong).
  Source tersedia di repo upstream di atas.

## Data geo (geoip.dat / geosite.dat)

- File `geoip.dat` dan `geosite.dat` untuk routing mode Aturan
  diambil apa adanya dari dalam `libv2ray.aar` AndroidLibXrayLite
  v26.12.11 (SHA-256 hasil ekstrak diverifikasi `build.sh`).
- AAR tersebut tidak menyertakan dokumen asal-usul/lisensi data
  geo secara terpisah, jadi Lorong tidak mengklaim sumber data
  tertentu di sini. Bila upstream mendokumentasikan sumbernya,
  atribusi ini akan dilengkapi. Ini dicatat sebagai pekerjaan
  terbuka, bukan disembunyikan.

## Yang TIDAK dibundel

- Encoder QR (`QrCode.java`) ditulis sendiri untuk Lorong, tanpa
  library QR pihak ketiga. Decoder QR independen (ZXing) hanya
  dipakai saat pengujian di komputer dan tidak masuk APK.
- Tidak ada SDK iklan, analitik, atau telemetri di Lorong.

## Lisensi kode Lorong sendiri

Belum diputuskan. Kode aplikasi Lorong (di luar komponen pihak
ketiga di atas) saat ini belum diberi lisensi terbuka; keputusan
lisensinya ada di pemilik proyek (Nata). File ini tidak memilihkan
lisensi untuk kode Lorong.
