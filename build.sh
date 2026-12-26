#!/bin/bash
# Build Lorong manual: aapt2 + javac + d8 + zipalign + apksigner.
# Gradle tidak bisa jalan di VM ini (Java TCP diblokir sandbox);
# proyek Gradle tetap disertakan untuk mesin normal.
set -euo pipefail
cd "$(dirname "$0")"
PROJECT_DIR="$PWD"
VERSION_NAME="1.3.3"
VERSION_CODE=9
# Geo data dari deps/libv2ray.aar untuk routing mode "rule".
# SHA-256 hasil ekstrak wajib cocok, kalau tidak build gagal.
GEOIP_SHA256="ac3e7bb90566c300e97c7f24028636391726958ee0d566410d7db27310517f68"
GEOSITE_SHA256="47af8437698219b249a615e2397a812b7845200a163a24ed866abd6fc264b155"
APP_NAME="Lorong"
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk17}"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
BT="$SDK/build-tools/34.0.0"
[ -x "$HOME/workspace/tools/build-tools-35/d8" ] && BT="$HOME/workspace/tools/build-tools-35"
PLATFORM="$SDK/platforms/android-34/android.jar"
export JAVA_OPTS="${JAVA_OPTS:--Xmx768m}"

echo "== verifikasi checksum dependensi =="
while read -r sha path; do
  [ -z "${sha:-}" ] && continue
  case "$sha" in \#*) continue;; esac
  actual=$(sha256sum "$path" | cut -d' ' -f1)
  if [ "$actual" != "$sha" ]; then echo "Checksum tidak cocok: $path" >&2; exit 1; fi
  echo "OK $path"
done < deps.lock

rm -rf build
mkdir -p build/gen build/classes build/dex build/deps build/res-compiled build/apk

echo "== ekstrak libv2ray.aar (arm64 saja) =="
unzip -q -o deps/libv2ray.aar -d build/deps/libv2ray
# geoip.dat/geosite.dat disertakan (routing mode "rule"); varian
# geoip-only-cn-private.dat tidak dipakai. Verifikasi SHA-256 hasil
# ekstrak terhadap konstanta di atas.
for pair in "geoip.dat $GEOIP_SHA256" "geosite.dat $GEOSITE_SHA256"; do
  set -- $pair
  actual=$(sha256sum "build/deps/libv2ray/assets/$1" | cut -d' ' -f1)
  if [ "$actual" != "$2" ]; then
    echo "GAGAL: SHA-256 $1 tidak cocok ($actual != $2)" >&2; exit 1
  fi
  echo "OK geo $1"
done

echo "== compile resource =="
"$BT/aapt2" compile --dir app/src/main/res -o build/res-compiled/app.zip

echo "== link resource + manifest =="
"$BT/aapt2" link \
  --manifest app/src/main/AndroidManifest.xml \
  -I "$PLATFORM" \
  --java build/gen \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  -o build/apk/base.apk \
  build/res-compiled/app.zip

echo "== javac =="
find app/src/main/java build/gen -name "*.java" > build/sources.txt
javac -source 17 -target 17 -encoding UTF-8 \
  -classpath "$PLATFORM:build/deps/libv2ray/classes.jar" \
  -d build/classes @build/sources.txt

echo "== d8 =="
"$BT/d8" --release --min-api 26 \
  --lib "$PLATFORM" \
  --output build/dex \
  $(find build/classes -name "*.class") \
  build/deps/libv2ray/classes.jar

echo "== rakit APK =="
cd build/apk
unzip -q -o base.apk -d staging
cp ../dex/classes*.dex staging/
mkdir -p staging/lib/arm64-v8a staging/assets
cp ../deps/libv2ray/jni/arm64-v8a/libgojni.so staging/lib/arm64-v8a/
# Geo data terkompresi Deflate biasa (pass zip -9 di bawah); service
# mengekstraknya ke files/xray/ hanya saat routing mode "rule".
cp ../deps/libv2ray/assets/geoip.dat ../deps/libv2ray/assets/geosite.dat staging/assets/
cd staging
# resources.arsc WAJIB Stored (tanpa kompresi): terkompresi ditolak
# Android di targetSdk 34 (INSTALL_PARSE_FAILED_RESOURCES_ARSC_COMPRESSED)
# — ini penyebab Lorong v1.0 gagal install di A56 meski signature/
# zipalign valid.
# lib native BOLEH terkompresi: manifest extractNativeLibs="true",
# Android mengekstrak .so saat install. Dikompres -9 biar APK kecil
# (Nata download update pakai data seluler).
zip -q -0 ../unsigned.apk resources.arsc
zip -q -9 -r ../unsigned.apk . -x "resources.arsc"
cd "$PROJECT_DIR"

