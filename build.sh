#!/bin/sh
# Offline Android build: aapt2 -> javac -> d8 -> zipalign -> apksigner.
set -eu
cd "$(dirname "$0")"

SDK=${SDK:-/root/tools/sdk}
ANDROID_JAR=${ANDROID_JAR:-$SDK/platform/android.jar}
BUILD_TOOLS=${BUILD_TOOLS:-$SDK/build-tools}
AAPT2=${AAPT2:-aapt2}
ZIPALIGN=${ZIPALIGN:-zipalign}
JAVA_HOME=${JAVA_HOME:-$SDK/jdk-17.0.13+11}
export JAVA_HOME PATH="$JAVA_HOME/bin:$PATH"
OUT=build
APK="$OUT/JM下载独立版.apk"

rm -rf "$OUT/gen" "$OUT/classes" "$OUT/dex"
rm -f "$APK" "$APK.idsig"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo '[1/5] Compile and link resources'
"$AAPT2" compile --dir res -o "$OUT/res.zip"
"$AAPT2" link -o "$OUT/base.apk" -I "$ANDROID_JAR" --manifest AndroidManifest.xml \
    --java "$OUT/gen" "$OUT/res.zip"

echo '[2/5] Compile Java'
javac -encoding UTF-8 -source 11 -target 11 -Xlint:-options \
    -classpath "$ANDROID_JAR" -d "$OUT/classes" \
    "$OUT/gen/com/dsh/jmdown/standalone/R.java" src/com/dsh/jmdown/standalone/*.java

echo '[3/5] Build DEX'
jar cf "$OUT/classes.jar" -C "$OUT/classes" .
"$BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --min-api 24 --output "$OUT/dex" "$OUT/classes.jar"

echo '[4/5] Package and align APK'
python3 - <<'PY'
import shutil
import zipfile
shutil.copyfile('build/base.apk', 'build/unaligned.apk')
with zipfile.ZipFile('build/unaligned.apk', 'a', zipfile.ZIP_DEFLATED) as apk:
    apk.write('build/dex/classes.dex', 'classes.dex')
PY
"$ZIPALIGN" -f 4 "$OUT/unaligned.apk" "$OUT/unsigned.apk"

echo '[5/5] Sign and verify local build'
# Local test identity only. An existing release keystore is used only when
# explicitly provided by the caller (password arguments may use env:VAR).
if [ -n "${JM_KEYSTORE:-}" ]; then
    : "${JM_KEY_ALIAS:?Set JM_KEY_ALIAS for the provided keystore}"
    : "${JM_KS_PASS:?Set JM_KS_PASS for the provided keystore}"
    KS=$JM_KEYSTORE
    ALIAS=$JM_KEY_ALIAS
    STORE_PASS=$JM_KS_PASS
    KEY_PASS=${JM_KEY_PASS:-$JM_KS_PASS}
else
    KS="$OUT/local-test.p12"
    ALIAS=jm-standalone-local-test
    STORE_PASS=pass:local-test-only
    KEY_PASS=$STORE_PASS
    if [ ! -f "$KS" ]; then
        keytool -genkeypair -storetype PKCS12 -keystore "$KS" -alias "$ALIAS" \
            -storepass local-test-only -keyalg RSA -keysize 2048 -validity 10000 \
            -dname 'CN=JM Standalone Local Test' >/dev/null
    fi
fi
"$BUILD_TOOLS/apksigner" sign --ks "$KS" --ks-key-alias "$ALIAS" \
    --ks-pass "$STORE_PASS" --key-pass "$KEY_PASS" --v4-signing-enabled false \
    --out "$APK" "$OUT/unsigned.apk"
"$BUILD_TOOLS/apksigner" verify --verbose "$APK"
"$ZIPALIGN" -c 4 "$APK"
echo "DONE $APK"
