# Testing

See [building](building.md) for the required SDK and native toolchains.

    ./gradlew testDebugUnitTest assembleDebug assembleRelease lint
    ./gradlew connectedDebugAndroidTest
    ctest --test-dir build/host --output-on-failure

Use the matching release and debug APKs from build/outputs/apk.
Verify permissions on each APK with the installed SDK.

    BT=$ANDROID_HOME/build-tools/35.0.0
    "$BT/apksigner" verify build/outputs/apk/debug/*.apk
    for apk in build/outputs/apk/*/*.apk
    do
        "$BT/aapt" dump permissions "$apk"
    done

The wrapper, Android Gradle plugin, debug, unsigned release, JVM tests
and lint were exercised during migration. The manifest gate caught
network permissions in a trial ONNX AAR. With ONNX Runtime 1.28.0
and voice input enabled the only allowed application permission is
RECORD_AUDIO. The Android runner APK has its own permissions. Inspect
the installable keyboard separately.

The Kotlin tests cover URL examples and archive validation, unexpected
paths, expansion limits, corruption, storage and recovery. Host native
tests exercise GB and US dictionary data. Use the [benchmarks](benchmarks.md)
instructions to run optional tests against real model files.

## Device checks

The Android 11 x86_64 AOSP image booted with the SDK emulator using
software CPU emulation. KVM was unavailable. The original debug APK
installed, Android listed, enabled and selected org.dboard/.Board, and
Search settings showed the keyboard. System UI timed out during initial
startup. A retry after package registration succeeded. This emulator
cannot provide representative phone timings.

Test clipboard copy from an unrelated app, standard paste in a second
app, sensitive clips, rapid updates and independent preferences.
Check both orientations, selection replacement, field switching,
audio permission denial, interruption, memory pressure and restart.
Physical ARM64 microphone, haptics and sustained typing checks remain.

## Android 11 cross-application checks

Use the AOSP API 30 x86_64 emulator at 720 × 1440, 320 dpi. The test
editor installs as a separate app, with its own UID and standard
Android paste. It is absent from DBoard's APK. Set DBoard as default,
then use

    ./gradlew :fixture:installDebug
    adb shell am start -n org.dboard.fixture/.EditorActivity

Tap Copy, wait for delivery, then Paste. This copied a YouTube link
with si=tracking and t=45. Android paste returned the cleaned URL
with t=45 alone. Clear the editor and repeat with Sensitive. The
pasted value then retained both fields. History was off throughout.
There are no OEM results. See the [clipboard image](images/clipboard.png).

The separate application avoids reliance on the target process for
Kotlin classes. A test activity started standalone from instrumentation
failed because that APK expected the target runtime. Use the fixture.

Initial device inspection found missing dictionary results. APK
inspection showed aapt had removed the .gz suffix and decompressed
the files. They now use .gzip with noCompress. The package audit checks
byte identity for every declared dictionary and the exact permission
and native library sets. Debug APK, CTest and JVM checks passed after
the fix. Recheck the corrected Android input path with the fixture.

## Instrumentation with a real model

