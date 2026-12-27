# Testing

## Compare Android keyboards on the same gestures

Use a disposable profile without personal data. Install both keyboards
and the debug fixture and fixture test APKs. Enable English QWERTY,
full-width keys and swipe typing in both keyboards. Install any
required offline language packs. Disconnect the device from networks.
Use public gestures only. Another keyboard has its own data policy.
The editor requests no personalised learning.

Select the first keyboard in Android. Supply its package name. This
example uses DBoard. The test checks the current input method and
finds Q, P and M via accessibility. A floating or split layout, a
missing key label or a mismatched package can invalidate the test.

    ./gradlew :fixture:assembleDebug :fixture:assembleDebugAndroidTest
    t=org.dboard.fixture.SwipeComparisonTest
    runner=androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -e class "$t" -e liveIme true \
        -e compareIme org.dboard org.dboard.fixture.test/$runner

By default, use the 32 public sentence starts in gestures.tsv. This
small sample contains repeated words, unusual names and slow gestures.
For a larger public file, use [the export][export] with `--words`.
Put the TSV in the private debug fixture directory. For example,

    adb shell run-as org.dboard.fixture mkdir -p files
    adb shell -T run-as org.dboard.fixture tee files/public-swipes.tsv \
        < .ignored/words.tsv > /dev/null

Append `-e compareFile true -e compareCount 256` before the test
package in the instrumentation command. Use the exact same file,
limit, orientation and device for both keyboards. Select the second
keyboard manually. Repeat the command with its package name in place
of org.dboard. The test does not switch keyboards.

Some keyboards show the letters but expose no matching accessibility
labels. Take a screenshot on the test profile and measure the centre
of Q, P and M on the full-width alphabetic layout. Pass six integers
in physical screen pixels, with X then Y for each key. For example,
on one 720 × 1440 emulator we used the following extra arguments.

    -e compareKeys 39,986,680,986,572,1188

Measure again for each keyboard and device. The test still checks
the selected package, visible keyboard bounds, key spacing and
editor focus before injecting. Watch a short trial to confirm that
the layout stays in place and glide typing is active.

Only the preceding reference words enter the editor before each
stroke. The fixture scales positions from key centres and replays
the original timing. It checks the full field after a half-second
without changes. Case and trailing spaces do not count. The report
gives a paired sequence of hits (`1`), wrong results (`0`) and
timeouts (`-`). Treat a timeout as a miss. Compare corresponding
positions, counting gains and losses separately. No editor text is
printed. A successful test means the replay ran, independent of score.

These measurements include event delivery and the editor. They omit
corrections, following a mistake and personalised practice. Check for
lost events, long-press popups and timeouts, especially in software
emulation. Repeat on phones with more layouts and participants before
drawing conclusions about everyday use.

[export]:
  technical/typing-evidence.md#compare-the-two-rankings-on-the-same-stroke

## Remote speech input, 27 December 2026

On a disposable Android 11 emulator in aeroplane mode, the selected
DBoard service delivered text across processes to the editor fixture.
The test used recorded speech with a controlled decoder. The editor
showed `Teh short` before Stop. Cancel restored `Teh`. The next attempt
finished as `The short film`, then a tap inserted the next word with a
space. The search and URL tests replaced a selected query once, even
with both microphone suppression hints. A raw connection received one
commit and the number pad had no Dictate button.

Use a dedicated API 29+ profile with the debug app, debug test APK
and fixture installed. Select DBoard, enable correction, install a
voice model and grant microphone permission. Run the following check.

    runner=androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -e class org.dboard.LiveSpeechTest \
        -e liveSpeech true org.dboard.test/$runner

The test replaces capture and decoding only in the instrumented
process. No test input is accepted by the shipped service. A first
run timed out while System UI stalled during model checks. The
isolated rerun passed. Separately, DictationTest processed recorded
audio with the real Parakeet Ultra decoder. Neither check measures
microphone quality or latency on a phone.

The fixture also has an editor that acknowledges composing text
without inserting it. The check waits for the status to switch to
insertion on Stop, then looks for a single finished transcript.

To exercise a real decoder across the same connection, install the
matching Parakeet pack. Use the recorded test clip in place of the
recorder. The test holds capture open until a real draft appears
in the other app, presses Stop, then checks the final transcript.

    adb shell am instrument -w -e class org.dboard.LiveSpeechTest \
        -e liveParakeet ULTRA -e timeoutMinutes 45 org.dboard.test/$runner

The timeout allows for software CPU emulation. Use PARAKEET for v3.
Both tests require the same isolated profile and microphone permission.
They are skipped by default.

### Check the Android recorder separately

Use a disposable Android Studio emulator started with `-no-audio`
and host microphone input disabled. Use the same fixture, model and
permission setup. Only the following explicit opt-in opens AudioRecord.

    t=org.dboard.LiveSpeechTest
    runner=androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -e class "$t" -e liveRecorder true \
        org.dboard.test/$runner

