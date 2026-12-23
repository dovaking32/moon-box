#!/bin/bash
# Moon Ball v11 - pure Java, no dependencies, no native code.
set -e
cd "$(dirname "$0")"
SDK="$HOME/Android"; BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
export JAVA_HOME="$HOME/jdk17"
export PATH="$JAVA_HOME/bin:$PATH"
KEYSTORE="${MOON_KEYSTORE:-$HOME/.moon-debug.keystore}"
OUT="${MOON_OUT:-$PWD/moon-ball-v11.apk}"
rm -rf out gen obj; mkdir -p out gen obj
"$BT/aapt2" compile --dir res -o out/compiled.zip
"$BT/aapt2" link -I "$PLATFORM" --manifest AndroidManifest.xml \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code 11 --version-name 11.0 \
  -o out/app.unaligned.apk --java gen out/compiled.zip --auto-add-overlay
find gen src -name '*.java' > out/sources.txt
"$JAVA_HOME/bin/javac" -encoding UTF-8 -cp "$PLATFORM" -d obj @out/sources.txt
"$JAVA_HOME/bin/jar" cf out/classes.jar -C obj .
"$BT/d8" --lib "$PLATFORM" --output out/dex.jar out/classes.jar
python3 - <<'PY'
import zipfile
with zipfile.ZipFile('out/dex.jar') as z: dex = z.read('classes.dex')
with zipfile.ZipFile('out/app.unaligned.apk', 'a', zipfile.ZIP_DEFLATED) as z:
    z.writestr('classes.dex', dex)
print('added classes.dex', len(dex))
PY
"$BT/zipalign" -f 4 out/app.unaligned.apk out/app.aligned.apk
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:${MOON_KS_PASS:-android}" \
  --key-pass "pass:${MOON_KS_PASS:-android}" --out "$OUT" out/app.aligned.apk
"$BT/apksigner" verify -v "$OUT"
"$BT/zipalign" -c 4 "$OUT" && echo "zipalign OK"
"$BT/aapt" dump badging "$OUT" | head -8
"$BT/aapt" dump permissions "$OUT"
ls -lh "$OUT"