Use a dedicated test profile. Install both debug APKs and follow
[the import procedure](features/model-management.md) for SWIPE.zip.
Do this after any Gradle connected tests, which can uninstall the target.

    ./gradlew :assembleDebug :assembleDebugAndroidTest
    adb install -r -t build/outputs/apk/debug/DBoard-debug.apk
    adb install -r -t build/outputs/apk/androidTest/debug/*.apk
    runner=androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -r -e swipe required org.dboard.test/$runner

The API 30 emulator passed all five integration cases in 144.4 seconds
using the corrected debug APK. The required argument makes missing
swipe files fail. The neural smoke test recognises 32 held-out-from-
training development traces with blank context and exercises personal
trie switching. It is separate from the full test split measurements.
Other cases exercise the installed VAD and native language libraries,
permission and backup policy, clip type checks and a BaseInputConnection.

Return to the test editor. Choose Text and Clear. Tap t, e, h, space,
then backspace. The fixture displayed Teh, corrected to The with a
space and next-word predictions, then restored Teh. Clear and swipe
from t across r to e. The test device inserted Tee with alternatives.
See [typing](images/correction.png) and [swipe](images/swipe.png).

## Recorded speech on Android

After installing a compatible speech model through Local models, use
the same two installed APKs as the swipe test. For example, run

    runner=androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -r -e class org.dboard.DictationTest \
        -e speech TINY org.dboard.test/$runner

Substitute BASE, SMALL, PARAKEET or ULTRA. This uses a test-only
LibriSpeech clip with the real detector, windowing, model validation,
JNI, inference, UI dispatch and stop-on-silence logic. The test checks
one completion, a draft, microphone-source release and recognition of
at least three of five expected words. Its elapsed times include
emulation overhead. The separate microphone permission flow uses
live Android AudioRecord. No PCM enters the release APK.

On API 30 the system document picker imported Whisper tiny.en.
An initial denial revealed that Android returned to DBoard settings.
The permission activity now has no task affinity. Granting permission
returned to the test editor, another mic tap displayed Listening,
then Transcribing, then the QWERTY keyboard without inserting text.
The emulator has no live microphone. [Recording panel](images/voice.png).

ModelStoreTest now covers an interrupted replacement, detecting
same-length corruption after verification and opening swipe while
speech import is held in progress. The latter two tests failed with
the original size-only inventory and global lock. Both now pass.
OnnxModelsTest verifies graph names, types and shapes against both
actual INT8 exports with -PtestModels set to the benchmark model root.

## Fast typing

TypingTest holds the final spelling answer until after the next
separator. The old implementation missed that correction. The new
one corrects while the word, editor and cursor still match. It drops
the result after another tap, unrelated edit, expired deadline, new
selection or closed session. All thirteen TypingTest cases passed.

## Listener and URL regressions

    ./gradlew :testDebugUnitTest --tests '*Clip*' --tests '*Link*'

All 18 tests passed. ClipboardTest reproduced private and expired
URLs entering history via a delayed Android clipboard notification
before the timestamp fix. It checks the fix, missing timestamps,
re-entrancy, setting changes during a write and expiry before paste.
LinksTest includes protected account codes, service-only rules, bare
sharing links and 1,200 seeded repeated-field and idempotence cases.

## Remote editor automation

Use only a dedicated test device or profile with DBoard selected.
These tests replace the system clipboard, inject touches and switch
editor flags. They require the English layout, automatic case and
correction on, and an imported English swipe model for gesture replay.

    ./gradlew :fixture:assembleDebug :fixture:assembleDebugAndroidTest
    adb install -r -t fixture/build/outputs/apk/debug/*.apk
    adb install -r -t fixture/build/outputs/apk/androidTest/debug/*.apk
    adb shell settings put secure show_ime_with_hard_keyboard 1
    runner=androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -r -e liveIme true -e swipe required \
        org.dboard.fixture.test/$runner

Use -e clean disabled when testing with the cleaning preference off.
Without -e liveIme true the tests skip. KeyboardTest runs as the editor,
looks up keys in Android's IME window and sends events through test
automation. The release build has no automation or accessibility service.

Eighteen TypingTest cases passed, including chained predictions,
same-text cursor moves, unreadable contexts and editor hints. VoiceTest
passed all eight cases with the native VAD library available.

## v0.1 alpha verification

On 21 December 2026 the offline Gradle release build passed manifest,
runtime hash, lint vital and APK checks. The release variant is
non-debuggable and signed for evaluation with the local debug key.
Only RECORD_AUDIO is requested. The checks also cover backup flags,
native library names, 16 KiB alignment and dictionary contents.
No model files are bundled. The signed APK passed apksigner v3 and
zipalign verification and installed on the Android 11 x86-64 AOSP
emulator. Its SHA-256 is

`5e29ff8c8a5e35186289effcae2f88325fe1ac8900819335512388b703e7aa45`.

From the project root, check the saved file with

    (cd build/alpha && sha256sum -c DBoard-0.1-alpha.apk.sha256)

Android selected org.dboard/.Board. With the separately imported
English swipe pack, two straight strokes from I to T and I to S
entered “It is” in the other app and showed alternatives. This small
[smoke check](images/alpha-swipe.png) is not an accuracy estimate.
The earlier automated replay of “The” timed out or returned no text.
The first cold model load can outlast the keyboard's timeout under
software emulation. No new accuracy trial is part of the alpha gate.

On the signed APK, tapping T, E and H entered “Teh”. The centre
suggestion was “The”. Space applied that correction and the strip
offered “first”, “town” and “most”. Copy in the separate editor put
`https://youtu.be/abc?si=tracking&t=45` on the clipboard. Android's
standard [paste](images/alpha-paste.png) inserted
`https://youtu.be/abc?t=45` without the sharing identifier.

Earlier in the same development session the debug JVM suite passed
61 tests, including 18 TypingTest cases. Its optional SpeechBenchmark
was skipped. Native CTest passed after the last touch-cost adjustment.
The added KeyboardViewTest compiled but device execution is deferred.
The previous cross-app checks covered password and numeric input,
undo, chained suggestions and sensitive clipboard handling.

Android reference-audio tests exceeded the earlier emulation timeout.
The single-thread retry loaded the tiny model and was stopped for
packaging. Its instrumentation exit reflects a deliberate force-stop.
The emulator has no live microphone. Host results for the engines
do not verify end-to-end recording and insertion on a phone.
See [alpha limits](checklist.md#v01-alpha).
