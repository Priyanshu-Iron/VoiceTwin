# Development setup (Windows)

Tested on Windows 11 (x86_64), 2026-12-10.

## JDK
```powershell
winget install --id EclipseAdoptium.Temurin.17.JDK -e
# JAVA_HOME (user) = C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot
```

## Android SDK (command-line only, no Android Studio)
1. Download `commandlinetools-win-17093898_latest.zip` from
   `https://dl.google.com/android/repository/`.
   - sha1 `967ec3b35648fec8bb5720e2745b04073767a1ce`, as listed in `repository2-3.xml`.
   - sha256 `38b020bc7228564ced7ca5657410569f2528e1a64d4987d9a3eb5ca19c2fdf4a`.
2. Extract so that `D:\Android\Sdk\cmdline-tools\latest\bin\sdkmanager.bat` exists.
3. User environment:
   - `ANDROID_HOME=D:\Android\Sdk`.
   - Add to PATH: `%JAVA_HOME%\bin`, `D:\Android\Sdk\platform-tools`, `D:\Android\Sdk\emulator`, `D:\Android\Sdk\cmdline-tools\latest\bin`.
4. Install the packages:
   - The new `sdkmanager` (a wrapper around the `android` CLI) takes **`/`-separated** package ids. The old `;` form only works for some packages.
   - Licences no longer need a separate accept step.
   ```bash
   sdkmanager --sdk_root='D:\Android\Sdk' platform-tools emulator
   sdkmanager --sdk_root='D:\Android\Sdk' "platforms/android-37.0" "platforms/android-36" \
       "build-tools/37.0.0" "system-images/android-36/google_apis/x86_64"
   ```

## Emulator
```bash
echo no | avdmanager create avd -n vt_api36 -k "system-images;android-36;google_apis;x86_64" -d pixel_7
emulator -accel-check          # expect: WHPX ... is installed and usable
emulator -avd vt_api36 -no-snapshot-save -no-boot-anim -gpu swiftshader_indirect &
adb wait-for-device && adb shell getprop sys.boot_completed   # -> 1
```
- If acceleration is unavailable, enable **Windows Hypervisor Platform** in Windows Features and reboot.
- API 36 (Android 16) is used because it matches the Moto Edge 70.

## Python tools (`tools/`)
```powershell
python -m venv tools\.venv
tools\.venv\Scripts\python.exe -m pip install -r tools\requirements.txt
tools\.venv\Scripts\hf.exe auth login        # only for gated packs; run in your own terminal
tools\.venv\Scripts\python.exe -I tools\fetch.py zipvoice-en vocos-24k lexicon-en-us ...
```
- Downloads go to `tools/.cache/` (git-ignored).
- Your own voice recordings go in `tools/spike/ref/` (git-ignored).

## Native libraries (sherpa-onnx + ONNX Runtime)
- `tools/.venv/Scripts/python.exe -I tools/fetch_sherpa_aar.py` vendors
  `sherpa-onnx-static-link-onnxruntime-2.0.4.aar` into `third_party/m2/`, a local Maven repo listed in `settings.gradle.kts`.
  - The SHA-256 is pinned in the script and matches the digest GitHub publishes for the asset.
  - Run this once before the first Gradle build.
- The AAR ships its Kotlin API (`com.k2fsa.sherpa.onnx.*`).
  - On arm64 and x86_64, ONNX Runtime is linked **statically** into `libsherpa-onnx-jni.so`, so it coexists with `onnxruntime-android`'s `libonnxruntime.so`. This is proven by `:core:native` `CoexistenceTest`.
  - Only the 32-bit x86 ABI ships a dynamic `libonnxruntime.so`. That clashes with the one from `onnxruntime-android`, so the convention plugins exclude `lib/x86/**` and `lib/armeabi-v7a/**`. Those ABIs are not shipped anyway.
