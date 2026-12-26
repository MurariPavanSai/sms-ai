#!/bin/bash
# Builds, tests and installs Dotline without Gradle.
#   ./build.sh           build and sign out/Dotline.apk
#   ./build.sh test      run the unit tests on this computer
#   ./build.sh install   build, then update the app on the USB phone (keeps its data)
#   ./build.sh voice     start the helper for voice calls on the USB phone. Needed again after each restart
#   ./build.sh voice-stop  stop it: calls ring as usual
#   ./build.sh key       once, for a new copy of this project: create your own signing key
set -euo pipefail
cd "$(dirname "$0")"

# The usual places, if ANDROID_HOME and JAVA_HOME are not set.
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
for d in "$HOME/Library/Android/sdk" "$HOME/Android/Sdk" /opt/homebrew/share/android-commandlinetools /usr/local/share/android-commandlinetools /usr/lib/android-sdk; do
  [ -n "$SDK" ] || [ ! -d "$d/build-tools/36.0.0" ] || SDK="$d"
done
for d in "$(/usr/libexec/java_home -v 17 2>/dev/null || true)" /opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home /usr/local/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home /usr/lib/jvm/java-17-openjdk-*; do
  [ -n "${JAVA_HOME:-}" ] || [ ! -x "$d/bin/javac" ] || JAVA_HOME="$d"
done
export JAVA_HOME="${JAVA_HOME:-}"
TOOLS="$SDK/build-tools/36.0.0"
ANDROID_JAR="$SDK/platforms/android-36/android.jar"
ADB="$SDK/platform-tools/adb"
PKG=com.murari.smsai
KEY=signing-key.p12              # these two stay on your computer. Git ignores them
PASS_FILE=signing-password.txt
APK=out/Dotline.apk
export KEY_PASS="${KEY_PASS:-$(cat "$PASS_FILE" 2>/dev/null || true)}"

die() { echo "ERROR: $*" >&2; exit 1; }
[ -x "$JAVA_HOME/bin/javac" ] || die "JDK 17 not found. Install it, or set JAVA_HOME to its folder."

need_sdk() {
  [ -f "$ANDROID_JAR" ] && [ -x "$TOOLS/aapt2" ] && [ -x "$ADB" ] || die "Android tools not found. Set ANDROID_HOME to your Android SDK folder, and install: sdkmanager 'platforms;android-36' 'build-tools;36.0.0' platform-tools"
}

make_key() {
  [ ! -e "$KEY" ] && [ ! -e "$PASS_FILE" ] || die "A signing key is already here. A new one could not update the app on your phone."
  (umask 077; openssl rand -hex 16 > "$PASS_FILE")
  KEY_PASS="$(cat "$PASS_FILE")" "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KEY" -storetype PKCS12 -alias smsai -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Dotline" -storepass:env KEY_PASS
  echo "Created $KEY and $PASS_FILE. Keep a copy of both: without them you cannot update the installed app."
}

build() {
  # Updates only install if they are signed with the same key, so a new one is never created by accident.
  [ -f "$KEY" ] && [ -n "$KEY_PASS" ] || die "$KEY or $PASS_FILE is missing. If the app is already on your phone, restore them: another key cannot update it. If this is a new copy, run ./build.sh key"
  rm -rf out/classes out/dex out/*.apk
  mkdir -p out/classes out/dex

  "$TOOLS/aapt2" link --manifest AndroidManifest.xml -I "$ANDROID_JAR" -o out/unsigned.apk
  find src -name '*.java' -print0 | xargs -0 "$JAVA_HOME/bin/javac" -encoding UTF-8 -source 8 -target 8 -Xlint:-options -nowarn \
    -bootclasspath "$ANDROID_JAR:$TOOLS/core-lambda-stubs.jar" -d out/classes
  find out/classes -name '*.class' -print0 | xargs -0 "$TOOLS/d8" --release --min-api 26 --lib "$ANDROID_JAR" --output out/dex
  zip -q -j out/unsigned.apk out/dex/classes.dex
  "$TOOLS/zipalign" -f 4 out/unsigned.apk out/aligned.apk
  "$TOOLS/apksigner" sign --ks "$KEY" --ks-type PKCS12 --ks-key-alias smsai --ks-pass env:KEY_PASS \
    --v4-signing-enabled false --out "$APK" out/aligned.apk
  "$TOOLS/apksigner" verify "$APK"
  rm -f out/unsigned.apk out/aligned.apk
  echo "Built $APK: $("$TOOLS/aapt2" dump badging "$APK" | sed -n "s/^package: name='\([^']*\)' versionCode='\([^']*\)' versionName='\([^']*\)'.*/\1 \3 (code \2)/p")"
}

