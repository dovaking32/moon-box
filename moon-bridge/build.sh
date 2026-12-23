#!/bin/bash
set -e
cd "$(dirname "$0")"
SDK="$HOME/Android"; BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
export JAVA_HOME="$HOME/jdk17"; export PATH="$JAVA_HOME/bin:$PATH"
rm -rf out gen obj; mkdir -p out gen obj
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -alias moon \
  -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android \
  -dname "CN=Moon, O=Moon" -noprompt
"$BT/aapt2" compile --dir res -o out/compiled.zip
"$BT/aapt2" link -I "$PLATFORM" --manifest AndroidManifest.xml \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code 1 --version-name 1.0 \
  -o out/app.unaligned.apk --java gen out/compiled.zip --auto-add-overlay
find gen src -name '*.java' > out/sources.txt
javac -encoding UTF-8 -cp "$PLATFORM" -d obj @out/sources.txt
jar cf out/classes.jar -C obj .
"$BT/d8" --lib "$PLATFORM" --min-api 26 --output out/dex.jar out/classes.jar
python3 - <<'PY'
import zipfile
with zipfile.ZipFile('out/dex.jar') as z:
    dexes=[n for n in z.namelist() if n.endswith('.dex')]
    print('dexes',dexes)
    with zipfile.ZipFile('out/app.unaligned.apk','a',zipfile.ZIP_DEFLATED) as a:
        for n in dexes: a.writestr(n, z.read(n))
PY
"$BT/zipalign" -f -p 4 out/app.unaligned.apk out/app.aligned.apk
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:${MOON_KS_PASS:-android} --key-pass pass:${MOON_KS_PASS:-android} \
  --out "$HOME/workspace/your_files/moon-bridge-helper-v1.apk" out/app.aligned.apk
"$BT/apksigner" verify -v "$HOME/workspace/your_files/moon-bridge-helper-v1.apk"
"$BT/zipalign" -c -p 4 "$HOME/workspace/your_files/moon-bridge-helper-v1.apk" && echo zipalign-ok
"$BT/aapt" dump badging "$HOME/workspace/your_files/moon-bridge-helper-v1.apk" | head -8
"$BT/aapt" dump permissions "$HOME/workspace/your_files/moon-bridge-helper-v1.apk"
ls -l "$HOME/workspace/your_files/moon-bridge-helper-v1.apk"
