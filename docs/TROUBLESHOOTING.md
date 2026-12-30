# Troubleshooting (HyperOS 4 / Redmi Note 14 4G)

## Injection fails with SecurityException on HyperOS
Xiaomi/HyperOS devices often block shell-UID `injectInputEvent` unless **USB debugging (Security settings)** is enabled inside Developer Options alongside Wireless Debugging / USB Debugging.

## Floating overlay disappears or service is killed
HyperOS aggressively kills background apps. Open **Settings → Apps → Manage apps → TouchBridge → Battery saver** and select **No restrictions**. Also enable **Autostart** if desired.

## Controller buttons don't register while FC Mobile is open
1. Confirm **TouchBridge Input Service** is enabled in Android Accessibility Settings.
2. Confirm TouchBridge is **not paused** (check the floating bubble or notification).
3. Verify the active **Game** selected in TouchBridge matches the installed FC Mobile package name.

## Joystick feels stuck after disconnecting the gamepad
Open the floating bubble and tap **Pause Mapping** (then **Resume**), which triggers `MappingEngine.releaseAll()` and clears all active touch pointers.

## GitHub Actions build fails
Open the failed run under **Actions** and download the **`TouchBridge-Build-Logs`** artifact containing `gradle-test.log` and `gradle-build.log`.