The test presses Dictate, reads at least three frames through Android,
presses Stop and waits for recorder release. It repeats the sequence
to check reuse. It overwrites samples before speech detection. No
transcript should appear. This checks opening, reading and releasing
the emulated recorder. Test audio quality on physical hardware.

### Other receiving apps

With the same recorded input and controlled decoder, a temporary
instrumentation check exercised [Termux 0.118.3][tm] and the Android
11 image's Chromium WebView Browser Tester 83.0.4103.120. Termux
requested TYPE_NULL. Its prompt stayed empty during recording, then
received `short film` once without Enter. In the browser the query
replaced the address once, without navigating. Both checks used
aeroplane mode. The browser was the WebView test shell. YouTube
and Chrome were unavailable. The search fixture exercises the input
flags and selection behaviour independently of a particular app.

[tm]: https://github.com/termux/termux-app/releases/tag/v0.118.3

## Swipe and tap learning, 26 December 2026

The [design notes](technical/typing-plan.md) record the request to
learn from choices and the observation that a person may erase an
unwanted swipe and immediately try again. The [replay results][replay]
include the protocol, model setup, thresholds and remaining mistakes.

After three practice rounds and a profile reload, all 12 synthetic
sentences were correct on both further attempts. With taps alone for
practice, ten passed twice. With variations of public recordings,
190 of 207 passed twice, up from 169 on the previous code. Repeating
a perturbed recording is easier than collecting independent gestures.

The offline Gradle run used the local 0.3.0 tree before the swipe
changes were moved onto the published 0.2.2 base. It passed 156 JVM
tests and skipped five optional checks. The native language test,
Android test compilation, debug and
unsigned release builds and both APK audits passed. Debug lint found
three existing warnings about storage and the launcher icon.
The public recording replay ran separately. The later tests for
learning names and practising by tapping passed in a focused JVM run.
The full build predates those two test additions.

No Android device or emulator was available. On a phone, try erasing
with repeated Backspace and with a word deletion. Repeat the motion,
then try choosing the original and changing fields. Check that private
input and disabled learning leave no new preference. Use invented
text and count corrections without recording messages.

[replay]: technical/typing-evidence.md

## 0.2.2 alpha

Debug and unsigned release builds passed both APK audits. Both
manifests report 0.2.2 with Android version code 8. The debug signature
verified and all 35 assets matched their checksums, including the
updated component notice. Debug lint reported four existing warnings
and no errors.

### Holding Shift

The debug APK audit, both debug builds and both instrumentation builds
passed. Of 129 JVM tests, 125 passed and four opt-in speech and download
tests skipped. TypingTest covered automatic sentence case, spaces,
deletions, accents, predictions, password fields, caps lock and delayed
input. Debug lint passed with four existing app warnings and two fixture
warnings. A stale file handle in an ignored checkout interrupted the first
lint run. The rerun used a clean copy of the tracked working files.

A temporary JVM harness exercised Touch with simulated Android events.
It held Shift past the long-press delay, started the first letter and
varied how six letter presses and seven lifts overlapped. All 110,410
sequences preserved order and case and cleared pressed keys and timers.

All 12 KeyboardViewTest cases passed on an Android 11 emulator. They
included overlapping letters, lifting either finger first, cancelling
touch, changing pages and distinguishing a solo hold from a tap.
The System UI stalled during startup. After dismissing its prompt,
the separate editor test passed. It received `ABCDeFGh` with sentence
case on A, Shift held for BCD, caps lock for FG and normal case on
e and h. Physical devices and TalkBack remain untested.

On a disposable device with the debug app, editor fixture and both test
APKs installed, select DBoard and run

    runner=androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -e class org.dboard.KeyboardViewTest \
        org.dboard.test/$runner
    test=org.dboard.fixture.KeyboardTest#holdShiftForCapitals
    adb shell am instrument -w -e liveIme true -e class "$test" \
        org.dboard.fixture.test/$runner

### Dictation and swipe across fields

TypingTest reproduced blocked recognition in search, email, URL,
password, private and key-only fields. The revised suite also checks
numeric keypad exclusions, disabled swiping, unavailable context,
selection changes and an editor rewriting the selected text.

With cached models, 125 JVM tests passed. Only the opt-in network test
skipped. VoiceTest delivered recorded speech with Parakeet v3, Ultra
and Whisper small.en. SpeechBenchmark used Ultra with one sample per
group. CTest passed. The host swipe replay processed 2,500 development
gestures with the GB dictionary and adaptive smoothing.

On Android 11, KeyboardViewTest activated Dictate and dispatched a
swipe after switching between ten text field configurations. It also
checked four numeric keypad configurations and the swipe opt-out.
Both IntegrationTest checks of Android input connections passed.

