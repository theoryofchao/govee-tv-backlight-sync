#!/bin/bash
# Builds the TV app without Gradle. Tools and the signing key live outside the repo.
set -euo pipefail
cd "$(dirname "$0")"
T=${GOVEE_TV_TOOLS:-$HOME/.local/share/govee-tv}
BT=$(dirname "$(find "$T/bt" -name aapt2 | head -1)"); JAR=$(find "$T/plat" -name android.jar | head -1)
export JAVA_HOME=$T/jdk PATH=$T/jdk/bin:$PATH
O=$T/out; rm -rf "$O"; mkdir -p "$O"/{classes,test,dex}
javac -d "$O/test" src/local/glowsync/{Protocol,Picture,Slowness,Adb}.java test/*.java
java -cp "$O/test" local.glowsync.ProtocolTest
java -cp "$O/test" local.glowsync.PictureTest
java -cp "$O/test" local.glowsync.SlownessTest
java -cp "$O/test" local.glowsync.AdbTest
"$BT/aapt2" compile --dir res -o "$O/res.zip"
"$BT/aapt2" link -o "$O/base.apk" -I "$JAR" --manifest AndroidManifest.xml "$O/res.zip"
javac -Xlint:-options -source 11 -target 11 -classpath "$JAR" -d "$O/classes" src/local/glowsync/*.java
"$BT/d8" --release --min-api 33 --lib "$JAR" --output "$O/dex" $(find "$O/classes" -name '*.class')
(cd "$O/dex" && jar uf ../base.apk classes.dex)
"$BT/zipalign" -f 4 "$O/base.apk" "$O/aligned.apk"
# A throwaway local signing key; keeping it lets later builds install over this one.
[ -f "$T/debug.jks" ] || keytool -genkeypair -keystore "$T/debug.jks" -storepass android -keypass android \
  -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname CN=GlowSync 2>/dev/null
"$BT/apksigner" sign --ks "$T/debug.jks" --ks-pass pass:android --out "$O/glowsync.apk" "$O/aligned.apk"
"$BT/apksigner" verify "$O/glowsync.apk" && ls -l "$O/glowsync.apk"
