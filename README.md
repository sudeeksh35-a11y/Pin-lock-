# PIN Launcher (Realme Pad 2)

1. Open this folder in Android Studio (File > Open). Let Gradle sync.
2. In MainActivity.kt edit ALLOWED_LABELS (3rd app = your choice).
3. Run on the tablet (USB debugging on) or Build > Build APK(s) and install it.
4. Press Home on the tablet > choose "PIN Launcher" > "Always".
   First open asks you to create a PIN.

## Stronger lock (optional, one time)
Remove all accounts (Google etc.) from the tablet, then on a PC:
  adb shell dpm set-device-owner com.example.pinlauncher/.AdminReceiver
Reopen the app: it now runs in lock-task mode (no gestures/notifications,
only your 3 apps). Escape: unlock, then long-press the "Lock" button for Settings.
To remove device-owner later you must factory reset, so test the app first.