The Android 11 emulator stopped during the cross-app fixture run and
again while installing 0.2.2 over 0.2.1. Those checks remain unverified,
as do live microphone capture on a phone and Android 12 or newer.

On a disposable Android profile install the debug app, fixture and
both test APKs. Select DBoard and install the English swipe model.
Use the following checks with swipe typing enabled.

    runner=androidx.test.runner.AndroidJUnitRunner
    view=org.dboard.KeyboardViewTest
    test=microphoneAndGlideSurviveFieldChanges
    adb shell am instrument -w -e class "$view#$test" \
        org.dboard.test/$runner
    t=org.dboard.fixture.KeyboardTest
    fields="$t#privatePasswordAndNumericFields"
    swipe="$t#swipeInSearchAndPasswordFields"
    adb shell am instrument -w -e liveIme true -e swipe required \
        -e class "$fields,$swipe" org.dboard.fixture.test/$runner

## Full stop and pound menus

The debug build, APK audit and 114 JVM tests passed. Four opt-in
download and speech tests skipped. Debug lint reported four warnings
outside the changed files and no errors. LayoutTest covers UK and US
menus, the symbol pages and the decimal keypad.

A temporary JVM harness checked that each drawn cell selected its label
at the centre, across 98,496 menu placements. It used simulated key
bounds and a recording canvas. An isolated Android 11 Canvas render
confirmed that a 24 dp slide right highlighted `?` and `$` on the
bottom row. The menus retained the other punctuation and currencies.

KeyboardViewTest covers stationary holds, off-centre presses, sliding
between rows, cancellation and accessibility actions. The test APK
compiled, but the software emulator failed to finish startup. Live
typing, physical devices and TalkBack remain unverified.

## 0.2.1 alpha

Android version code 7. TypingTest passed, including punctuation alone,
typing and deleting the first letter, and swipe input. No device or
upgrade checks were run.

## 0.2.0 alpha

The source version is 0.2.0 with Android version code 6. No build,
tests or upgrade checks were run for this version bump.

## 0.1.4 alpha

The source version was 0.1.4 with Android version code 5. The initial
build stopped before packaging. The subsequent debug build and APK
audit passed. No upgrade was tested for this version.

### Comma and emoji

