# Float Calc

An Android calculator with a floating window that stays on top of other apps and games. Built for RedMagic OS, works on any Android 8.0+ phone.

## Get the APK

Every push builds the app automatically. Open the **Actions** tab, pick the latest **Build APK** run, and download **FloatCalc-apk** from the Artifacts section. Unzip it and install the `.apk` on your phone (allow installs from unknown sources when asked).

To build it yourself: open the folder in Android Studio and choose **Build → Build APK(s)**, or run `./gradlew assembleRelease`.

## Floating window

- Tap the window icon at the top right of the app to float the calculator
- Drag the title bar to move it; drag the bottom-right corner to resize
- **—** shrinks it to a bubble that snaps to the screen edge; tap the bubble to restore
- Transparency button cycles 100% / 85% / 65%
- Position, size and your current calculation are remembered

Other ways to open it: long-press the app icon → **Floating calc**, or add the **Float Calc** Quick Settings tile.

The first time, Android asks for **Display over other apps** (on RedMagic this may be called "Floating window"). If the window disappears while gaming, use **⋮ → Keep running in background**, and set the app's battery usage to Unrestricted in system settings.

## Calculator

Exact decimal maths (0.1 + 0.2 = 0.3), brackets, phone-style percent (200 + 10% = 220), live result preview, long-press the result to copy it.

## Project

Kotlin, no external libraries. Calculator logic is in `CalculatorEngine.kt` / `CalculatorInput.kt` with unit tests in `app/src/test`. The floating window is `FloatingCalculatorService.kt`.
