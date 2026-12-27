# DBoard

DBoard is a GPLv3 Android keyboard by Dense Analysis for British and
American English. Type with local correction and predictions, edit with
gestures, pick emoji and clean tracking parameters from copied links.
Word learning and recent emoji are on by default and stay on your
device. Turn them off in [Typing](docs/configuration.md). Clipboard
history is opt-in. Recognition runs locally. The standard APK uses
Internet access only for model downloads you request. The optional
[offline build][offline] omits Internet permission.

Swipe typing and dictation need [separate models][packs]. Swipe uses
the FUTO Swipe Model, powered by FUTO Swipe technology. Dictation uses
Parakeet Ultra or Whisper small.en on the CPU. You can use
ordinary typing without installing any models.

## Try it

Use an ARM64 Android 9+ device or x86-64 emulator. See the
[installation guide](docs/installation.md) for the previous signed
0.1.3 APK. To build the 0.2.2 alpha from source, follow the
[SDK setup](docs/building.md) and run

    ./gradlew :assembleDebug
    adb install -r build/outputs/apk/debug/DBoard-debug.apk

Open DBoard, enable the keyboard and select it in Android's picker.
Choose Local models for downloads and Keyboard → Theme for dark mode.
See [installation](docs/installation.md) for details. This is a
development build. Check [verification and limits](docs/testing.md)
before using it for sensitive input. Link cleaning changes the system
clipboard by default. You can turn it off under Clipboard.

[Guides](docs/README.md) · [Features](docs/features.md) ·
[Privacy](docs/privacy.md) · [Measurements](docs/benchmarks.md) ·
[Licence](LICENSE) · [Notices](THIRD_PARTY_NOTICES.md)

[packs]: docs/features/model-management.md
[offline]: docs/building.md#apk-without-internet-permission
