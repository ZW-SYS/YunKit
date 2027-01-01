#!/usr/bin/env bash
# Host-side tests of YunKit's engines (ZIP/zipalign, smali/baksmali round-trip, jadx, apksig signing, AXML).
# Usage: scripts/test-engines.sh [some.apk]   (default: the newest APK in ../YunHub/out)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
[ -f /workspace/work/tools/env.sh ] && source /workspace/work/tools/env.sh
T=/tmp/yktest; mkdir -p "$T"; rm -rf "$T/out"
IN="${1:-$(ls -t "$ROOT"/../YunHub/out/*.apk 2>/dev/null | head -1)}"
[ -f "$IN" ] || { echo "need an input APK" >&2; exit 1; }
cp "$IN" "$T/in.apk"
rm -f "$T/t.jks" "$T/t.p12"
keytool -genkeypair -keystore "$T/t.jks" -storetype JKS -storepass storepw1 -keypass keypw12 -alias mykey -keyalg RSA -keysize 2048 -validity 1000 -dname "CN=Test JKS" >/dev/null 2>&1
keytool -genkeypair -keystore "$T/t.p12" -storetype PKCS12 -storepass p12pw12 -alias other -keyalg EC -groupname secp256r1 -validity 1000 -dname "CN=Test P12" >/dev/null 2>&1
G=/tmp/gradle-9.8.2; export GRADLE_USER_HOME=/tmp/gh-yunkit
EXTRA=(); case "$(uname -m)" in aarch64|arm64) EXTRA+=("-Pandroid.aapt2FromMavenOverride=$ANDROID_SDK_ROOT/build-tools/35.0.0/aapt2");; esac
cd "$ROOT"
"$G/bin/gradle" --no-daemon "${EXTRA[@]}" :app:testDebugUnitTest -i | grep -E "schemes:|主体|EngineTest|ApkEditTest|basic:|components:|strings:|bad xml|const-string|PASSED|FAILED" || true
grep -q "failures=\"0\"" app/build/test-results/testDebugUnitTest/TEST-io.github.zwsys.yunkit.EngineTest.xml && grep -q "errors=\"0\"" app/build/test-results/testDebugUnitTest/TEST-io.github.zwsys.yunkit.EngineTest.xml || { echo "unit tests failed (see app/build/reports/tests)" >&2; exit 1; }
for t in ApkEditTest; do
  R=app/build/test-results/testDebugUnitTest/TEST-io.github.zwsys.yunkit.$t.xml
  grep -q "failures=\"0\"" "$R" && grep -q "errors=\"0\"" "$R" && grep -q "skipped=\"0\"" "$R" || { echo "$t failed (see app/build/reports/tests)" >&2; exit 1; }
done
# 1.1.0 outputs must satisfy the SDK tools too
BT0="$ANDROID_SDK_ROOT/build-tools/35.0.0"
"$BT0/apksigner" verify "$T/out/clone-signed.apk" && echo "apksigner OK: clone-signed.apk"
for f in clone-signed edited manifest translated merged rebuilt toast; do "$BT0/aapt2" dump badging "$T/out/$f.apk" | sed -n "1s/^/$f: /p"; done
"$BT0/aapt2" dump badging "$T/out/translated.apk" | grep -E "application-label-ja|application-label:" || true
# Cross-check our signatures with the SDK's apksigner and our alignment with zipalign.
BT="$ANDROID_SDK_ROOT/build-tools/35.0.0"
for f in "$T"/out/signed-*.apk; do "$BT/apksigner" verify -v "$f" | grep -E "^Verifies|v[123] scheme.*true" ; "$BT/zipalign" -c -p 4 "$f" && echo "zipalign OK: $(basename "$f")"; done
"$BT/zipalign" -c -p 4 "$T/out/aligned.apk" && echo "zipalign OK: aligned.apk"
echo "engine tests OK"
