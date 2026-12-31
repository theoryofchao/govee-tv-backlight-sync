#!/bin/bash
# Build without Gradle. Keep the local debug key separate from the checkout.
set -euo pipefail
cd "$(dirname "$0")"
T=${GOVEE_TV_TOOLS:-$HOME/.local/share/govee-tv}
fail() { echo "$*" >&2; exit 1; }
[[ $# == 0 || ( $# == 1 && $1 == --test ) ]] || fail "Usage: ./build.sh [--test]"
if [[ -z ${JAVA_HOME:-} && -x $T/jdk/bin/javac ]]; then
    export JAVA_HOME="$T/jdk"
fi
if [[ -n ${JAVA_HOME:-} ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
command -v javac >/dev/null || fail "Install JDK 17 and set JAVA_HOME (see docs/setup.md)."

# Clean up only the temporary directory created by this invocation.
O=$(mktemp -d)
trap 'rm -rf "$O"' EXIT
mkdir "$O/test"
javac -encoding UTF-8 -d "$O/test" src/local/glowsync/{Protocol,Picture,Sight,Slowness,Adb,HomeAssistant}.java test/*.java
for source in test/*Test.java; do
    name=${source##*/}
    java -cp "$O/test" "local.glowsync.${name%.java}"
done
if [[ ${1:-} == --test ]]; then exit 0; fi

SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$T}}
BT=$SDK/build-tools/34.0.0
JAR=$SDK/platforms/android-34/android.jar
if [[ $SDK == "$T" && ! -f $JAR ]]; then
    # Earlier setup instructions renamed both SDK directories.
    JAR=$T/plat/android-34/android.jar
    for candidate in "$T"/bt/*/aapt2; do
        if [[ -x $candidate ]]; then BT=${candidate%/*}; break; fi
    done
fi
[[ -f $JAR ]] || fail "Missing Android SDK Platform 34 in $SDK. Check ANDROID_HOME and docs/setup.md."
for tool in aapt2 d8 zipalign apksigner; do
    [[ -x $BT/$tool ]] || fail "Missing $BT/$tool. Install Build Tools 34.0.0 (see docs/setup.md)."
done
mkdir "$O"/{classes,dex}
"$BT/aapt2" compile --dir res -o "$O/res.zip"
"$BT/aapt2" link -o "$O/base.apk" -I "$JAR" --manifest AndroidManifest.xml "$O/res.zip"
javac -encoding UTF-8 -Xlint:-options -source 11 -target 11 -classpath "$JAR" -d "$O/classes" src/local/glowsync/*.java
"$BT/d8" --release --min-api 34 --lib "$JAR" --output "$O/dex" "$O"/classes/local/glowsync/*.class
(cd "$O/dex" && jar uf ../base.apk classes.dex)
"$BT/zipalign" -f 4 "$O/base.apk" "$O/aligned.apk"
umask 077
mkdir -p "$T/out"
if [[ ! -f $T/debug.jks ]]; then
    keytool -genkeypair -keystore "$T/debug.jks" -storepass android -keypass android \
        -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname CN=GlowSync
fi
"$BT/apksigner" sign --ks "$T/debug.jks" --ks-pass pass:android --out "$O/glowsync.apk" "$O/aligned.apk"
"$BT/apksigner" verify "$O/glowsync.apk"
cp "$O/glowsync.apk" "$T/out/glowsync.apk"
echo "Verified $T/out/glowsync.apk"
