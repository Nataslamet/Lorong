# Tes JVM LinkParser + XrayConfig

Regresi bug v1.0.1: outbound VMess/VLESS flat tanpa `settings.vnext`
membuat Xray core gagal `invalid UUID: ` (kosong). Tes ini memakai
kredensial dummy, membangun config lengkap lewat `XrayConfig.build`, dan
assert `settings.vnext[0].users[0].id`, plus migrasi server lama
(outbound flat tersimpan) di `Store.list()`.

Sejak v1.1.0 juga mencakup: parse trojan:// (servers[0], stream ws+tls,
security default tls), ss:// SIP002 base64 url-safe tanpa padding +
userinfo polos (password URL-encoded) + legacy, penolakan
`?plugin=` Shadowsocks, `parseSubscription` base64 utuh (standar
ber-newline dan url-safe) dan teks polos campuran 4 protokol dengan
baris invalid/komentar dilewati, roundtrip group/subId/pingMs dan
`Store.subscriptions()`, serta routing global/direct/rule, mux, dan DNS
custom di `XrayConfig.Options`. Default global harus tetap persis
v1.0.2 (rules kosong, domainStrategy AsIs, DNS 1.1.1.1 + 8.8.8.8).

Butuh org.json jar (mis. dari Maven Central) karena stub android.jar
tidak bisa jalan di JVM; stub android/* di folder ini menggantikan
Base64/Context/SharedPreferences. Ambil jar-nya dengan curl bila belum
ada (jangan commit jar ke repo):

```sh
curl -fsSL -o /tmp/lorong-test/json.jar \
  https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar
```

```sh
SRC=app/src/main/java/com/lorong/vpn
javac -encoding UTF-8 -cp /tmp/lorong-test/json.jar -d /tmp/lorong-test/classes \
  tests/jvm/android/util/Base64.java \
  tests/jvm/android/content/SharedPreferences.java \
  tests/jvm/android/content/Context.java \
  "$SRC/LinkParser.java" "$SRC/XrayConfig.java" \
  "$SRC/PingStats.java" "$SRC/Socks5Ping.java" "$SRC/QrCode.java" "$SRC/LogDisplay.java" \
  tests/jvm/TestMain.java
java -cp /tmp/lorong-test/classes:/tmp/lorong-test/json.jar TestMain
```

Di VM ini JDK ada di `~/workspace/tools/jdk17/bin` (tambahkan ke PATH
bila `javac` tidak ketemu). `-encoding UTF-8` wajib karena source
mengandung karakter bullet di `Server.subtitle()`.

Sejak v1.3.0 juga mencakup edit profil (`LinkParser.Profile`):
ganti port 4 protokol dengan link hasil edit yang parse-ulang
konsisten, Bug host (SNI) masuk tlsSettings/realitySettings
serverName, Bug host (Host header) masuk ws headers.Host / grpc
authority / httpupgrade+xhttp host, bug kosong = alamat server
tanpa field kosong, validasi port/UUID/alamat, tambah profil
manual 4 protokol, dan edit server subscription yang melepasnya
jadi manual bertanda manualEdited. Total 121 cek.

Sejak v1.3.1 juga mencakup Tes Ping: `PingStats` (rata-rata/min/
maks/jitter, sampel gagal di tengah dilewati bukan 0 ms, semua
gagal = tidak ada rata-rata, format ringkasan + rincian per
tembakan, label jalur langsung vs lewat tunnel vs sambungkan
dulu), handshake SOCKS5 `Socks5Ping` in-memory (greeting +
CONNECT 1.1.1.1:443 byte persis, REP ditolak, no-auth ditolak,
balasan terpotong, ATYP domain/IPv6) — socket asli tidak bisa
dites di VM ini karena TCP Java dicegat sandbox — dan rule
routing direct baru (inbound socks -> proxy). Total 154 cek.

Sejak v1.3.2 juga mencakup encoder QR `QrCode` (kapasitas versi
1/10/20/40-M, pola finder, modul gelap, deterministik, penolakan
teks kosong/>2.331 byte). Kebenaran matriks QR diverifikasi
terpisah dengan decoder independen (ZXing, hanya di komputer,
tidak masuk APK): semua batas kapasitas versi dan 298/300 link
realistis acak ter-decode sintetis. Total 165 cek.

Sejak v1.3.3 juga mencakup `LogDisplay` (tampilan log dibatasi
150 baris terakhir, keterangan potong, teks penuh salin/ekspor
tidak terpotong, hasil filter panjang dibatasi). Total 174 cek.
