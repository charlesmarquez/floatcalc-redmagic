# Float Calc

An Android calculator with a floating window that stays on top of other apps and games. Built for RedMagic OS, works on any Android 8.0+ phone.

## Get the APK

Every push builds the app automatically. Open the **Actions** tab, pick the latest **Build APK** run, and download **FloatCalc-apk** from the Artifacts section. Unzip it and install the `.apk` on your phone (allow installs from unknown sources when asked).

To build it yourself: open the folder in Android Studio and choose **Build → Build APK(s)**, or run `./gradlew assembleRelease`.

## Floating window (uses RedMagic OS's own window system)

Float Calc has no floating button of its own. It is a normal resizable Android app, so the OS window features pick it up:

- **Small window / floating window**: open it from the RedMagic sidebar, Game Space, Recents or the Small Window toggle like any other app. The keypad resizes to fit and stays fully usable. Resizing never restarts the app or loses what you typed.
- **Split screen**: works at any split size.
- **Picture-in-picture**: swipe Home while it's open and the OS shrinks it to a PiP window showing your current result. Android doesn't let you tap into PiP windows on phones, so tap it and choose expand to keep calculating. Turn this off in the app's ⋮ menu or under Settings → Apps → Special app access → Picture-in-picture.

No special permissions are needed.

## Calculator

Exact decimal maths (0.1 + 0.2 = 0.3), brackets, phone-style percent (200 + 10% = 220), live result preview, long-press the result to copy it.

## Project

Kotlin, no external libraries. Calculator logic is in `CalculatorEngine.kt` / `CalculatorInput.kt` with unit tests in `app/src/test`. Window handling (resizing, picture-in-picture) is in `MainActivity.kt`.
