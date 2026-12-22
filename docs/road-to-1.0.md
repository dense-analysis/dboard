# What remains for DBoard 1.0.0

**Recommendation on 22 December 2026** — keep the current release in
phone testing. The application has the daily typing features. The biggest
risks are losing edits during lifecycle changes, privacy on a real device,
cold model behaviour and the path to a signed, maintainable public build.

This is a proposed release decision for the current product. The single
APK downloads models on request. Recognition remains local. Keep the
[acceptance checklist](checklist.md) for the detailed backlog and the
[feature list](features.md) for current defaults and evidence.

## First address data loss, crashes and privacy

- [ ] Recheck switching to another keyboard and back during composition,
  a queued swipe, microphone capture and transcription. Repeat across
  apps, locked screens, rotation, process recreation and memory pressure.
  Reject stale callbacks. Keep the user's text, selection and settings
  intact. Confirm recorder release and no extra insertions.
- [ ] Test passwords, private editors, email, URLs and code fields in
  real apps. Verify learning, history, clipboard previews, recordings
  and logs against the [privacy contract](privacy.md). Check the clear
  controls and backup exclusions after restarting.
- [ ] Observe the signed build with a controlled network. Only explicit
  download or resume should send requests. Check partial downloads,
  failure and cancellation. Then disconnect and exercise ordinary
  typing, predictions, swipe and both speech engines.
- [ ] Recheck system paste after rapid clipboard changes, protected URLs
  and sensitive content. Test screenshots and Signal with a third-party
  content provider, expired grants and revoked access.

## Establish everyday quality on hardware

Use the supported Android 9 baseline, a current Android device and an
ARM64 phone with limited memory. Include 16 KiB page support and the
actual keyboards people switch between. Record device, OS, configuration,
pack revisions and failures without recording private input.

- [ ] Test rapid two-thumb typing, adjacent keys, autocorrect undo,
  rejected words, learning, deleting, cursor moves and selection in
  English UK and US. Try both orientations, gesture and button navigation,
  large text, TalkBack and haptics. Check key edges and toolbar clipping.
- [ ] Start with no packs. Measure first swipe after install and cold
  restart, rapid words followed by taps, alternatives and missed edits.
  The current tap wait is bounded and can drop a slow gesture. Prioritise
  this failure over further tuning on synthetic noise. Check names and
  repeated letters. Report real devices separately from [replay][bench].
- [ ] Test Ultra and small.en with a live microphone in quiet and noise.
  Include British English, long pauses, long sessions, punctuation,
  Bluetooth changes, interrupted calls, permission denial and cancellation.
  Capture startup, latency, memory, storage and battery impact. Verify
  that low-memory failure returns to typing and releases resources.
- [ ] Download each pack through normal phone TLS. Interrupt and resume
  while another app is open. Cover denied notifications, full storage,
  Android 15 service timeouts, corrupted files, model removal and upgrades.
  Recheck the public pack locations, lengths, hashes and terms.

## Ship and support the selected build

- [ ] Resolve reproducible blockers and review [tests](testing.md),
  lint warnings and remaining checklist items. Repeat clean install and
  upgrade from a previous build signed with the intended key. Confirm
  dictionary, clipboard settings and model retention. Allow space for
  native extraction. Document recovery without deleting local data.
- [ ] Establish publisher signing and backup custody before public
  distribution. Today's evaluation key is unsuitable for publication.
  A different key prevents a normal in-place update of evaluation builds.
  Warn testers before uninstalling, which removes private app data.
- [ ] Follow the [release review](release.md). Rebuild from the exact
  source archive. Verify permissions, signature, both ABIs, alignment,
  dependency hashes, model terms and notices. Publish matching sources
  and installation instructions beside the signed APK. Verify anonymous
  access and recoverable screenshots with [Git LFS](git-lfs.md).
- [ ] Check the target SDK and distribution terms for the chosen channel.
  Publish known device limitations, release notes and a way to report
  issues without sharing typed text, recordings or personal screenshots.

There is no measured comparison to Gboard. Neither a parity claim nor a
longer list of models is needed to decide whether the current keyboard
is reliable. Record the outcome of each check before tagging 1.0.0.

[bench]: benchmarks.md
