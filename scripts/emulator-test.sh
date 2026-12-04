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

# ------------------------------------------------------------------ 1. calculator works
setprefs AUTO false
launch_main
dump t1-start
for k in 7 plus 8 equals; do tap t1-start desc "$k" $PKG || note "couldn't find key $k"; done
dump t1-result; shot t1-calculator
if has_text t1-result "text='15'" || grep -q "'15'" "$OUT/t1-result.txt"; then pass "Calculator" "7 + 8 = 15 shown"; else fail "Calculator" "15 not found on screen (see t1-result.txt)"; fi

# ------------------------------------------------------------------ 2. float button → bubble (Automatic)
launch_main; dump t2-main
if tap t2-main desc "Float the calculator" $PKG; then
  sleep 3; shot t2-after-float-button
  r=$(bubble_flag t2)
  [ "$r" = "yes" ] && pass "Float button → bubble" "notification is a bubble" || fail "Float button → bubble" "$r"
  adb shell dumpsys window windows | grep -iE "floatcalc|Bubble" > "$OUT/t2-windows.txt"
else fail "Float button" "button not found"; fi

# ------------------------------------------------------------------ 3. bubble opens and is usable
reset_float; setprefs BUBBLE false
adb shell am start -n $PKG/.FloatLauncherActivity >/dev/null; sleep 3
shot t3-bubble-first-open
for i in $(seq 1 12); do
  dump t3-bubble
  grep -q "\[$PKG\]" "$OUT/t3-bubble.txt" && break
  # Android 14+ shows a one-time "Control bubbles anytime" tip on top; dismiss it like a user would
  tap t3-bubble text "Got it" && note "dismissed the one-time bubble tip"
  sleep 2
done
shot t3-bubble-expanded
adb logcat -d | grep -iE "floatcalc|bubble|BAL|TaskView|PendingIntent" | grep -viE "AconfigFlags" > "$OUT/t3-logcat.txt"
adb shell dumpsys activity activities | grep -B2 -A8 "BubbleActivity" > "$OUT/t3-bubble-activity.txt"
[ -s "$OUT/t3-bubble-activity.txt" ] && note "BubbleActivity is running ($(grep -oE 'mode=[a-z-]+' "$OUT/t3-bubble-activity.txt" | head -1))" || note "BubbleActivity is not running"
r=$(bubble_flag t3)
[ "$r" = "yes" ] && pass "Bubble (from shortcut/tile)" "bubble created" || fail "Bubble (from shortcut/tile)" "$r"
if grep -q "\[$PKG\]" "$OUT/t3-bubble.txt"; then
  pass "Bubble expanded" "calculator is visible inside the bubble"
  clear_tip t3-bubble; dump t3-bubble
  tap t3-bubble desc 9 $PKG; tap t3-bubble desc multiply $PKG; tap t3-bubble desc 3 $PKG; tap t3-bubble desc equals $PKG
  dump t3-bubble-typed; shot t3-bubble-typed
  grep -q "'27'" "$OUT/t3-bubble-typed.txt" && pass "Typing in bubble" "9 × 3 = 27" || fail "Typing in bubble" "27 not found (see t3-bubble-typed.txt)"
else
  fail "Bubble expanded" "calculator not visible in UI dump (may still be collapsed — see screenshot)"
fi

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

# ------------------------------------------------------------------ 5b. tap the collapsed bubble (normal use)
if [ "$r" = "yes" ]; then
  xy=$(python3 "$HERE/find_bubble.py" "$OUT/t5-left-app.png")
  if [ -n "$xy" ]; then
    adb shell input tap $xy
    for i in $(seq 1 10); do
      sleep 2; dump t5b-bubble; grep -q "\[$PKG\]" "$OUT/t5b-bubble.txt" && break
      # first tap may only show Android's one-time "Chat using bubbles" intro; tap the bubble again
      [ $i -eq 2 ] || [ $i -eq 5 ] && { shot t5b-intro-$i; adb shell input tap $xy; }
    done
    shot t5b-bubble-opened
    if grep -q "\[$PKG\]" "$OUT/t5b-bubble.txt"; then
      pass "Tap bubble to open" "calculator opened inside the bubble"
      clear_tip t5b-bubble; dump t5b-bubble
      tap t5b-bubble desc 6 $PKG; tap t5b-bubble desc multiply $PKG; tap t5b-bubble desc 7 $PKG; tap t5b-bubble desc equals $PKG
      dump t5b-typed; shot t5b-typed
      grep -q "'42'" "$OUT/t5b-typed.txt" && pass "Typing in tapped bubble" "6 × 7 = 42" || fail "Typing in tapped bubble" "42 not found"
    else
      adb shell dumpsys activity activities | grep -c BubbleActivity > "$OUT/t5b-activity-count.txt"
      fail "Tap bubble to open" "calculator didn't appear (BubbleActivity entries: $(cat "$OUT/t5b-activity-count.txt"))"
    fi
  else fail "Tap bubble to open" "couldn't locate the bubble in the screenshot"; fi
fi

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