run_tests() {
  # android.jar only has empty stubs, so the tests need the real org.json.
  local json="${JSON_JAR:-$(find "$HOME/.gradle/caches" -name 'json-2*.jar' -path '*org.json*' 2>/dev/null | sort | tail -1)}"
  [ -f "$json" ] || die "The tests need org.json. Download it with: curl -LO https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar  Then run: JSON_JAR=json-20240303.jar ./build.sh test"
  rm -rf out/test
  mkdir -p out/test
  # Only the classes without Android code are pulled in. The suites do not share anything, so they run side by side.
  "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -sourcepath src -cp "$json" -d out/test test/*.java voice/Guard.java
  local pids=() failed=0 suite pid
  for suite in BrainTest AgentTest ToolsTest PhoneToolsTest TasksTest StoryTest ActionsTest NoticesTest LiveTest GuardTest AnywhereTest; do
    "$JAVA_HOME/bin/java" -cp "out/test:$json" "$PKG.$suite" & pids+=($!)
  done
  for pid in "${pids[@]}"; do wait "$pid" || failed=1; done
  [ "$failed" -eq 0 ] || die "A test failed."
}

install_app() {
  [ "$("$ADB" devices | awk '$2=="device"' | wc -l)" -eq 1 ] || die "Connect exactly one phone, unlocked, with USB debugging allowed."
  # -r keeps the keys and settings. If this fails, fix the cause: never uninstall, that erases them.
  "$ADB" install -r "$APK"
  "$ADB" shell dumpsys package "$PKG" | grep -E 'versionCode|versionName' | sed 's/^ */  /'
}

voice_helper() {
  rm -rf out/voice && mkdir -p out/voice
  "$JAVA_HOME/bin/javac" -encoding UTF-8 -source 8 -target 8 -Xlint:-options -nowarn -bootclasspath "$SDK/platforms/android-36/android.jar:$TOOLS/core-lambda-stubs.jar" -d out/voice voice/*.java
  find out/voice -name '*.class' -print0 | xargs -0 "$TOOLS/d8" --release --min-api 34 --lib "$ANDROID_JAR" --output out/voice.jar
  "$ADB" push out/voice.jar /data/local/tmp/smsai-voice.jar
}

# The helper runs on its own, so the cable can be unplugged. If it ever fails, the loop starts it again.
start_voice() {
  local run='CLASSPATH=/data/local/tmp/smsai-voice.jar app_process / CallHelper serve'
  stop_voice
  "$ADB" shell "setsid nohup sh -c 'echo \$\$ > /data/local/tmp/smsai-voice.pid; while true; do $run; sleep 10; done' > /data/local/tmp/smsai-voice.log 2>&1 < /dev/null &"
  for _ in $(seq 1 20); do "$ADB" shell cat /data/local/tmp/smsai-voice.log | grep -q '^ready true' && { echo "The voice helper is running. You can unplug the cable."; return; }; sleep 0.5; done
  "$ADB" shell cat /data/local/tmp/smsai-voice.log; stop_voice; die "The voice helper did not start."
}

stop_voice() {
  "$ADB" shell 'f=/data/local/tmp/smsai-voice.pid; [ -f $f ] && kill -- -$(cat $f) 2>/dev/null; rm -f $f; true'
}

case "${1:-build}" in
  build) need_sdk; build ;;
  test) run_tests ;;
  install) need_sdk; build; install_app ;;
  voice) need_sdk; voice_helper; start_voice ;;
  voice-stop) need_sdk; stop_voice; "$ADB" shell "[ ! -f /data/local/tmp/smsai-voice.jar ] || CLASSPATH=/data/local/tmp/smsai-voice.jar app_process / CallHelper free"; "$ADB" shell am broadcast -n "$PKG/.VoiceReady" --ez stopped true > /dev/null; echo "The voice helper is stopped. Calls ring as usual." ;;
  key) make_key ;;
  *) die "Use: ./build.sh [build|test|install|voice|voice-stop|key]" ;;
esac
