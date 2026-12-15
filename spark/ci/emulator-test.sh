#!/bin/bash
# Automated smoke test for Spark on an Android emulator.
# Installs the APK, starts Spark, drags her, taps her, opens the reply box,
# and saves screenshots, a screen recording and logs to test-results/.
set -x
OUT=test-results
mkdir -p "$OUT"
APK=app/build/outputs/apk/debug/app-debug.apk
PKG=za.co.pixello.spark
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }

adb install -r -g "$APK"
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell appops set $PKG PROJECT_MEDIA allow
{ adb shell wm size; adb shell wm density; } > "$OUT/screen.txt"
adb logcat -c

# 1. settings screen
adb shell am start -n $PKG/.MainActivity
sleep 6
shot 1-settings

# 2. start Spark (Gemini mode with a fake key, so we test capture + network + bubble)
adb shell am start -S -n $PKG/.MainActivity --ez autostart true --ei mode 2 --es key fake-test-key --ez wander false
sleep 8
shot 2-after-start
adb shell input keyevent KEYCODE_HOME
sleep 4
shot 3-floating-on-home

M=$(adb logcat -d -s Spark:D | grep " mascot " | tail -1 | awk '{print $(NF-2), $(NF-1), $NF}')
read MX MY MS <<< "$M"
echo "mascot: $MX $MY $MS" | tee -a "$OUT/screen.txt"
CX=$((MX + MS / 2)); CY=$((MY + MS / 2))

# 3. drag her around while recording (to check the hair-in-the-wind animation)
adb shell screenrecord --time-limit 14 /sdcard/drag.mp4 &
REC=$!
sleep 4
adb shell input swipe $CX $CY $((CX - 450)) $((CY - 500)) 2500
sleep 2
shot 4a-after-drag
D=$(adb logcat -d -s Spark:D | grep " dragend " | tail -1)
echo "after drag 1: $D" | tee -a "$OUT/screen.txt"
adb shell input swipe $((CX - 450)) $((CY - 500)) $CX $CY 1200
wait $REC
sleep 1
adb pull /sdcard/drag.mp4 "$OUT/drag.mp4"
D=$(adb logcat -d -s Spark:D | grep " dragend " | tail -1 | awk '{print $(NF-1), $NF}')
echo "after drag 2: $D" | tee -a "$OUT/screen.txt"
read DX DY <<< "$D"
if [ -n "$DX" ]; then CX=$((DX + MS / 2)); CY=$((DY + MS / 2)); fi
shot 4-after-drag

# 4. tap her: she should hide, grab the screen, think, then show a bubble
adb shell input tap $CX $CY
sleep 1.5
shot 5-thinking
sleep 9
shot 6-bubble

B=$(adb logcat -d -s Spark:D | grep " bubble " | tail -1 | awk '{print $(NF-3), $(NF-2), $(NF-1), $NF}')
read BX BY BW BH <<< "$B"
echo "bubble: $BX $BY $BW $BH" | tee -a "$OUT/screen.txt"

# 5. tap the bubble: reply box should open
if [ -n "$BX" ]; then
  adb shell input tap $((BX + BW / 3)) $((BY + BH / 3))
  sleep 4
  shot 7-reply-box
  adb shell input text "hello%sSpark"
  sleep 1
  shot 8-typed
fi

adb logcat -d -s Spark:D AndroidRuntime:E ActivityManager:W > "$OUT/logcat-spark.txt"
adb logcat -d > "$OUT/logcat-full.txt"
if grep -q "FATAL EXCEPTION" "$OUT/logcat-full.txt"; then echo "CRASH FOUND" | tee "$OUT/RESULT.txt"; else echo "NO CRASH" | tee "$OUT/RESULT.txt"; fi
exit 0