echo "== zipalign + sign =="
"$BT/zipalign" -f -p 4 build/apk/unsigned.apk build/apk/aligned.apk

KEYSTORE="$PROJECT_DIR/lorong-release.keystore"
PASS_FILE="$PROJECT_DIR/.keystore-password"
if [ ! -f "$KEYSTORE" ]; then
  echo "== buat keystore baru =="
  umask 077
  # apksigner membaca satu baris per password (ks-pass lalu key-pass)
  PW=$(head -c 24 /dev/urandom | base64)
  printf '%s\n%s\n' "$PW" "$PW" > "$PASS_FILE"
  unset PW
  chmod 600 "$PASS_FILE"
  keytool -genkeypair -keystore "$KEYSTORE" -alias lorong \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Lorong, O=Lorong, C=ID" \
    -storepass:file "$PASS_FILE" -keypass:file "$PASS_FILE" >/dev/null 2>&1
  chmod 600 "$KEYSTORE"
fi
OUT="$PROJECT_DIR/${APP_NAME}-v${VERSION_NAME}.apk"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias lorong \
  --ks-pass "file:$PASS_FILE" --key-pass "file:$PASS_FILE" \
  --out "$OUT" build/apk/aligned.apk

echo "== verifikasi =="
"$BT/apksigner" verify --verbose "$OUT" | sed -n "1,8p"
"$BT/zipalign" -c -p 4 "$OUT" && echo "zipalign OK"
# Cek wajib-Stored: hanya resources.arsc yang harus compress_type 0,
# kalau tidak build GAGAL di sini, bukan gagal install di HP.
# .so boleh terkompresi selama extractNativeLibs="true" di manifest.
grep -q 'extractNativeLibs="true"' app/src/main/AndroidManifest.xml || {
  echo "GAGAL: .so terkompresi tapi extractNativeLibs bukan true" >&2; exit 1; }
python3 - "$OUT" <<'PYEOF'
import os, sys, zipfile
z = zipfile.ZipFile(sys.argv[1])
bad = [i.filename for i in z.infolist()
       if i.filename == "resources.arsc"
       and i.compress_type != zipfile.ZIP_STORED]
if bad:
    print("GAGAL: resources.arsc wajib Stored tapi terkompresi", file=sys.stderr)
    sys.exit(1)
for i in z.infolist():
    if i.filename.endswith(".so"):
        method = "Stored" if i.compress_type == zipfile.ZIP_STORED else "Deflate"
        print(f"lib native {i.filename}: {method} {i.file_size} -> {i.compress_size} byte")
print("Stored OK: resources.arsc tanpa kompresi")

# Laporan ukuran per komponen (ukuran terkompresi di dalam APK).
infos = {i.filename: i for i in z.infolist()}
def comp(name):
    return infos[name].compress_size if name in infos else None
dex_total = sum(i.compress_size for i in z.infolist()
                if i.filename.startswith("classes") and i.filename.endswith(".dex"))
print("== ukuran komponen (terkompresi di APK) ==")
for label, size in [
        ("lib/arm64-v8a/libgojni.so", comp("lib/arm64-v8a/libgojni.so")),
        ("assets/geoip.dat", comp("assets/geoip.dat")),
        ("assets/geosite.dat", comp("assets/geosite.dat")),
        ("classes.dex (total)", dex_total)]:
    if size is None:
        print(f"GAGAL: {label} tidak ada di APK", file=sys.stderr)
        sys.exit(1)
    print(f"{label}: {size} byte ({size / 1048576:.2f} MiB)")
total = os.path.getsize(sys.argv[1])
print(f"total APK: {total} byte ({total / 1048576:.2f} MiB)")
PYEOF
"$BT/aapt2" dump badging "$OUT" | sed -n "1,12p"
ls -la "$OUT"
sha256sum "$OUT"
echo "SELESAI: $OUT"
