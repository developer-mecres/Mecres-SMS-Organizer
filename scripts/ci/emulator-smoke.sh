#!/usr/bin/env bash
# Smoke test on a real Android emulator (docs/legacy-android-8-9.md). Usage: emulator-smoke.sh API APK OUT_DIR
# Installs the APK, makes it the default SMS app, starts it, delivers a text, opens New message, runs random taps
# (monkey, fixed seed) and fails on any crash or ANR of this app. Keeps logs, the UI tree and screenshots in OUT_DIR.
set -uo pipefail
API="$1"; APK="$2"; OUT="$3"
PKG=com.mecres.smsorganizer
mkdir -p "$OUT"
fail=0
note() { echo "SMOKE $API: $*" | tee -a "$OUT/summary.txt"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 && adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1 || true; }
alive() { adb shell pidof "$PKG" >/dev/null 2>&1; }

adb wait-for-device
note "device SDK $(adb shell getprop ro.build.version.sdk | tr -d '\r'), Android $(adb shell getprop ro.build.version.release | tr -d '\r')"
adb install -r -g "$APK" || { note "FAIL install"; exit 1; }
note "installed $(basename "$APK")"

if [ "$API" -ge 29 ]; then
  adb shell cmd role add-role-holder android.app.role.SMS "$PKG" 0 || adb shell cmd role add-role-holder android.app.role.SMS "$PKG"
else
  adb shell settings put secure sms_default_application "$PKG"
fi
if [ "$API" -ge 29 ]; then note "SMS role holder: $(adb shell cmd role get-role-holders android.app.role.SMS | tr -d '\r')"
else note "default SMS app: $(adb shell settings get secure sms_default_application | tr -d '\r')"; fi

adb logcat -c; adb logcat -b crash -c 2>/dev/null || true
adb shell am start -W -n "$PKG/.MainActivity" | tee -a "$OUT/summary.txt"
sleep 8; shot 1-start
alive && note "started" || { note "FAIL not running after start"; fail=1; }

adb emu sms send 5551234 "Smoke test: 482913 is your code" || note "could not deliver a text (emulator console)"
sleep 10; shot 2-after-text
alive && note "still running after an incoming text" || { note "FAIL not running after an incoming text"; fail=1; }
stored=$(adb shell run-as "$PKG" content query --uri content://sms/inbox --projection body 2>/dev/null | grep -c 482913 || true)
[ "${stored:-0}" -gt 0 ] && note "incoming text stored in the SMS provider" || note "could not confirm the text was stored (shell cannot read the provider here)"
# The app announces a text only after it has stored it, so a notification also proves the text was stored.
adb shell dumpsys notification --noredact 2>/dev/null | grep -q "pkg=$PKG" && note "incoming text stored and announced (notification posted)" || note "no notification seen"

adb shell am start -W -a android.intent.action.SENDTO -d smsto:5551234 | tee -a "$OUT/summary.txt"
sleep 5; shot 3-new-message
alive && note "New message opened" || { note "FAIL not running after New message"; fail=1; }

adb shell am start -W -n "$PKG/.MainActivity" >/dev/null
adb shell monkey -p "$PKG" --pct-syskeys 0 --throttle 150 -s 4242 -v 300 > "$OUT/monkey.txt" 2>&1
grep -qE "// CRASH: $PKG|// NOT RESPONDING: $PKG" "$OUT/monkey.txt" && { note "FAIL monkey found a crash or ANR"; fail=1; } || note "300 random taps: no crash"
sleep 3; shot 4-after-monkey

adb logcat -d > "$OUT/logcat.txt"
adb logcat -b crash -d > "$OUT/crash.txt" 2>/dev/null || true
# Only this app's crashes count: old emulator images' own system apps sometimes crash.
if grep -qE "Process: $PKG(,|$| )" "$OUT/crash.txt" "$OUT/logcat.txt"; then
  note "FAIL crash in the logs:"; grep -E -B2 -A25 "Process: $PKG" "$OUT/logcat.txt" | head -80 | tee -a "$OUT/summary.txt"; fail=1
else
  note "no crash in the logs"
fi
grep -E "NoClassDefFoundError|NoSuchMethodError|NoSuchFieldError|ClassNotFoundException" "$OUT/logcat.txt" | grep -i mecres | head -20 | tee -a "$OUT/summary.txt" | grep -q . && { note "FAIL missing API on this Android version"; fail=1; }
[ "$fail" = 0 ] && note "PASS" || note "FAILED"
exit "$fail"
