# Feature inventory

This is the user-facing inventory for DBoard 0.3.0. All features require
Android 9 or later on a supported ABI. Unless specified, a feature is
fixed and needs no permission or external model. **Implemented** means
code is connected. **Verified** means the listed behaviour was exercised.
Verification of a component is distinct from full phone validation.
[Testing](testing.md) gives the scope. See [settings](configuration.md)
for all selectable values and [checklist](checklist.md) for acceptance.

## Setup and everyday typing

- **Implemented** — [Keyboard setup](installation.md). The launcher
  opens Android's enable and selection controls. The user must select
  DBoard. Android owns the default input method setting. Switching
  back and forth was [tested on Android 11](testing.md#switching-keyboards).
- **Verified** — [QWERTY](features/keyboard-layout.md). A three-row
  grid above a control row commits ordinary taps to another app.
  Portrait search field exercised on API 30.
- **Implemented** — [English variants](features/dictionaries.md).
  English (UK) by default. Select English (US) in Typing for alternate
  frequencies, currency keys and spacebar label.
- **Verified** — [Shift and caps lock](features/touch-typing.md).
  Tap for one letter or hold while typing several capitals. Double-tap
  or hold and release Shift alone to lock. Starts unlocked. Tested
  [across apps on Android 11](testing.md#holding-shift).
- **Implemented** — [Editing](features/touch-typing.md). Hold
  backspace to repeat. Enter requests the appropriate action.
- **Implemented** — [Symbols and accents](features/touch-typing.md).
  Hold and slide from a key. ?123 and the secondary symbols page
  expose punctuation, currency and digits.
- **Implemented** — [Input types](features/keyboard-layout.md).
  Email, URL, numeric, date, phone, password and literal editors get
  specific layouts or policies automatically. Supports key-only
  input and defers to editors providing their own completions.
- **Verified** — [Automatic case](features/touch-typing.md).
  Sentence capitals by default. Toggle in Typing.
- **Implemented** — [Double-space full stop](features/touch-typing.md).
  On by default in ordinary text. Toggle in Typing.
- **Implemented** — [Cursor and selection](features/gestures.md).
  Drag on space. Hold then drag to select. Needs editor support.
- **Implemented** — [Delete words](features/gestures.md).
  Drag left on backspace to preview a count, then release.
- **Verified** — [Emoji](features/emoji.md). Hold comma for
  categories and skin-tone choices. Android provides glyphs.
- **Verified** — [Emoji search](features/emoji.md). The search
  field matches English names and common aliases locally. The arrow
  backs out of search and returns to the keyboard.
- **Verified** — [Recent emoji](features/emoji.md). Keeps up to 24
  distinct selections locally by default. Clear in the picker or turn
  off Remember recent emoji in Typing. Excluded in private fields.
- **Partially implemented** — [Accessibility](features/accessibility.md).
  Labels, focus and activation are available. Action menus include
  accents, selection, movement, word deletion and caps lock.
  Full exploration still needs phone review.

## Language and suggestions

- **Verified** — [Local dictionary](features/dictionaries.md).
  Both English lists are built in. Tested through C++ and JNI.
- **Verified** — [Corrections](features/autocorrection.md).
  On by default in ordinary text. Toggle Auto-correction in Typing.
  Backspace restores the last correction and vetoes a repeat.
- **Implemented** — [Word completion](features/autocorrection.md).
  Entered spelling and alternatives appear above the grid. Tap to
  accept. Optional neural context reuses next-word suggestions.
  Disabled in literal and sensitive editors.
- **Verified** — [Next word](features/predictions.md). Local
  counts plus the optional swipe pack. The top choice appears in
  the centre and follows Shift. Tap successive predictions to
  append separated words. On by default. Toggle in Typing.
- **Implemented** — [Personal dictionary](features/personalisation.md).
  Empty initially. Open Personal dictionary to add, remove or clear
  local words. Internal apostrophes and hyphens work.
- **Verified** — [Learning](features/personalisation.md).
  On by default. DBoard remembers names and word choices on the device.
  Turn off Learn from typing in Typing to opt out. Hold a suggestion
  and drag it to the bin to remove it.
- **Implemented** — [Private fields](privacy.md). Private input disables
  personal data and clipboard tools. Passwords also skip surrounding
  text and hide swipe trails. Private fields get one final transcript.

## Recognition

- **Implemented** — [Swipe](features/swipe-typing.md). On by
  default with the external FUTO Swipe Model. Toggle in Typing.
  Works on letter keys. Offers alternatives in readable ordinary text.
  Backspace deletes one character. Choose an alternative to replace
  the word at the cursor. The dictionaries include names, technical
  terms and compounds.
  Sustained jitter is filtered on the recognition worker.
  Model opening leaves the dictionary worker available. Gestures
  can time out when taps follow. See [measurements](benchmarks.md)
  and [alpha checks](testing.md).
- **Implemented** — [Local dictation](features/speech-recognition.md).
  Tap the microphone in any text field. In ordinary editors, words go
  straight into the app as you speak. The keys stay available. A tap or
  swipe ends recording. Search and terminal fields get one finished result.
  Numeric keypads omit both recognition controls.
  Requires RECORD_AUDIO and one speech pack.
- **Implemented** — [Speech engines](features/speech-recognition.md).
  Automatic mode prefers Parakeet Ultra. Whisper small.en is the
  alternative download. Select any installed model under Voice input,
  including existing Parakeet v3 and Whisper tiny.en or base.en.
- **Implemented** — [Silence and revisions](features/speech-recognition.md).
  Speech detection, recognition and segmentation run during dictation.
  Stop after silence defaults to 4 seconds in Voice input. Parakeet
  v3 resets its decoder between windows while keeping the transcript.
- **Implemented** — [Model retention](features/speech-recognition.md).
  Keep the speech engine for 1 minute by default. Adjust in Voice input.
- **Verified** — [Downloads](features/model-management.md).
  Local models offers English swipe, Ultra and small.en. INTERNET
  is required. Open model details to download, pause or resume,
  discard partial data and manage installed models. No automatic fetch.
  All three packs verified on the host. Android setup was exercised
  on an emulator with a test proxy. See [coverage](testing.md).
- **Verified** — [Background downloads](features/model-management.md).
  Confirmed transfers continue while using other apps. The temporary
  foreground service shows quiet progress with Pause. Allow notifications
  in Android settings for visibility. Verified on Android 11.
  See [permissions](building.md) and [coverage](testing.md).
- **Implemented** — [Model files](features/model-management.md). No
  packs installed by default. Verify, select or remove in Local models.
  Updates keep previously installed models and voice preferences.

## Clipboard and appearance

- **Implemented** — [Clipboard](features/clipboard.md).
  The strip opens Android's current supported text for paste.
  Access depends on Android clipboard policy.
- **Verified** — [Paste image](features/clipboard.md). A compatible
  editor can receive one recently copied image by tapping its preview.
  On by default under Clipboard → Show copied image previews.
  Uses Android's temporary clipboard grant without photo access.
  Verified in the Android 11 editor fixture. Real messaging apps vary.
- **Implemented** — [History](features/clipboard.md). Off by default.
  Retention defaults to 1 hour from the source copy. Configure or
  clear in Clipboard. The panel rechecks expiry before paste.
- **Verified** — [URL rules](features/link-cleaning.md).
  Tested on the JVM, including protected links and idempotence.
- **Verified** — [System cleaning](features/link-cleaning.md).
  On by default. Toggle Remove tracking parameters from copied links
  in Clipboard independently of history. Android 11 standard paste tested.
- **Verified** — [Theme](features/appearance.md). Dark by default.
  Select Light, Dark or Follow system under Keyboard → Theme.
  The keyboard, settings and system navigation area share the chosen
  background. System navigation styling depends on the device.
- **Implemented** — [Size](features/appearance.md). Height 100%,
  permanent number row off. Both configurable under Keyboard.
- **Implemented** — [Haptics](features/appearance.md). System by
  default. Set feedback in Keyboard. Requires haptic hardware.
- **Verified** — [About and licences](licensing.md).
  The launcher links to the GPL, notices and credits. Local models
  also shows terms before downloading. Android 11 navigation tested.
