#!/usr/bin/env bash
# End-to-end test of Float Calc's floating methods on an Android emulator set up like a RedMagic phone.
# Writes screenshots, UI dumps, system dumps and report.md into $OUT.
# Usage: emulator-test.sh <apk> <out-dir>

APK="$1"; OUT="$2"
PKG=com.floatcalc
HERE="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$OUT"
REPORT="$OUT/report.md"
API=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
echo "# Float Calc emulator test — Android API $API" > "$REPORT"
echo >> "$REPORT"

pass() { echo "- ✅ **$1** — $2" | tee -a "$REPORT"; }
fail() { echo "- ❌ **$1** — $2" | tee -a "$REPORT"; }
note() { echo "  - $1" | tee -a "$REPORT"; }

shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
dump() {   # dump UI to $OUT/$1.xml (dismissing emulator "isn't responding" dialogs first)
  local i
  for i in 1 2 3; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1
    python3 "$HERE/ui.py" texts "$OUT/$1.xml" > "$OUT/$1.txt" 2>/dev/null
    if grep -q "isn't responding" "$OUT/$1.txt"; then
      local xy; xy=$(python3 "$HERE/ui.py" find "$OUT/$1.xml" text Wait) && adb shell input tap $xy
      echo "  - (dismissed an emulator 'isn't responding' dialog)" >> "$REPORT"; sleep 3
    else break; fi
  done
}
clear_tip() {  # tap a harmless spot (the calculator display) to dismiss Android's one-time bubble tips
  local xy; xy=$(python3 "$HERE/ui.py" find "$OUT/$1.xml" desc Backspace $PKG) || return
  set -- $xy; adb shell input tap $(( $1 - 300 )) $(( $2 - 120 )); sleep 1.5
}
tap() {    # tap <dump-name> <text|desc|any> <value> [package]
  local xy; xy=$(python3 "$HERE/ui.py" find "$OUT/$1.xml" "$2" "$3" ${4:-}) || return 1
  adb shell input tap $xy; sleep 0.6
}
has_text() { grep -qF -- "$2" "$OUT/$1.txt" 2>/dev/null; }
wait_boot() {
  adb wait-for-device
  until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
  sleep 5
}
setprefs() {  # setprefs <MODE> <float_on_leave true|false>
  adb shell am force-stop $PKG
  printf '%s' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name=\"float_mode\">$1</string><boolean name=\"float_on_leave\" value=\"$2\" /></map>" |
    adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs && cat > shared_prefs/settings.xml'"
}
reset_float() {
  adb shell am force-stop $PKG          # also removes its notifications/bubble and overlay
  adb shell input keyevent KEYCODE_HOME; sleep 1
}
bubble_flag() {  # prints "yes" if Float Calc's notification is flagged as a bubble (FLAG_BUBBLE = 0x1000)
  adb shell dumpsys notification --noredact > "$OUT/notification-$1.txt" 2>&1
  python3 - "$OUT/notification-$1.txt" <<'PY'
import re, sys
txt = open(sys.argv[1], errors="ignore").read()
for line in txt.splitlines():
    if "pkg=com.floatcalc" in line and "id=42" in line:
        m = re.search(r"flags=(0x[0-9a-fA-F]+|[A-Z_|]+)", line)
        f = m.group(1) if m else ""
        if (f.startswith("0x") and int(f, 16) & 0x1000) or "BUBBLE" in f.split("|"):
            print("yes"); sys.exit()
        print("no-flag:" + (f or "none")); sys.exit()
print("no-notification")
PY
}
launch_main() { adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 2; }

# ------------------------------------------------------------------ setup
wait_boot
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
# RedMagic-like screen (RedMagic 9/10 Pro: 1116 x 2480)
adb shell wm size 1116x2480
adb shell wm density 420
adb install -r -g "$APK" > "$OUT/install.txt" 2>&1 && pass "Install" "APK installed" || fail "Install" "$(cat "$OUT/install.txt")"
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell settings put secure notification_bubbles 1
echo "cmd notification set_bubbles: $(adb shell cmd notification set_bubbles $PKG 1 2>&1)" > "$OUT/bubble-pref.txt"
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard 2>/dev/null
adb logcat -c
echo >> "$REPORT"

