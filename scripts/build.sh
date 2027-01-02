#!/usr/bin/env bash
# YunKit (云匣) one-shot release build (sandbox / CI-like Linux, incl. aarch64).
# Produces out/YunKit-<ver>-{arm64,armv7}-unsigned-aligned.apk (one per CPU type) — UNSIGNED, zipaligned. Sign it yourself.
# Never touches any keystore.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
VER=1.5.1
VCODE=14
[ -f /workspace/work/tools/env.sh ] && source /workspace/work/tools/env.sh
: "${ANDROID_SDK_ROOT:?set ANDROID_SDK_ROOT}"
BT="$ANDROID_SDK_ROOT/build-tools/35.0.0"

# UI translations (assets/i18n/*.tsv) from the Chinese strings in the sources; new strings without an English line are reported
python3 -c "import opencc" 2>/dev/null || pip install -q opencc-python-reimplemented >/dev/null 2>&1 || true
(python3 "$ROOT/scripts/i18n-extract.py" >/dev/null && python3 "$ROOT/scripts/i18n-build.py") || echo "i18n: skipped"

# Gradle 9.8.2 distribution (recreated under /tmp if wiped)
G=/tmp/gradle-9.8.2
if [ ! -x "$G/bin/gradle" ]; then
  (cd /tmp && curl -sL -o gradle.zip https://services.gradle.org/distributions/gradle-9.8.2-bin.zip && unzip -q -o gradle.zip -d /tmp)
fi

# Gradle user home with proxy settings derived from HTTPS_PROXY (authenticated proxies need systemProps)
export GRADLE_USER_HOME=/tmp/gh-yunkit
mkdir -p "$GRADLE_USER_HOME"
if [ -n "${HTTPS_PROXY:-${https_proxy:-}}" ]; then
python3 - <<'PY'
import os,urllib.parse as u
p=u.urlparse(os.environ.get('HTTPS_PROXY') or os.environ.get('https_proxy'))
user=u.unquote(p.username or ''); pw=u.unquote(p.password or '')
L=[]
for s in ('http','https'):
    L+=[f"systemProp.{s}.proxyHost={p.hostname}",f"systemProp.{s}.proxyPort={p.port}"]
    if user: L+=[f"systemProp.{s}.proxyUser={user}",f"systemProp.{s}.proxyPassword={pw}"]
L+=["systemProp.jdk.http.auth.tunneling.disabledSchemes=","systemProp.jdk.http.auth.proxying.disabledSchemes="]
open(os.environ['GRADLE_USER_HOME']+'/gradle.properties','w').write("\n".join(L)+"\n")
PY
chmod 600 "$GRADLE_USER_HOME/gradle.properties"
fi

# On aarch64 hosts the Maven aapt2 is x86-only; use the SDK's build-tools aapt2.
EXTRA=()
if [ "$(uname -m)" = "aarch64" ] || [ "$(uname -m)" = "arm64" ]; then
  EXTRA+=("-Pandroid.aapt2FromMavenOverride=$BT/aapt2")
fi

cd "$ROOT"
"$G/bin/gradle" --no-daemon "${EXTRA[@]}" :app:assembleRelease "$@"

rm -f out/SHA256.txt
for ABI in arm64-v8a armeabi-v7a; do
TAG=$([ "$ABI" = arm64-v8a ] && echo arm64 || echo armv7)
IN=app/build/outputs/apk/release/app-$ABI-release-unsigned.apk
[ -f "$IN" ] || { echo "no unsigned release APK found for $ABI" >&2; ls -R app/build/outputs/apk >&2; exit 1; }
mkdir -p out /tmp/yk-align
OUT="out/YunKit-$VER-$TAG-unsigned-aligned.apk"
cp "$IN" /tmp/yk-align/in.apk
# make sure no signature files slipped in
zip -q -d /tmp/yk-align/in.apk 'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/*.EC' 'META-INF/MANIFEST.MF' 2>/dev/null || true
"$BT/zipalign" -p -f 4 /tmp/yk-align/in.apk /tmp/yk-align/out.apk
"$BT/zipalign" -c -p 4 /tmp/yk-align/out.apk
cp /tmp/yk-align/out.apk "$OUT"
if "$BT/apksigner" verify "$OUT" >/dev/null 2>&1; then echo "ERROR: APK carries a signature" >&2; exit 1; fi
BADGING="$("$BT/aapt2" dump badging "$OUT")"
echo "$BADGING" | grep -q "package: name='io.github.zwsys.yunkit' versionCode='$VCODE' versionName='$VER'" || { echo "ERROR: bad package identity" >&2; exit 1; }
echo "$BADGING" | grep -q "uses-permission: name='android.permission.MANAGE_EXTERNAL_STORAGE'" || { echo "ERROR: storage permission missing" >&2; exit 1; }
echo "$BADGING" | grep -q "launchable-activity: name='io.github.zwsys.yunkit.MainActivity'" || { echo "ERROR: no launcher activity" >&2; exit 1; }
echo "$BADGING" | grep -q "minSdkVersion:'26'" || { echo "ERROR: minSdk mismatch" >&2; exit 1; }
echo "$BADGING" | grep -q "targetSdkVersion:'35'" || { echo "ERROR: targetSdk mismatch" >&2; exit 1; }
echo "$BADGING" | grep -q "native-code: '$ABI'" || { echo "ERROR: wrong ABI in $OUT" >&2; exit 1; }
if echo "$BADGING" | grep -q "application-debuggable"; then echo "ERROR: release APK is debuggable" >&2; exit 1; fi
(cd out && sha256sum "YunKit-$VER-$TAG-unsigned-aligned.apk" >> SHA256.txt && stat -c '%s bytes' "YunKit-$VER-$TAG-unsigned-aligned.apk" >> SHA256.txt)
done
cat out/SHA256.txt
echo "OK: $ROOT/out/YunKit-$VER-{arm64,armv7}-unsigned-aligned.apk"
