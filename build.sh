#!/usr/bin/env bash
# Build the AI Glass Companion APK (com.way2789.aiglass) with the plain Android build-tools
# (aapt2 / javac / d8 / zipalign / apksigner — no Gradle), same toolchain as work/sidepad-win/android.
#
# Usage: bash build.sh [output.apk]
#   no arg  -> dist/AIGlassCompanion.apk  (+ copy to /workspace/downloads/AIGlassCompanion.apk)
#   arg     -> write the APK to that path only
#
# Env: ANDROID_SDK_ROOT, JAVA_HOME, ANDROID_BUILD_TOOLS_VERSION (default 34.0.0),
#      ANDROID_PLATFORM (default android-34).
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/workspace/.local/apkbuild/android-sdk}}"
JAVA_HOME="${JAVA_HOME:-/workspace/.local/apkbuild/jdk}"
BT_VERSION="${ANDROID_BUILD_TOOLS_VERSION:-34.0.0}"
BT="$SDK/build-tools/$BT_VERSION"
PLATFORM="${ANDROID_PLATFORM:-android-34}"
PLAT="$SDK/platforms/$PLATFORM/android.jar"
OUT="${1:-$PWD/dist/AIGlassCompanion.apk}"
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"

for required in "$JAVA_HOME/bin/javac" "$JAVA_HOME/bin/keytool" "$BT/aapt2" "$BT/d8" "$BT/apksigner" "$BT/zipalign" "$PLAT"; do
  if [ ! -e "$required" ]; then printf 'Missing build dependency: %s\n' "$required" >&2; exit 1; fi
done

mkdir -p build/classes build/dex private dist
chmod 700 private

# Local signing key (first run generates it; keep private/ out of git).
if [ ! -f private/signing.keystore ]; then
  openssl rand -hex 24 > private/key-password
  chmod 600 private/key-password
  keytool -genkeypair -keystore private/signing.keystore -alias aiglass \
    -keyalg RSA -keysize 3072 -validity 10000 \
    -storepass:file private/key-password -keypass:file private/key-password \
    -dname 'CN=AIGlassCompanion Local'
  chmod 600 private/signing.keystore
fi

rm -rf build/classes build/dex build/gen build/base.apk build/unsigned.apk build/aligned.apk build/resources.zip build/classes.list build/sources.list
mkdir -p build/classes build/dex build/gen

"$BT/aapt2" compile --dir res -o build/resources.zip
"$BT/aapt2" link -I "$PLAT" --manifest AndroidManifest.xml --java build/gen -o build/base.apk build/resources.zip

find src build/gen -name '*.java' > build/sources.list
if [ ! -s build/sources.list ]; then printf 'No Java sources under src/\n' >&2; exit 1; fi
javac -encoding UTF-8 -source 11 -target 11 -classpath "$PLAT" -d build/classes @build/sources.list
find build/classes -name '*.class' > build/classes.list
"$BT/d8" --lib "$PLAT" --min-api 28 --output build/dex @build/classes.list

python3 - <<'PY'
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
import shutil
shutil.copyfile('build/base.apk', 'build/unsigned.apk')
with ZipFile('build/unsigned.apk', 'a', compression=ZIP_DEFLATED) as apk:
    apk.write('build/dex/classes.dex', 'classes.dex')
    if Path('assets').is_dir():
        for path in sorted(Path('assets').rglob('*')):
            if path.is_file():
                apk.write(path, 'assets/' + str(path.relative_to('assets')))
PY

"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
mkdir -p "$(dirname "$OUT")"
"$BT/apksigner" sign --v4-signing-enabled false \
  --ks private/signing.keystore --ks-key-alias aiglass \
  --ks-pass file:private/key-password --out "$OUT" build/aligned.apk
"$BT/apksigner" verify "$OUT"
printf 'Built: %s\n' "$OUT"

if [ -z "${1:-}" ]; then
  mkdir -p /workspace/downloads
  cp "$OUT" /workspace/downloads/AIGlassCompanion.apk
  printf 'Copied: /workspace/downloads/AIGlassCompanion.apk\n'
fi
