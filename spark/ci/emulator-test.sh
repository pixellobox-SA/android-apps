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
# switch on the keyboard dodge (accessibility) like a user would in Settings
adb shell settings put secure enabled_accessibility_services za.co.pixello.spark/za.co.pixello.spark.KeyboardWatcher
adb shell settings put secure accessibility_enabled 1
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

# 4. double-tap her: she should hide, grab the screen, think, then show a bubble
grep_log() { adb logcat -d -s Spark:D | grep " $1" | tail -1; }
# "input tap" is too slow on the emulator for a double tap, so send raw touch events with sendevent
adb shell getevent -pl > "$OUT/getevent.txt" 2>&1
TOUCHES=$(awk '/^add device/{dev=$NF} /ABS_MT_POSITION_X/{print dev}' "$OUT/getevent.txt" | tr -d '\r' | sort -t t -k2 -n | uniq)
SW=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1); SWW=${SW%x*}; SHH=${SW#*x}
adb shell id | tee -a "$OUT/screen.txt"
for T in $TOUCHES; do
  TMAX=$(awk -v d="$T" '/^add device/{on=($NF==d)} on && /ABS_MT_POSITION_X/{for(i=1;i<=NF;i++) if($i=="max") print $(i+1)}' "$OUT/getevent.txt" | tr -d ',\r' | head -1)
  RX=$((CX * TMAX / (SWW - 1))); RY=$((CY * TMAX / (SHH - 1)))
  echo "trying $T max $TMAX -> $RX $RY" | tee -a "$OUT/screen.txt"
  TAP="sendevent $T 3 47 0; sendevent $T 3 57 7; sendevent $T 3 53 $RX; sendevent $T 3 54 $RY; sendevent $T 1 330 1; sendevent $T 0 0 0; sendevent $T 3 57 -1; sendevent $T 1 330 0; sendevent $T 0 0 0"
  adb shell "$TAP; $TAP" 2>&1 | head -3 | tee -a "$OUT/screen.txt"
  sleep 1
  if [ -n "$(grep_log doubletap)" ]; then echo "double tap worked on $T" | tee -a "$OUT/screen.txt"; break; fi
done
if [ -z "$(grep_log doubletap)" ]; then
  echo "raw double tap not seen, trying input tap" | tee -a "$OUT/screen.txt"
  adb shell "input tap $CX $CY & sleep 0.12; input tap $CX $CY; wait"
  sleep 0.5
fi
echo "double tap: $(grep_log doubletap) / $(grep_log emote)" | tee -a "$OUT/screen.txt"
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

# 6. close the reply box, go home and single-tap through all her expressions
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input keyevent KEYCODE_HOME
sleep 3
shot 9-back-home
adb shell screenrecord --time-limit 30 /sdcard/emotes.mp4 &
REC=$!
sleep 2
for i in 1 2 3 4 5 6 7 8 9; do
  adb shell input tap $CX $CY
  sleep 1.2
  shot "10-emote-$i"
  sleep 1.6
done
wait $REC
adb pull /sdcard/emotes.mp4 "$OUT/emotes.mp4"
adb logcat -d -s Spark:D | grep " emote " | tee -a "$OUT/screen.txt"

# 7. flick her: she should keep flying after the finger lets go
adb shell screenrecord --time-limit 8 /sdcard/fling.mp4 &
REC=$!
sleep 1
adb shell input swipe $CX $CY $((CX - 420)) $((CY - 200)) 150
sleep 4
wait $REC
adb pull /sdcard/fling.mp4 "$OUT/fling.mp4"
echo "fling: $(grep_log dragend) -> $(grep_log flingend)" | tee -a "$OUT/screen.txt"
F=$(grep_log flingend | awk '{print $(NF-1), $NF}')
read FX FY <<< "$F"
if [ -n "$FX" ]; then CX=$((FX + MS / 2)); CY=$((FY + MS / 2)); fi
shot 11-after-fling

# 8. keyboard: put her low on the screen, open a text box in another app, she should float up
H=$(adb shell wm size | grep -o '[0-9]*$' | tail -1)
W=$(adb shell wm size | grep -o '[0-9]*x' | tail -1 | tr -d x)
adb shell input swipe $CX $CY $((W / 2)) $((H * 82 / 100)) 2500
sleep 2
echo "before keyboard: $(grep_log dragend)" | tee -a "$OUT/screen.txt"
shot 12-low-before-keyboard
adb shell am start -a android.intent.action.INSERT -t vnd.android.cursor.dir/contact
sleep 5
dump_ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null; }
tap_bounds() { read B1 B2 B3 B4 <<< "$1"; [ -n "$B4" ] && adb shell input tap $(((B1 + B3) / 2)) $(((B2 + B4) / 2)); }
dump_ui
# dismiss the "add an account" pop-up if it shows
C=$(grep -o 'text="CANCEL"[^>]*bounds="[^"]*"' "$OUT/ui.xml" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]*' | tr '\n' ' ')
if [ -n "$C" ]; then tap_bounds "$C"; sleep 3; dump_ui; fi
E=$(grep -o 'class="android.widget.EditText"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' "$OUT/ui.xml" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]*' | tr '\n' ' ')
echo "text box: $E" | tee -a "$OUT/screen.txt"
tap_bounds "$E"
sleep 4
shot 13-keyboard-up
adb shell dumpsys input_method | grep -i "mInputShown\|mIsInputViewShown" | head -3 | tee -a "$OUT/screen.txt"
echo "keyboard: $(grep_log 'keyboard ') / $(grep_log keyboard-escape)" | tee -a "$OUT/screen.txt"
adb shell input keyevent KEYCODE_BACK
sleep 2
echo "keyboard after back: $(grep_log 'keyboard ')" | tee -a "$OUT/screen.txt"
shot 14-keyboard-down

adb logcat -d -s Spark:D AndroidRuntime:E ActivityManager:W > "$OUT/logcat-spark.txt"
adb logcat -d > "$OUT/logcat-full.txt"
if grep -q "FATAL EXCEPTION" "$OUT/logcat-full.txt"; then echo "CRASH FOUND" | tee "$OUT/RESULT.txt"; else echo "NO CRASH" | tee "$OUT/RESULT.txt"; fi
exit 0
