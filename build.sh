#!/usr/bin/env bash
# Offline Linux build. Requires JDK 17+, Python 3, Android SDK Platform 35 and
# Android Build Tools 35.0.0 + R8 8.13.25. No Gradle, Maven, network or global build cache.
set -euo pipefail
export LC_ALL=C.UTF-8
cd "$(dirname "$0")"
python3 tests/privacy_page.py
ROOT=$PWD
SDK=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}
if [[ -n $SDK ]]; then
    DEFAULT_BT=$SDK/build-tools/35.0.0
    DEFAULT_JAR=$SDK/platforms/android-35/android.jar
else
    DEFAULT_BT=$ROOT/../build-tools/android-15
    DEFAULT_JAR=$ROOT/../build-tools/android-35/android.jar
fi
BT=${BUILD_TOOLS:-$DEFAULT_BT}
AJ=${ANDROID_JAR:-$DEFAULT_JAR}
[[ -x "$BT/aapt2" && -r "$AJ" ]] || { echo 'Supply ANDROID_SDK_ROOT (platforms/android-35, build-tools/35.0.0) or BUILD_TOOLS and ANDROID_JAR.' >&2; exit 1; }
# Only build products go into out/. Source archives must never include passwords.
KEYDIR=${HIBIKI_SIGNING_DIR:-$ROOT/../.hibiki-signing}
KEY=$KEYDIR/release.p12
PASS=$KEYDIR/pass.txt
# Release builds must fail closed if the long-lived identity is absent or different.
EXPECTED=4a289d0cfde777238ed0e7840272bb050ff4c1b7b9b854274f69aed10e5c4ee9
[[ -s "$KEY" && -s "$PASS" ]] || { echo 'Restore the original private Hibiki signing backup.' >&2; exit 1; }
actual=$(keytool -exportcert -keystore "$KEY" -storepass:file "$PASS" -alias hibiki | sha256sum | cut -d ' ' -f1)
[[ "$actual" == "$EXPECTED" ]] || { echo "Unexpected signing certificate. Release blocked." >&2; exit 1; }
OUTPUT=${HIBIKI_OUTPUT:-$ROOT/out}
mkdir -p out "$OUTPUT"
TMP=$(mktemp -d "${HIBIKI_BUILD_TMP:-$ROOT/out}/temp.XXXXXXXX")
trap 'rm -rf -- "$TMP"' EXIT
mkdir -p "$TMP"/{generated,classes,dex,jars}
echo '[1/5] Inspecting AARs and compiling resources'
python3 package_android.py prepare "$TMP"
resargs=()
if [[ -d res ]] && [[ -n $(find res -type f -print -quit) ]]; then
    "$BT/aapt2" compile --dir res -o "$TMP/resources.zip"
    resargs+=("$TMP/resources.zip")
fi
"$BT/aapt2" link -I "$AJ" --manifest AndroidManifest.xml --min-sdk-version 26 --target-sdk-version 35 \
    --java "$TMP/generated" -o "$TMP/base.apk" "${resargs[@]}"
echo '[2/5] Compiling Java and dependencies'
# Use the pinned D8 version for reproducibility.
R8=${R8_JAR:-$ROOT/../build-tools/r8-8.13.25.jar}
[[ -f "$R8" ]] || { echo "Please set R8_JAR. Missing $R8" >&2; exit 1; }
mapfile -d '' -t sources < <(find src "$TMP/generated" -name '*.java' -type f -print0 | sort -z)
shopt -s nullglob
jars=("$TMP"/jars/*.jar libs/*.jar)
cp=$(IFS=:; echo "${jars[*]}")
java -XX:TieredStopAtLevel=1 -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -proc:none -g:source,lines \
    -source 8 -target 8 -Xlint:-options -bootclasspath "$AJ:$BT/core-lambda-stubs.jar" \
    -classpath "$cp" -d "$TMP/classes" "${sources[@]}"
python3 -m zipfile -c "$TMP/app.jar" "$TMP"/classes/*
java -XX:TieredStopAtLevel=1 -Xmx1250m -XX:ActiveProcessorCount=4 -cp "$R8" com.android.tools.r8.D8 --release --min-api 26 --lib "$AJ" --output "$TMP/dex" "$TMP/app.jar" "${jars[@]}"
echo '[3/5] Bundling models, DEX and native code'
python3 package_android.py assemble "$TMP"
"$BT/zipalign" -f -P 16 32 "$TMP/base.apk" "$TMP/aligned.apk"
rm -f -- "$TMP/base.apk"
echo '[4/5] Signing'
"$BT/apksigner" sign --alignment-preserved true --ks "$KEY" --ks-key-alias hibiki --ks-pass "file:$PASS" \
    --v4-signing-enabled false --out "$TMP/Hibiki.apk" "$TMP/aligned.apk"
echo '[5/5] Checking signatures, 16 KiB alignment and manifest'
"$BT/apksigner" verify --verbose --print-certs "$TMP/Hibiki.apk" | tee "$TMP/signature.txt"
grep -Fxq "Signer #1 certificate SHA-256 digest: $EXPECTED" "$TMP/signature.txt"
[[ $(grep -c 'certificate SHA-256 digest:' "$TMP/signature.txt") == 1 ]]
"$BT/zipalign" -c -P 16 32 "$TMP/Hibiki.apk"
"$BT/aapt" dump badging "$TMP/Hibiki.apk" | grep -E '^(package|sdkVersion|targetSdkVersion|native-code|launchable-activity):'
mv -f -- "$TMP/Hibiki.apk" "$OUTPUT/Hibiki.apk"
(cd "$OUTPUT"; sha256sum Hibiki.apk | tee Hibiki.apk.sha256)
cp "$OUTPUT/Hibiki.apk" "$OUTPUT/离线视频字幕-1.3.7.apk"
