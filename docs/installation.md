# Install and enable DBoard

## DBoard v0.1 alpha

Use `build/alpha/DBoard-0.1-alpha.apk` for phone evaluation. It is a
release build signed with a local Android debug key for testing. The
package is org.dboard, version 0.1.0. Future builds need the same
signing key to upgrade without losing settings and imported packs.

    adb install -r build/alpha/DBoard-0.1-alpha.apk

Alternatively transfer the APK to an ARM64 phone running Android 9
or later and open it with Android's installer. If prompted, allow
installs from that file manager and revoke that access afterwards.
Review Android's keyboard warning. Input methods can see text sent
to them. Try the alpha in a note with non-sensitive text first.

1. Open DBoard. Choose Enable DBoard and turn it on in Android settings.
2. Return to the launcher and choose DBoard in Choose keyboard.
3. Open a message or note. English (UK) typing works immediately.
4. Import [optional models](features/model-management.md) for swipe
   and voice input. Grant microphone permission only when dictating.

## Optional packs for this alpha

The prepared files are separate from the app and its source patch.
Transfer only the files you want. Keep the archives zipped.

    adb push build/models/SWIPE.zip /sdcard/Download/
    adb push build/models/ggml-tiny.en.bin /sdcard/Download/

Open **DBoard → Local models**. Tap **Import model** for the matching
model, then select the transferred file in Downloads. Let validation
finish. Select **English swipe** for SWIPE.zip. Whisper tiny.en is the
smallest prepared speech pack. Optional PARAKEET.zip and ULTRA.zip
require more space. Select a speech engine in **Voice input**.
The app cannot download files. See [model sources and licences][packs]
to prepare another copy. See [testing](testing.md) for alpha limits.

[packs]: features/model-management.md

## Keyboard selection with ADB

For an emulator or dedicated test phone, the equivalent setup is

    adb shell ime enable org.dboard/.Board
    adb shell ime set org.dboard/.Board
    adb shell settings put secure show_ime_with_hard_keyboard 1

To switch back, select another keyboard in Android's picker. Removing
the app clears its private settings, dictionary and imported copies.
