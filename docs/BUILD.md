# Build

JDK17 + build-tools 34 + android-34 platform. Own keystore via MOON_KEYSTORE. `cd moon-ball && ./build.sh`; `cd moon-bridge && ./build.sh`. Verify: apksigner verify, zipalign -c, aapt dump badging.
