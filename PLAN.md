# DBoard implementation plan

## 0.1.3 evaluation update

- [x] Ship one smaller universal APK under build/compact with the same
  development key and a higher version code. Keep all models available
  for download, both ABIs, all assets and notices.
- [x] Compare unpacked builds, verify the signature and run the
  [signed update checks](docs/testing.md#013-packaging-and-checks).
- [x] Prepare six ordered patch and message pairs under .ignored/next
  against 9686b74. No branch rewrite or publication is automatic.
- [ ] Recheck switching on the reporting phone and follow the
  [1.0.0 priorities](docs/road-to-1.0.md) before public distribution.

## Emoji picker

- [x] Add the back arrow, local name search and remembered emoji.
  Default to saving up to 24 distinct selections. Keep recent emoji
  out of private fields and offer clear and disable controls.
- [x] Test search, recents and variants. Fix partial search rows seen
  in the emulator. See [picker checks](docs/testing.md#emoji-picker).
- [ ] Check vendor fonts and TalkBack behaviour on phones.

## Release readiness

- [x] Review pending work and prioritise [the path to 1.0.0][one].
  Continue with hardware testing and privacy before publishing.
- [ ] Before publishing sign with the intended key, check upgrading
  and build from the exact corresponding source. Verify public links.

[one]: docs/road-to-1.0.md

## Switching keyboards

- [x] Reproduce the crash, let the framework finish input while workers
  are alive and exercise three real switches with typing in a separate
  editor on Android 11. See [the regression test][switch].
- [ ] Repeat on hardware while dictating or loading a model.

[switch]: docs/testing.md#switching-keyboards

## Swipe recognition

- [x] Filter sustained jitter after tap routing on the language worker.
  Compare on separate development and test splits. See the [paired
  results](docs/benchmarks.md#selective-swipe-smoothing).
- [ ] Check the filter with real phone sampling and fast direction
  changes. Clean replay accuracy was unchanged.

## Copied pictures

- [x] Add a temporary paste button for supported clipboard images.
  Respect editor privacy, expire it and keep pictures out of history.
- [x] Check the independent preference and transfer an original PNG
  between DBoard and a separate editor on Android 11. See
  [test evidence](docs/testing.md#image-paste).
- [ ] Test the screenshot provider and Signal on a real phone. Check
  app-specific format support and temporary permission handling.

## Keyboard and settings appearance

- [x] Use charcoal and blue with Android sans-serif. Adjust key faces
  without moving the touch grid. Align system navigation in both themes.
- [x] Exercise theme overrides, key face shapes and layout tests on
  Android 11. See [appearance](docs/features/appearance.md).
- [ ] Check the navigation area with gesture navigation, manufacturer
  overlays and Android 15 edge-to-edge on a phone.

## Licence review for 0.1.2

- [x] Inventory the release dependencies and upstream data. Reproduce
  the English dictionaries, predictions and gesture fixture.
- [x] Supplement notices and add model terms. Check both navigation
  paths on Android 11 and exercise the asset audit with invalid APKs.
- [x] Verify source archive hashes and record the release obligations
  and limits in the [review](docs/release.md).
- [ ] Sign with the publisher's key for public distribution. Provide
  the exact corresponding source next to the APK and test public access.
  The local review APK uses a development key.
- [ ] For proof of every static link input, obtain supplier link maps
  or build the AARs from reviewed sources. See the review for scope.

## Settings and background transfers

- [x] Default to Dark with Light and Follow system available under
  Keyboard → Theme. Retain existing saved choices on update.
- [x] Replace stock dialogs with model detail screens, inline choices,
  inline confirmations and a licence reader. Keep Back predictable.
- [x] Continue confirmed transfers in other apps. On Android 11, tap
  the notification to return to Local models and Pause to save progress.
  Resume after relaunch. Check progress with another app in front.
- [x] Check settings navigation and cancellations on Android 11.
- [x] Sign the combined build and check its manifest and APK contents.
- [x] Prepare five patches with matching Conventional Commit messages.
  The series in `.ignored/0.1.2/` starts at d7d6751. It replaces
  the earlier combined 0.1.1 patch. Apply in filename order.
  The real index remains untouched. See [checks](docs/testing.md).
- [x] Deny notifications on Android 13. The app attempted a transfer
  and handled the offline error. See [tests](docs/testing.md).
- [ ] On a phone finish a download after denying notifications.
  The Android 13 emulator had no working network interface.
- [ ] On a physical phone check OEM power limits, notification settings
  and resumption after interruption. Test Android 15 service timeout.

## 0.1.2 single APK

The user selected built-in downloads for every build. This supersedes
the previous two-build strategy and manual file installation.

- [x] Remove the build switch, file picker and pack preparation task.
- [x] Test download integrity, pause, recovery and upgrades.
- [x] Sign one APK, inspect permissions and confirm the saved models.
  See [test results](docs/testing.md). Keep the original alpha archive.

## Model setup and appearance in 0.1.1

Historical checks for the previous version follow. The signed alpha
remains available for comparison.

- [x] Check pinned revisions for English swipe, Parakeet Ultra and
  Whisper small.en. All 13 files accepted an HTTPS range request.
- [x] Make Follow system explicit. Tested both overrides and night
  mode on the Android 11 emulator.
- [x] Offer only these three downloads. Display size, source, terms,
  progress and recovery. Retain access to existing installations.
- [x] Check length and SHA-256 before publishing. Test interruption,
  damage, insufficient space, resume and real HTTPS transfers.
- [x] Install English swipe in Android settings. Pause Ultra, restart
  the Android process and resume. Both voice packs installed. The
  test used a proxy overlay. See [test scope](docs/testing.md).
- [x] Verify signatures and upgrade paths for the 0.1.1 candidates.
- [ ] Check the unchanged signed APK on a phone with ordinary network
  access. Confirm phone connectivity, microphone quality and memory
  use with Ultra and small.en. No further model variants are planned
  for the download screen.

## Post-alpha phone evaluation

Keep the signed v0.1 alpha intact. Work on a separate candidate against
d7d6751 and prioritise any phone feedback that arrives during the hour.

- [x] Free the spelling worker while loading and cancel expired
  gestures. The single recorded cross-app replay passed including
  deletion. The view suite passed with matching debug APKs.
- [x] Fix delayed spelling answers erasing newer suggestions, Shift
  case and spacing after compound punctuation. All 22 editing tests
  passed with the preferred choice in the centre.
- [x] Exercise the Android view suite and inspect different layouts.
- [ ] Check rapid typing, correction undo, punctuation and field
  switching on a phone. The emulator passed the focused input,
  theme, permission and sensitive clipboard checks.
- [x] Reset v3 between disjoint windows. Ten VoiceTest cases passed
  with real Parakeet, Ultra and tiny.en, then again with small.en
  replacing tiny.en in the host pipeline.
  Android microphone speech verification remains open.
- [x] Verify both signed builds, documentation and the patch. Signed
  offline typing produced “Hi” and predictions in the separate editor.

## v0.1 alpha handoff

The 21 December 2026 alpha request supersedes the full release gate
for this session. Stop after the signed build and basic smoke checks.
Keep the original requirements and evidence below for a later iteration.
Start the next review with feedback from the user's physical phone.

- [x] Freeze app code, stop ongoing benchmark work and save the signed
  debug fallback. Retain the experiments in source and prior results.
- [x] Build the release variant offline for ARM64 and x86-64. Sign
  with the local Android debug key. Check signature, native and ZIP
  alignment, dictionaries, runtime dependencies and permissions.
- [x] Install build/alpha/DBoard-0.1-alpha.apk on Android 11 and
  select org.dboard/.Board. See [activation](docs/installation.md).
- [x] Confirm that the signed APK enters “It is” with two swipes
  after model loading and presents alternatives. Tapping T, E and H
  enters “Teh” with “The” in the centre suggestion.
- [x] Space applied “The” and showed next-word predictions. Standard
  Android paste in the fixture removed si and retained t=45.
- [ ] Next iteration only. Revisit the cold swipe timeout and the
  spelling queue waiting for a model to load. Investigate the
  recorded cross-app gesture that previously returned no text.
- [ ] Next iteration only. Verify physical dictation and permissions.
  The emulator accepted Whisper tiny.en and microphone activation.
  End-to-end reference audio did not finish under software emulation.
  Check Parakeet segment continuity before longer dictations.
- [ ] Next iteration only. Test ARM64 speed, haptics, cramped layouts,
  focus and process changes, accessibility and memory pressure on a
  phone. The new view tests compiled but have not run on a device.

See the [alpha checklist](docs/checklist.md#v01-alpha) and
[test log](docs/testing.md) for the limits on verification.

## Original scope retained for subsequent development

Review [requirements](docs/checklist.md), [features](docs/features.md)
and the original request against the tree before resuming. Checks below
represent completed steps with evidence. The checklist also records
remaining verification. Do not package weights or user data.

## Foundation and design

- [x] Audit 66bebab, working tree, instructions and toolchain.
  Legacy uncommitted build invoked SDK tools by hand, recreated the
  view on shift and tested ten URL examples. No inherited Java.
- [x] Compare upstream code and licences. See [research](docs/research.md).
  Use a Kotlin IME, AOSP data, standalone GPL swipe library, original
  editing and clipboard code, ONNX and whisper.cpp. No Source First code.
- [x] Create docs, inventory and checklist. Fix empty JDK trust store in
  development environment. Migrate to Gradle Kotlin DSL, CMake, SDK 35
  and NDK r28c. Build both ABIs. Preserve original URL regressions.
- [x] Catch ONNX 1.32.0 telemetry in merged manifest. Pin 1.28.0.
  Add release and debug gates for permissions, native files, dictionary
  preservation and excluded weights. Recheck each release.

## Recognition and interaction

- [x] Prove CPU swipe, speech and VAD on real data. Choose beam 100,
  0.65 key tap gate, secondary spellings and matching scoring.json.
  Measure 49,970 test gestures. See [benchmarks](docs/benchmarks.md).
- [x] Pin working Parakeet export at 676e7dfc. Test v3, Ultra and
  Whisper tiny and base with UK and audiobook speech, noise and long
  input.
- [ ] The matching Whisper small run was interrupted for alpha
  packaging. Treat the partial output separately from completed runs.
- [x] Build context model, correction and prediction. Reduce wrong
  changes. Fix learning email components. Test UK and US tries, touch
  layout, vetoes, private fields, races, cancellation and undo.
- [x] Connect layout, touch, editor, gestures, clipboard, voice, model
  management and settings in Android. Keep all inference off main.
- [x] Check conservative cleaning, sensitive and unsupported clips,
  recursion, denied writes, disabled modes and history retention.
- [x] Exercise real IME selection and typing on API 30 AOSP x86-64.
  Copy from a separate test app and use Android's own paste with and
  without sensitivity. See [device procedure](docs/testing.md).
- [x] Diagnose missing suggestions on device. aapt stripped .gz names.
  Switch to .gzip, verify byte identity and install the swipe pack.
  Five instrumentation tests passed, including
  neural recognition on 32 real traces, VAD and BaseInputConnection.

## Integration, tuning and release

- [ ] Verify corrected ordinary typing, accepted alternatives, fast
  taps, cancellation, ordered swipes, predictions and implicit spaces.
- [ ] Verify focus and lifecycle boundaries, sensitive input, history,
  memory pressure and Android permission and model failure paths.
- [ ] Inspect small screens, both orientations, dark theme, accessibility,
  numbers, symbols, long presses, settings, editing and emoji.
- [ ] Stress and measure gesture, tap and speech quality, latency and
  memory. Investigate high OOV error, conversational prediction,
  Parakeet errors and UI thread stalls. Compare on development data.
- [ ] Reconcile notices, dependencies, provenance, APK contents, backups
  and offline behaviour. Check alignment, signatures and reproducibility.
- [ ] Audit original requirements independently. Correct outstanding
  implementation and test gaps, refresh user and technical guides,
  inventory, checklist, configuration and automated documentation checks.
- [ ] Run full native, JVM, device, lint, debug and release verification.
  Produce an installable APK, checked patch and matching message.
  Record remaining hardware and external limitations explicitly.

Software emulation is available without KVM. Keep model-dependent tests
on a dedicated profile. Gradle connected tests may uninstall the target.
Use direct instrumentation after model setup as in the test guide.
Do not extrapolate host times to ARM devices or claim parity with Gboard.

### Latest device findings

- [x] AOSP API 30 fixture accepted automatic case, displayed candidates,
  corrected Teh, predicted after The and restored Teh on backspace.
  A T-to-E swipe inserted Tee with three alternatives.
- [x] Remove confusing “installed” label on absent pack sizes. Protect
  pauses ending immediately after a 12-second segment split.

- [x] Fix misleading pack sizes, paging controls and per-pack locking.
  Regression tests reproduced and fixed same-size corruption status
  and swipe blocked by an unrelated speech transfer.
- [x] Reproduce a negative sample length at a fading pause across the
  12-second cut. Preserve bounded windows in all 34 shorter pauses.
- [x] Exercise Whisper tiny.en. Isolate microphone permission task.
  Exercise grant, listening and stop after silence with no inserted
  text. Check denial again and real reference PCM in instrumentation.
- [x] Verify ONNX graph contracts, release runtime hashes, manifests,
  JNI alignment on both ABIs and debug ZIP alignment. Identify exact
  GPL swipe library v0.5.2 source, preserve dependency notices.
- [x] Combine counts with optional neural next-word ranks. Reproduce
  14,534 vs 11,926 top-three hits on 49,128 text development targets.
  Prewarm optional model independently. Check prediction on device.

- [x] Reproduce a quick separator beating the final spelling result.
  Apply a late correction within 200 ms only if still safe. Verify
  undo, stale edits, more input, expiry and session closure on JVM.

- [x] Replay AMI ES2004a plus DEMAND cafeteria audio with the actual
  speech pipeline. Collect all five sets of timing and WER results.
- [x] Reproduce missed hyphenated dictionary words. Restore internal
  hyphen lookup and add tests for both English and personal words.
- [ ] Compare secondary forms and name coverage on dev only. Recheck
  tap changes, memory and speed before deciding on the dictionary.

- [x] Compare spelling variants on 10,000 dev traces. Pack sibling
  nodes for direct lookup, expose alternate apostrophes and add
  filtered technical terms, names and training spellings. Record
  the costs in memory and lost tap corrections. Rebuild GB and US.
- [x] Reproduce dictionary generator output and original context
  counts. Include CSpell notices. Confirm additions and exclusions
  in native tests. See docs/benchmarks.md for comparable results.
- [ ] Run all dev stress variants and repeat the held-out evaluation
  after freezing changes. Investigate model response to clean audio
  and previews. Keep host results and device outcomes separate.

- [x] Reproduce a private or expired clip reappearing after a URL
  rewrite. Prevent capture of the new system timestamp, refresh the
  open panel on expiry and validate paste eligibility. Ten clipboard
  unit tests pass. Verify the cross-app sequence again on Android.

- [x] Recheck input flags and predictions. Support TYPE_NULL key events
  and editor-owned completions. Guard known absolute cursor offsets
  and avoid all-caps text when a read fails. Chain accepted predictions.
  Seventeen TypingTest cases passed with the model-enabled JVM suite.
- [x] Exercise cancellation while a model opens, concurrent capture and
  load errors and a blocked recorder. Suppress queued UI events after
  failure. Eight VoiceTest cases passed with the native VAD.
- [ ] Run cross-app fixture instrumentation, including raw copy,
  sensitive clipboard, Android paste and recorded gesture input.
  Instrument Android for recognition with one thread under TCG.

### Device and language follow-up

- [x] Compare all five input stress conditions on the 54,269 dev
  gestures. Top-one 92.32% reference and 92.24% sequential. Include
  full measurements and timing limitations in docs/benchmarks.md.
- [x] Obtain the CC BY 4.0 Vertanen and Kristensson IUI 2023 data.
  Compare 15,305 dev_word targets using counts and offsets with and
  without neural context. Improvements in corrected words from 12,342
  to 12,375 and wrong changes from 148 to 140. Cache predictions on
  the language thread for one context. Build, CTest and JVM passed.
- [x] Verify separate editor private flags, password typing, number
  keys, corrections, undo, chaining, clipboard metadata and standard
  paste on API 30. Rechecking models no longer unloads unrelated
  engines. See the privacy and architecture guides.
- [ ] Isolate cross-app swipe timeout. First cold open took about
  79 seconds under concurrent emulation. A second replay inserted
  zero characters. Keep Android editor verification separate from
  direct model inference. Recheck an idle emulator.
- [ ] Compare raw and smoothed gestures. Test touchscreen cost changes
  against phone development taps, synthetic errors and intact words.
  Freeze the selected rules before the phone test_word evaluation.
- [ ] Check cut handling on additional speech. The original 12 s
  recurrent boundary gave 83 errors over 352 words on v3 versus 8
  when reset. Investigate preserving continuity across segments.
