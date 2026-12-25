#!/usr/bin/env bash
# يثبّت التطبيق على المحاكي ويشغّله ويضغط عشوائياً لمدة دقيقة، ثم يحفظ أي سبب لإغلاقه المفاجئ.
PKG=com.supermarket.debtbook.kt
APK=$(ls android-native/app/build/outputs/apk/debug/*.apk | head -1)
adb install -r "$APK" || { echo "install failed"; exit 1; }
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity"
sleep 10
adb exec-out screencap -p > screen-1-launch.png || true
echo "=== pid after launch: $(adb shell pidof $PKG)"
# ضغطات عشوائية على التطبيق نفسه لمدة دقيقة تقريباً
adb shell monkey -p "$PKG" --throttle 400 --pct-syskeys 0 --pct-appswitch 0 -v 150 > monkey.txt 2>&1 || true
tail -5 monkey.txt
sleep 5
adb exec-out screencap -p > screen-2-after-monkey.png || true
echo "=== pid after monkey: $(adb shell pidof $PKG)"
# بقاء التطبيق في الخلفية ثم العودة إليه
adb shell input keyevent KEYCODE_HOME
sleep 20
adb shell am start -W -n "$PKG/.MainActivity" || true
sleep 5
adb exec-out screencap -p > screen-3-resume.png || true
echo "=== pid at end: $(adb shell pidof $PKG)"
adb logcat -d > full-log.txt
adb shell dumpsys activity exit-info "$PKG" > exit-info.txt 2>&1 || true
grep -n -E "FATAL EXCEPTION|AndroidRuntime|Process: $PKG|SIGSEGV|SIGABRT|ANR in|Fatal signal|tombstone|go panic|panic:" -A40 full-log.txt | head -250 > crash.txt || true
echo "=== crash section ==="
cat crash.txt
echo "=== exit info ==="
head -60 exit-info.txt
