# Install and enable DBoard

## Keep models when updating

For the current development version, follow the [build guide](building.md).
Install the update over the existing app with the same signing key and
package ID. Debug keys can differ between machines. If Android rejects
an update, keep the existing installation and check the signing key.
Uninstalling or clearing storage deletes models, words and settings.

If your installed version offers **Save offline copy**, save each pack
before a reinstall or phone change. Keep the files in local device
storage. They contain only models. See [saving and restoring][copy].

The [offline APK][offline] can reuse installed packs or restore saved
copies. Sign it with the original key before installing the update.
It has no download controls. On either build wait for the storage
check to finish before deciding a model is missing.

[copy]: features/model-management.md#keep-an-offline-copy
[offline]: building.md#apk-without-internet-permission

## Earlier signed test release

Use `build/compact/DBoard-0.1.3.apk` on Android 9 or later with
an ARM64 or x86-64 CPU. This test release is signed with the same
development key as 0.1.2. Open the APK on your phone and
tap Install or Update. Alternatively, with USB debugging enabled, run

    adb install -r build/compact/DBoard-0.1.3.apk

You can check the APK from the repository root with

    (cd build/compact && sha256sum -c SHA256SUMS)

Update in place to retain your models, words and settings. If you hit
the previous keyboard switching crash, select your other keyboard first,
install this update, then reselect DBoard. Avoid clearing app storage.
Android unpacks the native libraries during installation. Allow extra
free space beyond the APK size.

The single APK requests internet access for downloads you initiate.
This applies to upgrades from both 0.1.1 packages. See
[privacy](privacy.md) before using the keyboard for sensitive input.

## Enable the keyboard

1. Open DBoard. Tap Enable DBoard and turn it on in Android settings.
2. Return to DBoard and tap Choose keyboard. Select DBoard.
3. Open a note to try English (UK) typing. If Android changes your
   default input method on update, reselect DBoard.
4. In **DBoard → Local models**, install English swipe and a voice
   model. Use [offline copies][copy] or, with the standard APK,
   download the packs. Parakeet Ultra is recommended. Each
   download needs confirmation. Allow notifications to track progress
   in other apps, or check Local models at any time. See [setup][packs].
5. Tap the microphone to start dictation and grant microphone access
   when prompted. Recognition runs locally.

Dark is the default. For Light or Follow system, open **Keyboard →
Theme**. Upgrading keeps any theme you already saved.

[packs]: features/model-management.md

## Keyboard selection with ADB

For an emulator or dedicated test phone, the equivalent setup is

    adb shell ime enable org.dboard/.Board
    adb shell ime set org.dboard/.Board
    adb shell settings put secure show_ime_with_hard_keyboard 1

To switch back, select another keyboard in Android's picker. Uninstalling
DBoard clears its private settings, dictionary and installed models.