The Android 11 editor fixture checked that a quick tap inserts a comma
and a long press opens emoji without inserting punctuation. It searched
for and inserted a cat, checked recent emoji in regular and private
fields and cleared the history. See [Emoji picker](#emoji-picker) for
the command. LayoutTest checked the bottom row and password policy.
KeyboardViewTest exercised the named accessibility action. Physical
devices and TalkBack remain untested.

### Drag to remove a suggestion

On a disposable Android 11 emulator, all eight KeyboardViewTest cases
passed. They include leaving the bin before release, cancelling a
gesture, changing the held suggestion and exposing a removal action.
The debug build, APK audit and 114 JVM tests passed. The optional HTTP
and speech benchmark tests were skipped.

The first live check exposed a window that clipped drags at the top
of the strip. After extending the window, screenshots showed the
floating word and highlighted bin above the keys. The editor fixture
verified that releasing outside the bin cancelled, a drop hid the word
without editing the text and the editor's Clear button still took taps.
A second run in a new keyboard process verified that the exclusion
survived and direct typing still worked.

These checks used isolated test installs with distinct package IDs.
In the standard fixture, use KeyboardTest#dragSuggestionToBin with the
two phases [below](#swipe-recovery-and-local-learning). The live test
used a 720 × 1440 portrait display at 320 dpi. Short split-screen
windows, other Android versions and physical devices remain untested.

### Model verification

On a disposable Android profile with the debug and test APKs installed,
run the following with a valid English swipe pack.

    runner=androidx.test.runner.AndroidJUnitRunner
    test=org.dboard.SettingsViewTest#verificationStaysOnModelDetails
    adb shell am instrument -w -e class "$test" -e verifyPack SWIPE \
        org.dboard.test/$runner

For voice, substitute the installed pack name, such as TINY. For the
failure case, use a test copy with one altered byte and add
`-e damaged true`. Keeping the file length unchanged exercises the
hash check after the initial inventory passes. Restore the copy
afterwards. The test itself does not change any files.

On an Android 11 x86-64 emulator, an isolated test installation checked
English swipe and Whisper tiny.en. Both showed a spinner followed by a
tick. The altered swipe pack produced a cross and a missing or damaged
file message. Each check ran twice on the same details page. Back
returned to Local models.

## Swipe recovery and local learning

On 22 December 2026 the offline debug and release builds and both APK
audits passed. Debug lint had zero errors and seven warnings about
tooling, dependencies, storage APIs and the launcher icon. With cached
model packs, 107 JVM tests passed. The optional network transfer and
speech benchmark were skipped. The native CTest suite passed for both
dictionaries. See [the replay results][words].

TypingTest covers stale editor windows, character deletion, choosing a
replacement across the cursor, learning from manual edits, private input
and opting out. PreferencesTest covers reloads, capacity, damaged data
and purging a word from both sides of the context table. The tests
also cover a correction followed by a swipe or punctuation and a
space, and discarding a potential name inside a domain.

A separate host JVM stress check used 100,000 updates and rankings.
It reloaded the encoded table and reproduced the same bytes. Filling
1,024 single-word contexts with eight distinct eight-letter successors
each produced 143,396 Base64 characters without exclusions or pending
names. Actual storage depends on word lengths and retained choices.

To exercise sustained recognition, install the swipe pack and enable
swipe typing. Use the debug app and test APK on an emulator. The test
cycles through 32 recorded gestures with a real language worker and
BaseInputConnection. It backspaces and edits every fifth result. It uses
a disposable vocabulary and reports elapsed time and native heap use.

    runner=androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -e swipeMinutes 35 \
        -e class org.dboard.SwipeSessionTest org.dboard.test/$runner

For a shorter recovery check, replace `-e swipeMinutes 35` with
`-e swipeRecovery true`. After the first swipe this signals the same
reopen as a full timeout. After the second it releases the decoder and
dictionary. All three gestures committed in the Android 11 test.

Two sustained runs passed on an Android 11 x86-64 emulator. The first
ran for 35 minutes with the earlier learning code. The second ran for
31 minutes with the bounded one- and two-word counts. The host streams
stopped after reporting 275 and 121 commits respectively. Android's
test runner independently recorded completion and zero failures for
both. Total gesture counts are unavailable. A two-minute rerun with
recovery enabled also passed after the final word-boundary changes.

The reported failure did not recur. No physical phone was available.
The test waits up to 30 seconds per swipe, bypasses touch dispatch and
does not reproduce a permanently blocked native call.

For a persistence check use a fresh, disposable profile with learning,
swiping and next-word predictions on. Run each phase in a new process.
The first stores two name observations, a contextual correction and a
hidden word. It also accepts two predictions twice each and closes
the editor immediately after each pick. The second checks the names,
toggles learning and tries the same gesture in both contexts.

    test=org.dboard.SettingsViewTest#learningAcrossRestarts
    for phase in seed verify
    do
        adb shell am instrument -w -e learning "$phase" \
            -e class "$test" org.dboard.test/$runner
    done

To check an update, run the commands separately. Install the same-key
replacement APK and matching tests between the two phases. The fixture
uses an Android input connection and controlled candidate scores.
Expect “walk back to home” and “drive back to work”. Both private
editors must keep the original “town” and supply no personal hint.
An additional check with the actual FUTO model appears in the
[recording replay](technical/typing-evidence.md).

Both phases passed in separate app processes on a clean Android 11
emulator. The strip controls, inline cancellation and real input
connection tests also passed. A separate run of KeyboardViewTest,
IntegrationTest and SettingsViewTest had 19 passes and one opt-in
persistence test skipped. The model ranked 28 of 32 recorded words
first and 30 in the top four.

For the separate editor tests select DBoard on the test profile. Add
`-e liveIme true -e swipe required -e forget true` to the fixture
instrumentation command. The removal test hides a built-in suggestion.
After restarting, use `-e forget verify` to check the hidden suggestion
and type the word directly. **Clear words and learning** resets the
disposable profile's dictionary, counts and exclusions.

The earlier Android 11 fixture verified the former confirmation flow
and checked the hidden suggestion after an app update. Direct input of the
hidden word still worked. A recorded swipe entered “The”. Backspace
left “Th”, choosing “The” restored the word and another backspace again
left “Th”. Another check replaced “teh” in “A teh!” from inside
the word and preserved the surrounding text. The initial combined run
lost its host automation connection. The three checks passed together
on the rerun.

[words]: benchmarks.md#including-flagged-dictionary-entries

## 0.1.3 packaging and checks

On 22 December 2026 the sources based on 9686b74 plus this series were
built with the [documented tools](building.md). In an isolated source
directory, compare two release builds signed with the same evaluation
key. For the control, omit only the packaging block from build.gradle.kts.
Build both using the same directory. Keep the control APK separately.

| APK | Signed bytes |
| --- | ---: |
| Control, stored DEX and native libraries | 82,957,674 |
| Compressed DEX and native libraries | 32,138,602 |

This saves 50,819,072 bytes (61.26%) per APK. Extract both to empty
directories with unzip and run diff -rq. All 12 native libraries,
classes.dex, 35 assets including the notices, and Android resources
matched byte for byte. Signature metadata changed. The sole difference
in aapt dump xmltree for AndroidManifest.xml was extractNativeLibs
changing to true. Both arm64-v8a and x86_64 remain supported. Measure
installed storage, startup and memory separately on hardware.

Release assembly and debug lint passed in the clean directory after a
stale handle in the workspace's host CMake output interrupted lint.
Lint reported zero errors and four warnings about the available ONNX
update, storage APIs and launcher artwork. Both APK audits, signature
v3 verification, permission checks and 16 KiB alignment checks passed.
The signed APK installed as an update on Android 11 x86-64.

CTest passed its native language suite. With local packs the JVM suite
passed 82 cases. The live HTTP transfer and speech benchmark were skipped.
On the same emulator the compressed debug build before the emoji change
passed all six IntegrationTest cases, including native dictionary, VAD
and real swipe inference. The 32 recorded gestures scored 28 first
choices and 30 top-four matches. These are smoke checks on a software
emulator. In a separate editor the signed update passed all four live
checks, covering IME switching, recorded swipe and deletion, correction
undo and prediction, and emoji search and private recents. No new DBoard
crash appeared. The signed APK still needs physical ARM64 evaluation.

    ./gradlew :assembleDebug :assembleRelease :lintDebug
    ./gradlew :testDebugUnitTest -PtestModels=.ignored/downloads
    ctest --test-dir build/host --output-on-failure
    bt="$ANDROID_HOME/build-tools/35.0.0"
    apk=build/compact/DBoard-0.1.3.apk
    "$bt/apksigner" verify --verbose --print-certs "$apk"
    "$bt/zipalign" -c -P 16 4 "$apk"
    "$bt/aapt" dump permissions "$apk"
    "$bt/aapt" dump xmltree "$apk" AndroidManifest.xml

## Emoji picker

The four EmojiTest JVM cases verify aliases and word matching against the
packaged data, ordered recents, skin tones, joined glyphs, persistence
format, bounds and sensitive input. The Android 11 x86-64 emulator passed
EmojiPanelTest and the SettingsViewTest emoji preference check. They
exercise tone choices, back navigation and a separate recents setting.
At 640 × 176, 320 × 220, 360 × 243 and 412 × 280 dp, search has all
26 keys and whole rows of results. At 360 × 243 two full rows fit.
The first layout left the lower row partly obscured.

On the signed update, the live picker test edited a search from cax to
cat without changing the document. Choosing the cat inserted just 🐈.
The next opening showed it in recents. The private field hid the clock
and list. Returning to ordinary text restored the list. Clear removed
it, and tapping t on the main keyboard still worked. In a separate
manual check, selecting 😀, switching keyboards, force-stopping DBoard
and reselecting it restored 😀 in Recent emoji under a new process ID.

The live picker test clears recent emoji. Use only a dedicated emulator
with the [fixture installed](#remote-editor-automation), DBoard active
and Remember recent emoji on.

    t=org.dboard.fixture.KeyboardTest
    runner=androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -e liveIme true -e emoji true \
        -e class "$t#emojiSearchAndPrivateRecents" \
        org.dboard.fixture.test/$runner

## Switching keyboards

The Android 11 x86-64 emulator reproduced two main-thread crashes on
22 December 2026 with the previous 0.1.2 build. InputMethodService
finished the input view inside Board.onDestroy after LanguageWorker
shutdown. Its cancellation request raised RejectedExecutionException.

With the [teardown order](technical/input-method.md#switching-keyboards)
fixed, the separate editor typed T, changed from DBoard to LatinIME and
back three times while visible, then entered h. The editor held Th and
the same DBoard PID survived all three round trips. The test changes
the selected keyboard. Use a dedicated AOSP emulator with the
[fixture installed](#remote-editor-automation) and DBoard selected.

    adb shell ime enable com.android.inputmethod.latin/.LatinIME
    t=org.dboard.fixture.KeyboardTest
    runner=androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -e liveIme true -e switchIme true \
        -e class "$t#switchingKeyboardsKeepsServiceProcessAlive" \
        org.dboard.fixture.test/$runner

Also check rapid switching on a phone, including during voice capture
and model loading. Run the test on an idle device. Under memory pressure
a system kill can change the PID independently of a crash.

## Swipe path processing

On 22 December 2026 GestureTest (4) and TypingTest (22) passed on the
JVM. Cases cover original path retention, sharp corners, sparse timing,
short paths, jitter reduction, endpoints, tap routing and editor order.
The [paired replay](benchmarks.md#selective-swipe-smoothing) exercises
the real models on the host. Check on-device accuracy separately.

## Image paste

On 22 December 2026, Android 11 x86-64 passed five ClipboardImageTest
checks and the SettingsViewTest image preference case. They cover
MIME negotiation, expiry, sensitive and mixed clips, bounded thumbnails,
grant flags, a rejected commit and independent settings. ClipboardTest
and PreferencesTest passed all 13 JVM cases. Both APK variants passed
their audits. Debug lint passed with the seven existing warnings.

Two cross-app KeyboardTest cases passed in a separate editor. The
[image preview](images/image-paste.png) attached the original 400 × 320
generated PNG, preserved the system URI and inserted no text. Typing,
dismissal and a replacement clip removed the preview. Private and
text-only fields offered no image. The text cleaning and Android paste
test also passed. The editor owns the test provider, so the IME needed
cross-app read access but the editor could already read the original.
Test real third-party providers, Signal, Android 9 and recent phones
before assuming that every receiving app can read the grant.

Use the [test profile setup](#remote-editor-automation). For the image
flow, run the following with DBoard selected and image previews on.

    runner=androidx.test.runner.AndroidJUnitRunner
    t=org.dboard.fixture.KeyboardTest
    adb shell am instrument -w -e liveIme true -e images true \
        -e class "$t#imagePasteAndDismissal" org.dboard.fixture.test/$runner

## Keyboard colours on 22 December 2026

Android 11, 720 × 1440, 320 dpi, three-button navigation. The
KeyboardViewTest suite passed six checks including drawing key
corners into a bitmap, five layout configurations and theme overrides.
Follow system switched between [light](images/keyboard-light.png)
and [dark](images/keyboard-dark.png). Samples from the navigation
background and suggestion strip matched in both modes (#F0F2F5 and
#282E32). Android animated the icon colour separately. Check the
settled frame after switching modes.
Gesture navigation, Android 15 and OEM variants remain unverified.

## Licence review on 22 December 2026

On Android 11 x86-64, two SettingsViewTest cases passed. The About
page opened the GPL and returned to acknowledgements. Both speech
and swipe details opened their terms and returned without starting a
transfer. The screenshots show [About](images/licences.png) and
Parakeet Ultra in [light](images/parakeet.png) and
[dark](images/parakeet-dark.png) modes.

    t=org.dboard.SettingsViewTest
    tests="$t#aboutLinksDirectlyToTheLicence"
    tests="$tests,$t#modelPageAndTermsNeverStartADownload"
    runner=androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -e class "$tests" org.dboard.test/$runner

Debug and release assembly and lintDebug passed. Lint reported seven
warnings. In a temporary checkout, auditReleaseApk rejected three
separate changes to a built APK. The tests replaced licenses/WebRTC.txt,
removed it and added an unexpected asset. Both unmodified variants
passed with all 35 assets. See [release review](release.md).

Regenerating the two English dictionaries, context table and gesture
test input produced byte-identical files. The 48 upstream archives in
the [index](technical/source-archives.tsv) passed SHA-256 verification.

## Single APK in 0.1.2

Debug and release include the same downloader. On 21 December 2026
the initial build passed both APK audits and 77 JVM tests, including
all three network downloads and the host speech checks with real
models. Only the opt-in speech benchmark was skipped. Debug lint
reported zero errors and seven warnings about available dependency
versions, storage estimation and the launcher icon.

    ./gradlew --offline :assembleDebug :assembleDebugAndroidTest \
        :assembleRelease :testDebugUnitTest :lintDebug \
        -PtestModels=.ignored/downloads -PverifyDownloads=all

Both APKs contained the model host and no document picker action.
The signed release passed signature and alignment checks. Updating
from 0.1.1 without internet access to 0.1.2 on Android 11 kept DBoard
selected. Local models listed all four existing installations, with
Whisper small.en still selected. Android granted INTERNET on update.
This upgrade used the first 0.1.2 build before the notification change.

The five proposed patches start at d7d6751. An isolated Git index
accepted them in order and matched the working files. Each intermediate
snapshot compiled with its Kotlin unit and Android test sources.
The combined changes were built as debug and release APKs.

### Dark by default

The default changed to Dark during the final review. The three
PreferencesTest cases passed with an empty store, invalid values,
explicit Light, Dark and Follow system round trips and voice choices.
On Android 11, the updated KeyboardViewTest confirmed the dark default
in both system modes and checked Light, Dark and Follow system. The
settings test also passed after opening the selector and going Back
without changing the saved value. With Android set to day mode and
the test preferences moved aside, the [selector](images/theme.png)
opened with Dark checked. The original app preferences, installed
models and system proxy were restored before installing the signed
release. After a force stop and the APK switch the emulator was using
LatinIME. DBoard was still enabled and could be selected again.
The signed APK opened with the existing light appearance in day mode.
[Local models](images/models-ready.png) showed all four installations
with Whisper small.en still selected. In the separate editor fixture,
tapping Y, E, S and space committed “Yes ” and refreshed the three
next-word suggestions on the signed build.

    ./gradlew :testDebugUnitTest --tests org.dboard.PreferencesTest
    checks=org.dboard.KeyboardViewTest
    checks="$checks#keyboardThemeFollowsSystemAndCanBeOverridden"
    checks="$checks,org.dboard.SettingsViewTest#choiceAndBackStayInsideThePage"
    runner=androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -e class "$checks" org.dboard.test/$runner

### Model pages and background transfers

The final release and debug builds passed the updated component and
[permission checks](building.md). Neither had the emulator's test
trust configuration. The signed release matched the signing certificate
of both earlier builds and passed the 16 KiB alignment check.

Six focused instrumentation checks passed on Android 11. SettingsViewTest
covered reading model terms without starting a transfer, cancelling an
inline deletion and pressing Back in a choice list. DownloadServiceTest
checked the private dataSync service, progress, tap destination and
distinct Pause actions. IntegrationTest checked packaged permissions.
One test originally compared a set with a list. It passed after using
a list snapshot. To repeat on a test device with a matching debug pair

    checks=org.dboard.SettingsViewTest,org.dboard.DownloadServiceTest
    checks="$checks,org.dboard.IntegrationTest#packagedPermissions"
    runner=androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -e class "$checks" org.dboard.test/$runner

The [emulator setup](#emulator-network) used a temporary debug proxy
configuration for live transfers. On Android 11, switching to Home
during a Parakeet Ultra download left DownloadService in the foreground.
The private transfer directory grew from 10,972 to 31,452 KiB. Tapping
the notification returned to Local models. Pause in the expanded shade
kept 90 MB and removed the service and notification. On the narrow
display Android clipped the full size string. The final notification
uses just the percentage next to the model name. The notification
test passed with the shorter text. After updating the app and resuming,
the editor fixture stayed in front while usage rose from 93,368 to
105,296 KiB. The [expanded notice](images/notification.png) showed 18%
and Pause without clipping.

On an Android 13 x86-64 emulator the English swipe download opened the
Android notification prompt. After Don't allow, the permission remained
denied. The app still started the transfer, displayed Pause and showed
where to check progress. Both virtual network interfaces remained down
and the app displayed a recoverable connection error. Completing a
transfer with notifications denied still needs a networked device.
This used the debug test build before the shorter progress label and
dark default. The emulated system UI sometimes stopped responding.

For a manual check, open Parakeet Ultra and start the download. Switch
to another app. Check the progress bar, tap to return and expand the
notification to pause. Check that the notification disappears, resume
in Local models and confirm that the byte count grows again. Repeat
with notifications denied on Android 13 or later.

## General checks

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
network permissions in a trial ONNX AAR. The current builds enforce
the [permission list](building.md#application-permissions) exactly.
The Android runner APK has its own permissions. Inspect
the installable keyboard separately.

The Kotlin tests cover URL examples, pinned downloads, partial files,
corruption, storage and recovery. Host native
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
[the download procedure](features/model-management.md) for English swipe.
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
        -e speech ULTRA org.dboard.test/$runner

Substitute SMALL to test Whisper small.en. This uses a test-only
LibriSpeech clip with the real detector, windowing, model validation,
JNI, inference, UI dispatch and stop-on-silence logic. The test checks
one completion, a draft, microphone-source release and recognition of
at least three of five expected words. Its elapsed times include
emulation overhead. The separate microphone permission flow uses
live Android AudioRecord. No PCM enters the release APK.

An earlier API 30 run used Whisper tiny.en.
An initial denial revealed that Android returned to DBoard settings.
The permission activity now has no task affinity. Granting permission
returned to the test editor, another mic tap displayed Listening,
then Transcribing, then the QWERTY keyboard without inserting text.
The emulator has no live microphone. [Recording panel](images/voice.png).

ModelStoreTest now covers an interrupted replacement, detecting
same-length corruption after verification and opening swipe while
a speech transfer is in progress. The latter two tests failed with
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
correction on, and an installed English swipe model for gesture replay.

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

## 0.1.1 candidate

The Android 11 software emulator ran all four KeyboardViewTest cases
successfully with matching debug app and test APKs. The test exercises
five portrait and landscape screens, height limits, hit centres, long
clipboard lists, overlapping taps, cancellation, batched gesture
samples and accessibility commands. The initial run mixed a release
app with Kotlin debug test method names. It also assumed a detached
view's node would have fields populated by a window. Use matching APKs
and explicitly initialise the action list for the unattached grid.
These checks do not replace TalkBack or feedback from a phone.

    ./gradlew :testDebugUnitTest --tests '*VoiceTest*' \
        -PtestModels=.ignored/downloads

All ten voice tests passed on the Linux host. Use the catalogue layout
with both Parakeet models and whisper/ggml-small.en.bin plus the host
audio library. VoiceTest reuses the Android LibriSpeech clip through
the real VAD, recording queue and decoder, then checks one final
delivery for each engine. Another case repeats the clip with a
counting decoder to verify model state at cuts. No live microphone
participates in these tests.

The existing KeyboardTest.swipeFromRecordedTrajectory passed against
the 0.1.1 debug IME on Android 11 with the imported swipe pack. The
separate editor received “The” and backspace cleared it. This single
regression replay measures neither phone speed nor recognition rates.

TypingTest reproduced stale suggestion removal, prediction case after
Shift and spacing after consecutive punctuation. All three initially
failed. After the fixes all 22 editing tests passed, including a new
case for prediction and correction positions in the suggestion strip.

On the same emulator, system night mode changed the visible keyboard.
Keyboard → Theme → Dark with Android light and Light with Android dark
both changed the settings palette. Follow system restored the dark
palette. The symbols pages, emoji insertion, landscape keyboard and
settings at 1.65 font scale were also inspected. LinksTest reproduced
the signed fragment regression before the fix and passed afterwards.

### Download checks

The following host check makes explicit external HTTPS requests. The
Gradle offline option governs build dependencies only. Omit
verifyDownloads for network-free tests. Choose SWIPE, ULTRA, SMALL
or all. Allow about 1.17 GB of data for all.

    ./gradlew --offline -PverifyDownloads=all \
        :testDebugUnitTest --tests '*ModelHttpTest*'

On 21 December 2026 all four initial tests passed. The downloader
verified and reopened 10,436,156 bytes of English swipe, 667,868,786
bytes of Parakeet Ultra and 487,614,201 bytes of Whisper small.en.
All 13 pinned files passed. Separate small range requests returned
HTTP 206 on every file. The current suite checks redirects, range
headers and agreement with the documented revisions.

A follow-up run with SWIPE passed all five HTTP tests, including
failure messages that hide URL details. It interrupted the first
file, resumed at byte 141,686 and rechecked the whole pack.

All ten ModelStoreTest cases passed. Checks include stopping before
publication, retry after process recreation, ignored ranges, damaged
saved parts, overlong files, storage limits and retaining an installed
copy after a failed replacement.

In the main JVM run, 76 tests passed with local integration models
enabled. The benchmark and live download tests were skipped in that
run. The latter was run explicitly as described above. The final
focused rerun passed 10 storage and 5 HTTP tests. Debug lint finished
with zero errors and six warnings about dependency versions and the
storage estimate. Retrying serially resolved a stale filesystem
handle in a third-party example directory.

### Emulator network

The x86-64 Android 11 emulator could not reach the model host with
its normal settings in this sandbox. No model was published. For
the transfer test only, a local Gradle init script overlaid a debug
network configuration for the sandbox proxy CA. The emulator was
configured to use the sandbox proxy. This overlay is outside the
project sources. It does not disable certificate or hostname checks.
The release gate rejects a custom TLS configuration.

The debug test installed English swipe from scratch. The screen
showed progress, then Ready offline. Pausing Parakeet Ultra preserved
29 MB. After force-stopping DBoard the app offered Resume with the
saved size. The transfer continued past that point. Changing the
system from dark to light during the transfer rebuilt the screen
and retained progress. Ultra passed verification and became active
for voice input automatically. Whisper small.en downloaded and
verified on the same emulator. Automatic mode continued using Ultra.
These checks used the debug overlay before the final file-copy
extraction and error message updates. The host reran the affected
storage and HTTP tests after those changes. A public-host test on
a phone with normal Android TLS remains open.

After the download checks, the emulator returned to the original
proxy settings and the standard debug APK replaced the test build.
Four focused instrumentation cases passed. KeyboardViewTest applied
Light, Dark and Follow system with Android configured for day and
night. IntegrationTest checked the installed permissions, real
InputConnection edits and sensitive clip filtering.

    runner=androidx.test.runner.AndroidJUnitRunner
    kb=org.dboard.KeyboardViewTest
    it=org.dboard.IntegrationTest
    checks="$kb#keyboardThemeFollowsSystemAndCanBeOverridden"
    checks="$checks,$it#packagedPermissions,$it#actualInputConnection"
    checks="$checks,$it#clipboardFormatAndSensitivity"
    adb shell am instrument -w -e class "$checks" org.dboard.test/$runner

### Historical 0.1.1 candidates

The 0.1.1 upgrade checks on Android 11 verified preservation of the
selected speech model. The two-package setup was retired in 0.1.2.
Tapping H, I and space on 0.1.1 entered “Hi” in the separate Android
editor and displayed next-word suggestions.

Physical ARM64 testing is still needed for microphone quality, speed,
memory limits and the unmodified signed build's HTTPS connection on
a regular network. The emulator's audio input is unavailable.

## 0.2.1 publication checks

At 84f86e7 the version edit changed licenses/Components.txt without
updating its expected hash. After refreshing that entry, all 35 assets
passed sha256sum -c against gradle/assets.sha256 from src/main/assets.
Gradle :assembleDebug passed, including :auditDebugApk. All 32 local
LFS objects matched their hashes. Screenshot review used thumbnails.

Commit 7281b65 restored the GPL appendix examples in the bundled copy
and added missing credits. The original 0.1.0 and 0.1.2 version commits
precede this correction. Review permission to publish those historical
copies before sharing main, even without tags. See [release](release.md)
for further provenance limits.
