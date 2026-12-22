# BUILD RESULT — Lorong v1.0.2

- Selesai: 2026-12-21 11:50:20 WIB (build bersih terakhir)
- APK: Lorong-v1.0.2.apk, 11.969.494 byte (±11,4 MiB) — turun dari
  34.943.958 byte di v1.0.1 karena libgojni.so dikompres (di bawah)
- SHA-256: a1c546188e463060b7f72b84a33128464417be4f7d1f6a9d075fd1de851ef898
- Package com.lorong.vpn, versionName 1.0.2, versionCode 3
- minSdk 26, targetSdk 34, arm64-v8a saja
- Mesin: libv2ray.aar resmi 2dust/AndroidLibXrayLite v26.12.11
  (SHA-256 terpin di deps.lock, terverifikasi saat build)
- Keystore sama dengan v1.0/v1.0.1 (lorong-release.keystore,
  password di file chmod 600); sertifikat signer identik
  (SHA-256 077d2f32…c01, cocok dengan v1.0.1) sehingga install
  menimpa dan data server tetap ada

## Kenapa v1.0.1 gagal connect (root cause, dari log A56 Nata)

v1.0.1 terinstall OK, server VMess terimpor+terpilih, izin VPN OK,
interface TUN jadi, core jalan — lalu:
`failed to build outbound handler for protocol vmess >
common/uuid: invalid UUID: ` (kosong).

Penyebab: LinkParser membangun outbound flat
`settings{address,port,users:[{id:uuid}]}`. Format Xray yang benar
`settings{vnext:[{address,port,users:[...]}]}`. Tanpa vnext core
membaca user kosong. UUID hasil parse sebenarnya ada (impor lolos);
tes JVM v1.0 hanya mengecek field JSON, tidak pernah memberi config
lengkap ke struktur yang core baca — blind spot-nya itu.

Fix v1.0.2:
- parseVmess + parseVless: settings.vnext[0] (user vmess
  alterId/security, user vless encryption/flow tetap).
- Migrasi: Store.list() parse ulang tiap server dari link aslinya
  dan memakai outboundJson baru bila parse sukses, id+nama lama
  dipertahankan, hasil migrasi disimpan balik; link rusak dibiarkan
  apa adanya (server tidak hilang). Server "nnata" Nata tidak perlu
  impor ulang.
- Tes regresi JVM baru di tests/jvm/ (UUID dummy, bukan punya Nata):
  config lengkap XrayConfig.build dari link vmess+vless contoh,
  assert settings.vnext[0].users[0].id == UUID dummy, settings tidak
  flat, alterId/security, encryption/flow, dan migrasi outbound flat
  lama (id/nama utuh, server rusak tetap ada, tersimpan ke prefs).
  Hasil: 24/24 cek lolos.

## APK dikecilkan (permintaan Nata, data seluler)

libgojni.so 34.880.464 byte sebelumnya Stored tanpa kompresi.
Manifest extractNativeLibs="true" -> Android mengekstrak .so saat
install, jadi .so boleh Deflate di APK. build.sh sekarang meng-zip
-9 semua kecuali resources.arsc (tetap zip -0 Stored, wajib).
libgojni.so: 34.880.464 -> 11.922.488 byte (Defl:X, 66%).
Cek otomatis build.sh disesuaikan: yang wajib Stored hanya
resources.arsc; .so terkompresi diterima selama extractNativeLibs
true (build gagal bila manifest berubah). Catatan pelajaran di
skill android_apk_build diperbaiki sejalan.

## Verifikasi di VM (lolos)

- Tes JVM vnext+migrasi: 24/24 (di atas)
- apksigner verify: v2 + v3 true, 1 signer, sertifikat sama v1.0.1
- zipalign -c -p 4: OK
- unzip -lv: resources.arsc Stored 1.424 byte 0%;
  lib/arm64-v8a/libgojni.so Defl:X 11.922.488 byte (66%)
- Cek Stored otomatis build.sh: lolos
- aapt2 dump badging: com.lorong.vpn 1.0.2/3, izin sama
  (tanpa REQUEST_INSTALL_PACKAGES)

## Belum teruji (butuh Galaxy A56 Nata)

- Install v1.0.2 menimpa v1.0.1 (APK .so terkompresi terinstall OK)
- Server lama tetap ada tanpa impor ulang, Sambungkan lolos
  (tidak ada lagi invalid UUID)
- IP publik berubah lewat tunnel
- UDP / Minecraft Bedrock (tidak dijanjikan)

## Riwayat

- v1.0.1 selesai 2026-12-21 11:34:11 WIB, 34.943.958 byte,
  terinstall di A56, connect gagal invalid UUID (di atas).
- v1.0 selesai 2026-12-21 11:25:52 WIB, 34.943.958 byte,
  gagal install (resources.arsc terkompresi).
