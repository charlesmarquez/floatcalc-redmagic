# Float Calc emulator test — Android API 33

- ✅ **Install** — APK installed

- ✅ **Calculator** — 7 + 8 = 15 shown
- ✅ **Clean bubble: tap to open** — calculator opened inside the bubble
- ✅ **Typing in the bubble** — 4 plus 5 = 9
- ✅ **Float button → bubble** — notification is a bubble
- ✅ **Shortcut/tile → bubble** — bubble created
- ✅ **Open bubble from shortcut** — calculator opened inside the bubble
- ✅ **Typing in the bubble** — 9 multiply 3 = 27
- ✅ **Overlay window** — overlay window is on screen
  - overlay not in UI dump (normal: it isn't the focused window)
- ✅ **Float when leaving the app** — became a bubble after pressing Home
- ✅ **Open bubble after leaving the app** — calculator opened inside the bubble
- ✅ **Typing in the bubble** — 6 multiply 7 = 42
- ✅ **Picture-in-picture** — entered PiP when leaving the app
- ✅ **Support report** — opened (contents in t7-report.txt)
  - Freeform: the phone opened it full screen (expected on phones)
- ✅ **Freeform fallback** — detected full screen and returned to the app
- ✅ **No crashes** — no FATAL EXCEPTION in logcat
