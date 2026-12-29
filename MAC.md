# Installing and updating CricLabs from a Mac

The Mac helper is [CricLabs-Phone.command](CricLabs-Phone.command) in this folder. The Android app needs no internet connection. Installation works over USB.

## First connection

1. On the phone, open Settings → About phone and tap **Build number** seven times if Developer options is hidden. The menu location varies by manufacturer.
2. In Developer options enable **USB debugging**. Use a USB data cable, unlock the phone and approve the debugging prompt for your own Mac. Turn debugging off again when you finish testing.
3. Finish any active CricLabs session. Double-click **CricLabs-Phone.command** on the Mac. If Finder does not run it, open Terminal in the NetPractice folder and run `bash CricLabs-Phone.command`.
4. Choose **1** to install the supplied 0.23.0 APK. The APK belongs beside the NetPractice folder. Camera and microphone permissions are requested on the phone when needed.

Android Studio and Platform-Tools are already available on the development Mac used for this build. A different Mac needs Platform-Tools to install an APK. See [Android's physical device guide](https://developer.android.com/studio/run/device) and [ADB reference](https://developer.android.com/tools/adb).

## After practice

Changing a result or shot through the app saves on the phone. No build is needed. To request a code change, note the phone model, camera setting, mode, what you expected and what happened. For example, “Automatic, Machine, 30 fps, 12 balls, 8 clips, two duplicates after a loud bounce.” Include the approximate contact time and agreed shot label when available. Nothing is sent automatically.

After editing the local source, finish the session, reconnect the same phone and choose **2**. The helper runs the offline tests, builds a locally signed APK, checks permissions, updates the existing application with `adb install -r` and opens CricLabs. A failed test stops the update. Choose **3** for a test and build without a phone. Use option 2 again for subsequent code changes. Option 1 always installs the original supplied APK.

From Terminal in this folder the equivalent commands are

```bash
bash CricLabs-Phone.command install
bash CricLabs-Phone.command update
bash CricLabs-Phone.command build
```

The default target is a single USB phone. For several devices, run `"$HOME/Library/Android/sdk/platform-tools/adb" devices -l` and set `ANDROID_SERIAL` to the desired serial for the command. If it says unauthorized, unlock the phone and check for its approval prompt. A charge-only cable cannot carry ADB data.

## Protect the installation

Keep the original project and its local signing key together with a secure private backup. On the original Mac the earlier test key is at `../../work/build/local-test.jks` relative to this project. The helper reuses that key in the original workspace. The source ZIP deliberately excludes it. A relocated project can use the same test key by setting `CRICLABS_KEYSTORE` to its absolute path. A fresh standalone build creates a different local key if none is supplied. The bundled script uses a development key and test credentials. Use a proper release signing setup before public distribution.

Keep using the same package and signing key for updates. A default Android Studio debug build can use a different signer. If Android reports a signature mismatch or version downgrade, keep the existing app installed and restore the matching key or newer version. Uninstalling or clearing storage can erase your local sessions. The installer never uninstalls the app or forces a downgrade. See [Android signing guidance](https://developer.android.com/studio/publish/app-signing).

For local toolchain prerequisites and SDK version overrides, see [Build without downloading dependencies](README.md#build-without-downloading-dependencies).