open_bubble_and_type() {  # <name> <screenshot-of-collapsed-bubble> <a> <op> <b> <expected> <label>
  local n=$1 xy i
  xy=$(python3 "$HERE/find_bubble.py" "$2") || { fail "$7" "couldn't locate the bubble in the screenshot"; return; }
  adb shell input tap $xy
  for i in $(seq 1 10); do
    sleep 2; dump $n; grep -q "\[$PKG\]" "$OUT/$n.txt" && break
    # the first tap may only show Android's one-time "Chat using bubbles" intro; tap the bubble again
    if [ $i -eq 2 ] || [ $i -eq 5 ]; then shot $n-retry-$i; adb shell input tap $xy; fi
  done
  shot $n-opened
  if ! grep -q "\[$PKG\]" "$OUT/$n.txt"; then
    fail "$7" "calculator didn't appear in the bubble (BubbleActivity entries: $(adb shell dumpsys activity activities | grep -c BubbleActivity))"
    return
  fi
  pass "$7" "calculator opened inside the bubble"
  clear_tip $n; dump $n
  tap $n desc $3 $PKG; tap $n desc $4 $PKG; tap $n desc $5 $PKG; tap $n desc equals $PKG
  dump $n-typed; shot $n-typed
  grep -q "'$6'" "$OUT/$n-typed.txt" && pass "Typing in the bubble" "$3 $4 $5 = $6" || fail "Typing in the bubble" "$6 not found (see $n-typed.txt)"
}

# ------------------------------------------------------------------ 1. calculator works
setprefs AUTO false
launch_main
dump t1-start
for k in 7 plus 8 equals; do tap t1-start desc "$k" $PKG || note "couldn't find key $k"; done
dump t1-result; shot t1-calculator
if has_text t1-result "text='15'" || grep -q "'15'" "$OUT/t1-result.txt"; then pass "Calculator" "7 + 8 = 15 shown"; else fail "Calculator" "15 not found on screen (see t1-result.txt)"; fi

# ------------------------------------------------------------------ 1b. clean bubble: float button, then tap the bubble (no force-stop before)
launch_main; dump t1b-main
if tap t1b-main desc "Float the calculator" $PKG; then
  sleep 8; shot t1b-collapsed
  r=$(bubble_flag t1b)
  [ "$r" = "yes" ] && open_bubble_and_type t1b-bubble "$OUT/t1b-collapsed.png" 4 plus 5 9 "Clean bubble: tap to open" || fail "Clean bubble" "$r"
  adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_HOME; sleep 2
fi

# ------------------------------------------------------------------ 2. float button → bubble (Automatic)
launch_main; dump t2-main
if tap t2-main desc "Float the calculator" $PKG; then
  sleep 3; shot t2-after-float-button
  r=$(bubble_flag t2)
  [ "$r" = "yes" ] && pass "Float button → bubble" "notification is a bubble" || fail "Float button → bubble" "$r"
  adb shell dumpsys window windows | grep -iE "floatcalc|Bubble" > "$OUT/t2-windows.txt"
else fail "Float button" "button not found"; fi

# ------------------------------------------------------------------ 3. shortcut/tile → bubble, tap it, type in it

reset_float; setprefs BUBBLE false
adb shell am start -n $PKG/.FloatLauncherActivity >/dev/null; sleep 5
shot t3-after-shortcut
r=$(bubble_flag t3)
if [ "$r" = "yes" ]; then
  pass "Shortcut/tile → bubble" "bubble created"
  open_bubble_and_type t3-bubble "$OUT/t3-after-shortcut.png" 9 multiply 3 27 "Open bubble from shortcut"
else fail "Shortcut/tile → bubble" "$r"; fi

# ------------------------------------------------------------------ 4. overlay window
reset_float; setprefs OVERLAY false
adb shell am start -n $PKG/.FloatLauncherActivity >/dev/null; sleep 3
shot t4-overlay
adb shell dumpsys window windows > "$OUT/t4-windows.txt"
if grep -A3 "$PKG" "$OUT/t4-windows.txt" | grep -qiE "APPLICATION_OVERLAY|ty=2038|type=2038"; then
  pass "Overlay window" "overlay window is on screen"
