# Float Calc

An Android calculator with a floating window that stays on top of other apps and games. Built for RedMagic OS, works on any Android 8.0+ phone.

## Get the APK

Every push builds the app automatically. Open the **Actions** tab, pick the latest **Build APK** run, and download **FloatCalc-apk** from the Artifacts section. Unzip it and install the `.apk` on your phone (allow installs from unknown sources when asked).

To build it yourself: open the folder in Android Studio and choose **Build → Build APK(s)**, or run `./gradlew assembleRelease`.

## Floating on RedMagic OS

RedMagic's own small window only opens apps on a built-in RedMagic list, and apps can't add themselves to it (removing that limit takes root plus an LSPosed module). So Float Calc floats in other ways. Pick one under **⋮ → Floating method**:

| Method | What it is | Keypad usable? | Needs |
|---|---|---|---|
| **Automatic** (default) | Bubble if allowed, otherwise overlay | ✓ | — |
| **Bubble** | Android's own floating window, drawn by the OS. Not gated by RedMagic's list | ✓ | Android 11+, notifications on, bubbles allowed for the app |
| **Overlay** | Float Calc's own floating window: drag, resize, transparency, minimize to a bubble | ✓ | "Display over other apps" |
| **Freeform** (experimental) | Asks Android for a freeform window with `ActivityOptions.setLaunchBounds` | ✓ | Developer options → "Enable freeform windows" + reboot; RedMagic may still block it |
| **Picture-in-picture** | Android PiP showing your current result | ✗ (display only) | PiP allowed for the app |

Ways to float:
- The float button at the top right of the app
- **Float when I leave the app** (on by default): swipe Home and it floats by itself, the way PiP apps do
- Long-press the app icon → **Floating calc**, or the **Float Calc** Quick Settings tile

**⋮ → Check floating support** shows what your phone supports and has a **Test bubble** button. Use **Copy** to share the report.

The app also stays resizable, so it works in split screen, and in RedMagic's small window if RedMagic ever adds it to the list.

## Calculator

Exact decimal maths (0.1 + 0.2 = 0.3), brackets, phone-style percent (200 + 10% = 220), live result preview, long-press the result to copy it.

## Project

Kotlin, no external libraries. Calculator logic is in `CalculatorEngine.kt` / `CalculatorInput.kt` with unit tests in `app/src/test`. Floating methods are in `Floater.kt` (bubble, freeform, support report), `FloatingCalculatorService.kt` (overlay) and `MainActivity.kt` (picture-in-picture, setup prompts).
