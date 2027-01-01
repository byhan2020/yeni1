# G501 Input Capture Test 0.2

This is a diagnostic source project for Android 11 + Magisk.

## Important fix in 0.2
The previous package expected native helper assets that were not actually built into the APK. This version builds the native helper for both `arm64-v8a` and `armeabi-v7a` before Android's `preBuild`, then copies the binaries into app assets.

## Requirements
- JDK 17
- Android SDK (platform 35)
- Android NDK 27.2.12479018
- Gradle 8.9
- Set `ANDROID_NDK_HOME` to the NDK folder.

## Build on Windows
Open PowerShell in the project directory and set:
```powershell
$env:ANDROID_NDK_HOME="$env:LOCALAPPDATA\Android\Sdk\ndk\27.2.12479018"
```
Then run:
```powershell
gradle assembleDebug
```
The APK will be at:
`app\build\outputs\apk\debug\app-debug.apk`

## GitHub Actions
Push this project to a GitHub repository. The workflow builds the native helper for both ABIs, then builds the APK and uploads it as an Actions artifact.

## Test
1. Connect the mouse through OTG.
2. Press "Root kontrolü ve mouse cihazlarını tara" and approve Magisk.
3. Check the reported event nodes.
4. Press "Mouse olaylarını yakala".
5. Test movement, left/right/middle click, and wheel.
6. Press stop and verify the Android pointer works again.

## Safety / known limitations
- This is not the Bluetooth bridge yet.
- `EVIOCGRAB` grabs only the selected Linux input event node. Some Android devices expose mouse pointer and buttons on separate event nodes. If that happens, this version's log will reveal it and we will add a safe multi-node selection.
- The touchscreen is not intentionally grabbed.
- Closing the helper releases the kernel grab when its file descriptor closes.
- Vendor SELinux policy may still deny access; the app prints the actual native error. Do not disable SELinux globally.

### 0.3 build fix
The native helper uses C++ standard-library types (`std::string` and `std::vector`),
so `Application.mk` selects `APP_STL := c++_static`. Do not set `APP_STL := none`;
that disables the C++ runtime headers and causes errors such as `cstdio file not found`.