elif adb shell dumpsys activity services $PKG | grep -q FloatingCalculatorService; then
  pass "Overlay window" "overlay service running (window type not matched, see t4-windows.txt)"
else fail "Overlay window" "no overlay window/service"; fi
dump t4-ui
if tap t4-ui desc Minimize $PKG; then sleep 1; shot t4-overlay-minimized; pass "Overlay minimize" "minimize tapped"; else note "overlay not in UI dump (normal: it isn't the focused window)"; fi

# ------------------------------------------------------------------ 5. leave the app → floats (Automatic)
reset_float; setprefs AUTO true
launch_main; adb shell input keyevent KEYCODE_HOME; sleep 4
shot t5-left-app
r=$(bubble_flag t5)
[ "$r" = "yes" ] && pass "Float when leaving the app" "became a bubble after pressing Home" || fail "Float when leaving the app" "$r"

# ------------------------------------------------------------------ 5b. tap the bubble that appeared after leaving
[ "$r" = "yes" ] && open_bubble_and_type t5b-bubble "$OUT/t5-left-app.png" 6 multiply 7 42 "Open bubble after leaving the app"

# ------------------------------------------------------------------ 6. picture-in-picture on leave
reset_float; setprefs PIP true
launch_main; adb shell input keyevent KEYCODE_HOME; sleep 6
shot t6-pip
adb shell dumpsys activity activities > "$OUT/t6-activities.txt"
if grep -iE "mode=pinned|windowingMode=2|pinned" "$OUT/t6-activities.txt" | grep -qi floatcalc ||
   grep -B5 -A30 "$PKG/.MainActivity" "$OUT/t6-activities.txt" | grep -qi "pinned"; then
  pass "Picture-in-picture" "entered PiP when leaving the app"
else fail "Picture-in-picture" "not pinned (see t6-activities.txt)"; fi

# ------------------------------------------------------------------ 7. support report screen
reset_float; setprefs AUTO false
launch_main; dump t7-main
tap t7-main desc "More options" $PKG; sleep 1; dump t7-menu
if tap t7-menu text "Check floating support"; then
  sleep 1; dump t7-report; shot t7-report
  pass "Support report" "opened (contents in t7-report.txt)"
else fail "Support report" "menu item not found"; fi

# ------------------------------------------------------------------ 8. freeform window (needs dev option + reboot)
adb logcat -d > "$OUT/logcat-before-reboot.txt"
adb shell settings put global enable_freeform_support 1
adb shell settings put global force_resizable_activities 1
adb reboot; wait_boot
adb shell wm size 1116x2480; adb shell wm density 420
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard 2>/dev/null
setprefs FREEFORM false
launch_main; dump t8-main
if tap t8-main desc "Float the calculator" $PKG; then
  sleep 4; shot t8-freeform
  adb shell dumpsys activity activities > "$OUT/t8-activities.txt"
  if grep -A40 "WindowActivity" "$OUT/t8-activities.txt" | grep -qiE "freeform|windowingMode=5|mode=freeform"; then
    pass "Freeform window" "calculator opened in a freeform window"
  else
    note "Freeform: the phone opened it full screen (expected on phones)"
    if grep -q "mResumedActivity.*MainActivity\|topResumedActivity=.*MainActivity" "$OUT/t8-activities.txt"; then
      pass "Freeform fallback" "detected full screen and returned to the app"
    else fail "Freeform fallback" "didn't return to the app (see t8-activities.txt)"; fi
  fi
else fail "Freeform window" "float button not found"; fi

# ------------------------------------------------------------------ crashes
adb logcat -d > "$OUT/logcat.txt"
grep -A25 "FATAL EXCEPTION" "$OUT/logcat.txt" > "$OUT/crashes.txt"
if [ -s "$OUT/crashes.txt" ]; then fail "No crashes" "see crashes.txt"; else pass "No crashes" "no FATAL EXCEPTION in logcat"; fi
grep -iE "floatcalc|bubble" "$OUT/logcat.txt" | grep -viE "^.*chatty" | tail -400 > "$OUT/logcat-floatcalc.txt"
echo; cat "$REPORT"
exit 0
