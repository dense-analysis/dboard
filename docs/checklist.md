# Specification and acceptance checklist

Use the original request to review this list at each release. Check an
item only with evidence. An unchecked item includes partial work. The
[plan](../PLAN.md) records active engineering work. The [feature
inventory](features.md) distinguishes implementation from verification.

Review [the proposed 1.0.0 priorities](road-to-1.0.md) before release.

## Phone feedback

- [x] Fix shutdown during keyboard switching and confirm process
  continuity with a [cross-app test](testing.md#switching-keyboards).
- [x] Apply the softer dark palette to the keyboard and settings.
- [x] Use Android sans-serif without distributing fonts. Change Shift,
  Backspace and Enter geometry without altering touch targets.
- [x] Apply keyboard colours to the navigation area and choose
  contrasting Android icons for the current theme.
- [x] Preview a copied image in compatible fields and deliver the
  original on tap. Verify dismissal and privacy in the Android fixture.
- [x] Make previews optional and independent of history and cleaning.
- [ ] Test real screenshot copying and the Signal attachment flow
  on the user's device. Gallery-only captures require Copy.
- [ ] Verify navigation bar colour on the user's phone and Android 15.

## 0.1.3

- [x] Compare signed APKs built with and without lossless compression.
  Match DEX, both sets of native libraries, assets and resources.
- [x] Verify signature, install the update and exercise typing, swipe,
  keyboard switching and emoji in a separate app. See [checks][compact].
- [ ] Check installation, free space and cold startup on real ARM64
  devices, including devices with 16 KiB pages.

[compact]: testing.md#013-packaging-and-checks

## 0.1.2

- [x] Default to Dark when no preference exists. Keep Light and
  Follow system as choices. Preserve all three saved values.
- [x] Replace stock dialogs throughout DBoard settings.
- [x] Exercise model details, terms, choices, confirmations and Back.
- [x] Run confirmed downloads in a temporary dataSync service.
- [x] Check progress, notification actions and recovery in another app.
  An Android 11 transfer resumed after restarting DBoard.
- [x] Check Android 13 permission denial. Local models kept its
  controls and handled a failed connection. See [tests](testing.md).
- [ ] On a phone finish a transfer with notifications denied. Check
  permission grants and channel changes on Android 13 or later.
- [x] Use one application with user-initiated downloads and no imports.
- [x] Verify the exact permission list, signed APK and upgrade path.

## Historical 0.1.1 candidate

The v0.1 alpha below remains available for comparison. Current work
continues from the Dense Analysis attribution commit d7d6751.

- [x] Follow system by default. Checked forced Light and Dark modes.
- [x] Download English swipe, Ultra and small.en from fixed revisions
  only on explicit request.
- [x] Verify all 13 hashes and recover from interruptions on the host.
  Confirm automatic and manual engine choices in PreferencesTest.
- [x] Exercise Android download confirmation, English swipe setup and
  speech pause and resume. Install both speech packs. The emulator
  used a debug-only proxy CA. Check the scope in [testing](testing.md).
- [ ] Check downloads from a real phone through normal Android TLS.

- [x] Verify the recorded cross-app gesture including insertion and
  backspace with the imported pack. Keep the language worker free
  during model opening. Check one time limit for queued taps.
- [x] Test predictions, delayed edits and compound punctuation.
- [x] Exercise five display configurations and accessibility commands
  in the Android view tests. Device screenshots are separate checks.
- [x] Test engine-specific resets and final transcript delivery with
  the host audio library and installed local models.
- [x] Inspect the emoji panel, verify theme overrides and exercise
  sensitive clip filtering. Private editor switching on a physical
  device still needs review.
- [x] Build and verify the signed update without changing the alpha.
- [x] Upgrade between the two previous packages. The single APK
  in 0.1.2 supersedes that workflow.

## v0.1 alpha

This is the evaluation build of 21 December 2026. The original
specification remains below for future work. Checks in the original
list record implemented behaviour or the specific test named. They do
not imply hardware validation. Use [installation](installation.md) and
[test details](testing.md) for this build.

- [x] **Verified**. Release APK built offline, signed with the local
  Android debug certificate, installed and selected on Android 11.
  Packaged permissions contain only RECORD_AUDIO. Backup is disabled.
  The APK includes both English dictionaries and no recognition weights.
- [x] **Verified**. Taps, correction, undo, suggestions, predictions,
  private and numeric input and clean Android paste were exercised
  across the keyboard and a separate editor during alpha development.
- [x] **Implemented**. Import, verify and select local models.
  English swipe and Whisper tiny.en imported via the system picker.
  Swipe recognition and alternatives were exercised with a real model.
- [x] **Verified**. Two common words entered by swipe in the installed
  alpha after loading the model. The editor received “It is”.
- [ ] **Partially verified**. Cold model loading can time out. A
  recorded gesture previously returned no text through test automation.
  Verify quick consecutive gestures and correction on a physical phone.
- [ ] **Partially verified**. Local Parakeet, Ultra and Whisper decoded
  real speech on the host. The emulator opened the microphone panel
  and stopped on silence. Android speech recognition with reference
  audio did not complete. Long-form continuity is still uncertain.
- [ ] **Implemented, untested on a phone**. Touch exploration, haptic
  feel, microphone quality, large models under memory pressure, process
  recreation and rotation need hardware checks. Verify clipboard access
  and retention under the phone's Android version and vendor policies.
- [ ] **Deferred**. Full benchmark reruns, performance work, a complete
  independent release audit and public distribution signing. Resume
  after user feedback. No comparison with Gboard has been established.

## Delivery and development rules

- [x] Inspect instructions, tree, build, tools and earlier work first.
- [x] Keep a persistent plan, feature inventory and requirements checklist.
- [x] Maintain a buildable Android app, primary ABI arm64-v8a.
- [x] Use Kotlin for Android and C++ for native and performance work.
- [x] Keep owned tests, generators and benchmarks in Kotlin or C++.
- [x] Use Gradle Kotlin DSL, CMake and native Android APIs.
- [x] Migrate any inherited Java while retaining behaviour and tests.
- [ ] Keep dependencies small and boundaries explicit. Remove obsolete code.
- [ ] Avoid unnecessary abstractions, complex branches and redundant comments.
- [ ] Review each change against documentation and add regression tests.
- [x] Keep Markdown lines within 80 columns and check internal links.
- [x] Provide checked patches and Conventional Commit messages in .ignored.
- [ ] Review all original requirements independently before handoff.

## Research and licensing

- [x] Compare HeliBoard, LatinIME and FUTO source, UX, build and licences.
- [x] Document the baseline choice and trade-offs against HeliBoard.
- [ ] Study FUTO offline operation, correction and gesture performance.
- [x] Keep restrictive Source First code and proprietary assets out.
- [x] Review FUTO Swipe paper, datasets, library and separate weights.
- [x] Prefer the separately licensed engine if GPLv3 compatible.
- [x] Review Outspoke, Parakeetype, whisper.cpp, ONNX Runtime, Silero.
- [x] Compare ClearURLs Addon and Rules and alternatives.
- [x] Investigate compatible alternatives for unsuitable dependencies.
- [x] Review versions, provenance and obligations for the release graph.
  See the [licence review](release.md) for the limits of binary analysis.
- [x] Confirm the packaged assets and test altered and missing notices.
- [x] Check the upstream source archive hashes and data regeneration.
- [x] Cover code, runtimes, data, artwork, dictionaries and cleaning rules.
- [x] Cover benchmark data and each separately installed model.
- [x] Preserve copyright notices, attribution and terms in About.
- [x] Prepare GPLv3 app source with no required proprietary runtime.
- [ ] Verify public access to matching sources and patches with the APK.
- [ ] Confirm the final public signing key and distribution terms.

## Privacy and exclusions

- [x] Gate debug and release on the [five permissions](building.md).
  The user superseded the INTERNET ban by selecting in-app downloads.
  Only a confirmed transfer may start the private download service.
- [ ] Audit packaged libraries, minimal permissions and exported components.
- [ ] Restrict requests to explicit downloads. No analytics, telemetry,
  remote crashes or Play services.
- [ ] No typed, copied or dictated content in logs or diagnostics.
- [x] No audio persistence. Release recorder promptly on every exit.
- [x] No password learning. Respect private, sensitive and incognito input.
- [x] Exclude sensitive clips and prevent backup of private keyboard data.
- [x] Only intended IME and clipboard interfaces transmit user content.
- [x] No arbitrary executable loading or unvalidated external models.
- [x] Request microphone permission only for voice input.
- [ ] Verify all features without network after local installation.
- [x] Exclude GIFs, stickers, ads, promotion, accounts and cloud sync.
- [x] Exclude chatbots, online translation, integrations and excess UI.
- [x] No always-on service, accessibility privilege, root or extra alerts.

## Layout and everyday input

- [x] Default to British English and support American English.
- [x] Familiar QWERTY rows, proportions, spacing, key sizes and height.
- [x] Original visuals, icons, typography, hierarchy and minimal controls.
- [x] Suggestion strip with accessible alternatives and microphone.
- [x] Number row option, number keypad and familiar symbol pages.
- [x] URL, email, password, numeric, phone, date and code layouts or policy.
- [x] Long-press symbols, accents and correct release or cancellation.
- [x] Shift, caps lock, backspace repeat, editor enter and space behaviour.
- [x] Automatic capitals and double-space full stop.
- [x] Spacebar cursor movement and text selection gestures.
- [x] Swipe-to-delete with visual feedback and safe cancellation.
- [x] Emoji entry and deletion of combined characters.
- [x] Add local search, back navigation and default, clearable recent
  emoji. Check private fields and preferences. See [tests][emoji].
- [ ] Check emoji support and navigation with TalkBack on a phone.
- [x] Adjustable height, haptics, system, light and dark appearance.
- [ ] Immediate key feedback, responsive multi-touch and edge taps.
- [ ] Accessible labels, focus, contrast, targets and scalable layouts.
- [ ] Verify portrait and landscape on different densities and dimensions.
- [ ] Inspect screenshots for clipping, alignment and muscle memory.

[emoji]: testing.md#emoji-picker

## Ordinary typing, language and personalisation

- [x] Local licensed dictionaries, fast lookups and word completion.
- [x] Context-aware, conservative autocorrection and next-word ranking.
- [x] Handle boundaries and adjacent keys using touch evidence.
- [x] Handle missing, repeated and transposed characters and spelling.
- [x] Handle missing spaces, apostrophes and contractions.
- [x] Handle UK and US spelling, proper nouns, capitals and punctuation.
- [x] Suppress inappropriate corrections for private and literal fields.
- [x] Accept alternatives and undo correction on backspace.
- [x] Respect rejected corrections and repeated deliberate spellings.
- [x] Learn locally, add words, remove unwanted entries and clear data.
  See [local learning tests](testing.md#swipe-recovery-and-local-learning).
- [ ] Verify selection changes, composition and InputConnection failures.
- [x] Measure prediction and correction quality apart from gesture accuracy.

## Gesture recognition

- [x] Capture precise timed paths with historical samples and bounds.
- [x] Normalise against keyboard letters across sizes and optional rows.
- [x] Distinguish taps, fast swipes and other gestures.
- [x] Smooth trail rendering and prompt clearing.
- [x] Run neural inference asynchronously on device with no online fallback.
- [x] Constrain decoding to dictionaries and rank with sentence context.
- [x] Include personal vocabulary and uncommon or technical words.
- [ ] Insert immediately, show alternatives and support reliable replacement.
- [x] Delete swiped text by character and replace a word at the cursor.
  See [editor tests](testing.md#swipe-recovery-and-local-learning).
- [ ] Keep tap typing responsive while recognition runs.
- [ ] Preserve order for rapid consecutive gestures and reject stale results.
- [x] Check selective smoothing on [recorded and perturbed paths][filter].
- [x] Test noisy paths, fast, short and repeated-letter words and names.
- [x] Test variable rates, resolutions, dimensions and missing models.
- [x] Reproduce a licensed held-out benchmark with controlled conditions.
- [x] Measure top-1, top-4, OOV, median, p95 latency and peak memory.
- [x] Analyse failures, iterate on development data and report limits.
- [ ] Compare with Gboard only if representative comparable data exists.

[filter]: benchmarks.md#selective-swipe-smoothing

## Dictation

- [x] Integrate local microphone start and stop directly in the IME.
- [x] Parakeet-TDT 0.6B v3 with existing installations.
- [x] Parakeet Ultra as the preferred local model in Automatic mode.
- [x] Whisper through whisper.cpp with compatible external weights.
- [x] CPU first. Adopt acceleration only after measured gains.
- [x] Local VAD, silence detection and configurable automatic stop.
- [ ] Preserve pauses, hesitations and conversational speech.
- [x] Enter words at the cursor and revise punctuation and case live.
- [ ] Check sentence continuity in conversation on physical phones.
- [x] Long recordings with bounded segment processing and no full replay.
- [x] Cancel the open phrase and preserve earlier confirmed words.
- [x] Keep the keyboard available and queue edits behind final speech.
- [x] Guard against duplicate, stale and unrelated edits across focus changes.
- [x] Recording and processing states and visible recoverable errors.
- [ ] Handle permission denial, recorder contention and inference failure.
- [x] Background inference, memory retention setting and pressure handling.
- [x] No Google Speech, remote API or dependency on another keyboard.
- [x] Test each engine using licensed real English speech including British.
- [x] Include styles, long audio and moderate background noise.
- [x] Measure WER, load time, first and final transcript latency and RTF.
- [ ] Measure peak memory and storage. Document model trade-offs.

## Model management

- [x] Download models through Local models. No external file selection.
- [x] Validate formats, compatibility, sizes and integrity.
- [x] Write only pinned paths and limit each response to the approved size.
- [x] Atomic install, resume, partial file cleanup and corruption recovery.
- [x] Show installed models, storage, active choice and removal controls.
- [x] Handle insufficient space, memory and invalid downloads.
- [x] Usable typing when models are absent with clear setup instructions.
- [x] Document compatible sources, versions, licences and offline install.
- [x] Keep weights out of the application and GPL source distribution.

## Clipboard and local cleaning

- [x] Listen with ClipboardManager when the IME has legitimate access.
- [x] Retry on access and before keyboard paste, including history.
- [x] Default on with persistent independent Clipboard setting named
      “Remove tracking parameters from copied links”.
- [x] Configurable history retention, expiry, deduplication and clearing.
- [x] Only clean and save eligible plain text, never rich or sensitive clips.
- [x] Keep images, files, URIs, intents and unsupported content out
  of text history and link rewriting.
- [x] Preserve metadata where possible, avoid redundant access and writes.
- [x] Silent system clipboard replacement available to standard paste.
- [x] No original tracking IDs in history, logs or temporary storage.
- [x] Recheck for newer clips and suppress recursive or duplicate effects.
- [x] Deterministic Kotlin cleaner separate from Android and rules.
- [x] Handle multiple, embedded, standalone and multiline URLs.
- [x] Preserve punctuation, whitespace, Unicode, encoding and fragments.
- [x] Preserve scheme, host, port, path, repeated parameters and order.
- [x] Preserve functional, unknown and ambiguous keys and video controls.
- [x] Leave signed, auth, reset, payment and invitation links untouched.
- [x] Skip malformed and ambiguous links. Never expand redirects online.
- [x] YouTube, mobile, music and youtu.be si and attribution-only feature.
- [x] Instagram posts and reels igsh and igshid.
- [x] X and Twitter s and t on post paths only. Review newer sharing keys.
- [x] Facebook fbclid and mibextid without losing content IDs.
- [x] Evaluate TikTok, Reddit, LinkedIn, Amazon, Spotify, Threads,
      Pinterest, Snapchat, Bluesky and common services individually.
- [x] Nine specified UTM keys and generic click IDs fbclid, gclid, dclid,
      gbraid, wbraid, msclkid, ttclid and twclid.
- [x] Mail and analytics keys mc_cid, mc_eid, _hsenc and _hsmi.
- [x] Test all examples, lookalike hosts, protected links and idempotence.
- [x] Test recursion, rapid updates, sensitivity and independent switches.
- [x] Verify copying and pasting across apps and document OS or OEM limits.

## Engineering, verification and release

- [x] Separate IME lifecycle, rendering, touch, language and dictionary work.
- [x] Separate audio, VAD, inference, model storage, clipboard and settings.
- [x] Keep JNI small and avoid blocking UI on file, dictionary or model work.
- [ ] Limit hot allocations and JNI calls and keep heavy engines lazy.
- [ ] Handle process recreation, configuration changes and low memory.
- [ ] Measure startup, idle resources, rendering, latency and battery impact.
- [x] Test session switching, rapid concurrency and cancellation.
- [ ] Test settings defaults and persistence, permission and storage failures.
- [ ] Run JVM, native, Android instrumentation and real inference tests.
- [ ] Run lint, debug and release builds, signing and APK inspection.
- [ ] Exercise emulator where possible. Identify physical checks separately.
- [ ] Record methodology, hardware, revision, data and limits for benchmarks.
- [ ] Update README, LICENSE, notices, PLAN, docs index and feature inventory.
- [x] Document all settings with names, location, values, impact and defaults.
- [ ] Document each feature, usage, dependencies, implementation and tests.
- [x] Document rules, preserved values, examples, limitations and extension.
- [ ] Document architecture, threading, JNI, algorithms and engineering choices.
- [ ] Document build, setup, recovery, privacy, licences and testing commands.
- [ ] Deliver reproducible sources, tests, benchmarks and installable APK.
- [ ] Report verified results, installation, models and genuine blockers.
