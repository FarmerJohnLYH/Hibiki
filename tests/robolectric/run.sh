#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
ROOT=${HIBIKI_ROOT:-$PWD/../Hibiki}
if [[ -z ${HIBIKI_ROOT:-} && ! -f $ROOT/AndroidManifest.xml ]]; then
    if [[ -f ../AndroidManifest.xml ]]; then ROOT=$PWD/..; else ROOT=$PWD/../..; fi
fi
ROOT=$(cd "$ROOT" && pwd)
[[ -f "$ROOT/AndroidManifest.xml" ]] || { echo "Set HIBIKI_ROOT to the Android source directory." >&2; exit 2; }
SDK=${ANDROID_SDK_ROOT:-}
BT=${BUILD_TOOLS:-${SDK:+$SDK/build-tools/35.0.0}}
BT=${BT:-$ROOT/../build-tools/android-15}
AJ=${ANDROID_JAR:-${SDK:+$SDK/platforms/android-35/android.jar}}
AJ=${AJ:-$ROOT/../build-tools/android-35/android.jar}
[[ -s deps/robolectric-4.16.1.jar && -d sdks ]] || { echo "Run python3 fetch.py once." >&2; exit 2; }
mkdir -p tmp/test classes/com/android/tools gen
"$BT/aapt2" compile --dir "$ROOT/res" -o tmp/res.zip
"$BT/aapt2" link -I "$AJ" -o tmp/resource-only.apk --manifest "$ROOT/AndroidManifest.xml" --java gen tmp/res.zip
echo "application=app.hibiki.ReturningUser" >classes/robolectric.properties
cat >classes/com/android/tools/test_config.properties <<END
android_merged_manifest=$ROOT/AndroidManifest.xml
android_resource_apk=${HIBIKI_APK:-$PWD/tmp/resource-only.apk}
android_merged_resources=$ROOT/res
android_merged_assets=$ROOT/assets
android_custom_package=app.hibiki
END
unzip -p "$ROOT"/libs/ort.aar classes.jar > tmp/ort.jar
lib=(deps/*.jar "${ORT_JAR:-tmp/ort.jar}" "$ROOT"/libs/*.jar "$AJ")
cp=$(IFS=:; echo "${lib[*]}")
java -XX:-UsePerfData -XX:TieredStopAtLevel=1 -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -source 11 -target 11 -proc:none -Xlint:-options -d classes -cp "$cp" gen/app/hibiki/R.java "$ROOT"/src/app/hibiki/*.java tests/*.java
if [[ $# == 0 ]]; then set -- app.hibiki.Smoke app.hibiki.FlowTest app.hibiki.ConfirmationTest app.hibiki.JobServiceTest app.hibiki.CodecRetryTest app.hibiki.AacFallbackTest app.hibiki.ModelTest app.hibiki.ScreenTest; fi
java --add-opens=java.base/java.io=ALL-UNNAMED -Djava.io.tmpdir="${HIBIKI_TEST_TMP:-$PWD/tmp/test}" -Djava.library.path="${MT_NATIVE:-.}" -Droot="$ROOT" -Xmx3300M -XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=3 -Drobolectric.offline=true -Drobolectric.dependency.dir="$PWD/sdks" -Drobolectric.logging.enabled=true -cp "classes:$cp" org.junit.runner.JUnitCore "$@"
