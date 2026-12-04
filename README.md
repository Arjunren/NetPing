# NetPing

NetPing is a dark-mode Android network signal analyzer by **Arjunren Von**. It uses Kotlin and Jetpack Compose and supports Android 8.0 (API 26) and later.

Released under the [MIT License](LICENSE).

## Build and install

1. Open this folder as a project in Android Studio. In SDK Manager, install **Android SDK Platform 35**, **Android SDK Build-Tools 35.0.0**, and **Android SDK Platform-Tools**. Set the Gradle JDK to **JDK 17**.
2. Build the debug APK with **Build → Build App Bundle(s) / APK(s) → Build APK(s)** or run the included Gradle wrapper from the project root.

   **Windows**

   ```powershell
   .\gradlew.bat :app:assembleDebug
   ```

   **macOS / Linux**

   ```sh
   sh ./gradlew :app:assembleDebug
   ```

3. The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Enable USB debugging, connect an Android device, then click **Run** in Android Studio or use the Android SDK’s `adb` from the command line.

   ```sh
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

   You can also copy the APK to the phone and open it in the Files app to install it. Android may ask you to allow installs from that app.

   For command-line builds, set `JAVA_HOME` to the JDK 17 installation and `ANDROID_HOME` to the Android SDK. The first build requires access to Gradle and the dependency repositories.

## Use NetPing

- Press **TEST** to sample the active network and start GPS and internet measurements. With precise location granted, NetPing uses the first accurate GPS fix after TEST as the starting point. The distance sums movement between accepted fixes along the route. The tracker skips gaps and implausible jumps. Small movements within GPS uncertainty can make the distance shorter than the actual route.
- Press **STOP** to freeze the result. Completed results are saved locally to **History**. The screen also freezes and saves the current test when NetPing leaves the foreground. Rotation keeps the test running.
- Android controls which Wi-Fi and cellular details apps can read. Precise location and enabled Location services may be needed for the Wi-Fi name and access point address. Grant phone permission from **Mobile network details** to improve access to cellular technology and signal. Choose to continue with the measurements available on the device.
- On validated internet connections, NetPing tests the active route using [Cloudflare’s HTTPS measurement endpoints](https://github.com/cloudflare/speedtest/blob/main/README.md). A round uses a short burst of HTTPS latency probes, a 4 MB download, and a 1 MB upload, followed by a 20-second pause. Speeds describe those transfers and include HTTPS request timing. Jitter is the mean absolute difference between adjacent successful latency probes within a round. Packet loss is shown as **Unavailable** because the HTTPS test does not measure individual packet loss.
- The dashboard shows radio signal in dBm separately from internet performance. When the active network or cellular technology changes, the summary uses the latest connected segment for network figures and the full test for GPS and elapsed time.
- GPS positions are held in memory for the dashboard. History stores total distance, network identity, and test statistics on the device. Internet measurements send test traffic to Cloudflare.

## Verify on an Android device

1. Connect to Wi-Fi, open NetPing, and start a test. Confirm that signal readings appear when Android exposes them. Allow precise location and walk outdoors after the first fix. Confirm that the location and accumulated distance update.
2. Leave the test running until download, upload, and HTTPS latency appear. Press STOP and verify the frozen duration, distance, and summary. Relaunch the app and open History to verify the saved result.
3. Repeat on mobile data and grant the optional phone permission. During a test, switch between Wi-Fi and mobile data or enable airplane mode. Confirm that the displayed network changes and unavailable values are distinguished from zero.
4. Repeat with Location disabled or permission denied. Confirm that the rest of the test can run while GPS distance is unavailable and that NetPing explains the missing location access.
