# Tes JVM LinkParser + XrayConfig

Regresi bug v1.0.1: outbound VMess/VLESS flat tanpa `settings.vnext`
membuat Xray core gagal `invalid UUID: ` (kosong). Tes ini memakai
UUID dummy, membangun config lengkap lewat `XrayConfig.build`, dan
assert `settings.vnext[0].users[0].id`, plus migrasi server lama
(outbound flat tersimpan) di `Store.list()`.

Butuh org.json jar (mis. dari Maven Central) karena stub android.jar
tidak bisa jalan di JVM; stub android/* di folder ini menggantikan
Base64/Context/SharedPreferences.

```sh
SRC=app/src/main/java/com/lorong/vpn
javac -cp json.jar -d /tmp/lorong-test/classes \
  tests/jvm/android/util/Base64.java \
  tests/jvm/android/content/SharedPreferences.java \
  tests/jvm/android/content/Context.java \
  "$SRC/LinkParser.java" "$SRC/XrayConfig.java" \
  tests/jvm/TestMain.java
java -cp /tmp/lorong-test/classes:json.jar TestMain
```
