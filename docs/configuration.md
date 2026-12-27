# Settings reference

Open DBoard from the launcher, tap the settings gear or hold the
clipboard button. Changes apply to the keyboard in this Android
profile. DBoard stores preferences privately.
See [features](features.md) for verification status.

## Keyboard

- **Theme** defaults to Dark. Choose Light for a pale background
  or Follow system to match Android's day and night mode. This applies
  to settings and the keyboard. Updates keep your saved choice.
- **Keyboard height** defaults to 100%. Choose 80, 90, 100, 110, 120 or
  130 percent. Short screens impose a cap to leave room for the editor.
- **Number row** is off. Enable it for digits above QWERTY.
- **Keypress feedback** uses System by default. Soft, Firm and Off
  select another Android haptic effect or disable it. Android settings
  and the device vibrator determine the actual sensation.

## Typing

- **Language** defaults to English (UK). English (US) selects a US
  dictionary and dollar instead of pound hints.
- **Swipe typing** defaults to on. It needs the local swipe pack. Off
  disables gesture decoding and its trail.
- **Auto-correction** is on. Turn it off to keep suggestions without
  automatic replacements when typing a separator.
- **Next-word suggestions** is on. If installed, the local English
  pack helps rank predictions and typed spellings even with Swipe
  typing off. Turning predictions off hides next words. Spelling
  suggestions still use the built-in dictionary and context counts.
- **Automatic capitalisation** is on. It respects text field policy
  and sentence or word boundaries.
- **Double-space full stop** is on. Two spaces within 700 ms after a
  letter or digit produce a full stop and a space.
- **Learn from typing** is on. Names and word choices in context can
  improve suggestions. Turning it off clears pending name evidence and
  stops using and updating personal counts. Saved words stay available.
- **Remember recent emoji** is on. The [emoji picker](features/emoji.md)
  stores the last 24 distinct selections on this device. Turn this off
  to clear them and stop saving. Private fields never show or update
  recents. This setting is independent of Learn from typing.

## Personal dictionary

Add word accepts up to 32 characters, including English letters,
internal apostrophes and hyphens.
Select an entry to remove it. While typing, hold a suggestion and
drag it to the bin. Release elsewhere to cancel. Add a hidden word
again to allow it. Clear words and learning removes all saved entries,
counts, exclusions and correction rejections.
The list starts empty. [Personalisation](features/personalisation.md)
explains the limits.

## Clipboard

- **Remove tracking parameters from copied links** is on. It can
  replace the system clipboard even with history off. See the
  [cleaning rules](features/link-cleaning.md).
- **Show copied image previews** is on. A compatible editor gets a
  [paste button](features/clipboard.md) for a recently copied image.
  Switching it off prevents automatic image previews. It does not
  change text history or link cleaning.
- **Clipboard history** is off. Turn it on for up to 24 distinct plain
  text items in RAM. Turning it off clears history. Enabling cleaning
  after it was off also clears history.
- **Keep clips for** defaults to one hour. Choices are 5 minutes,
  15 minutes, 1 hour, 4 hours and 1 day. Items can expire sooner when
  the app process ends. Clear history leaves the system clip alone.

## Voice input

- **Recognition engine** defaults to Automatic · prefer Parakeet.
  Choose any installed speech model. Automatic checks Parakeet Ultra,
  Parakeet-TDT 0.6B v3, Whisper small.en, base.en and tiny.en in
  that order. Removing the preferred engine selects an installed one.
  If a model cannot start, DBoard tries the remaining installed models
  in this order without changing the preference.
- **Stop after silence** defaults to 4 seconds. Choose 2, 4, 8 or 15
  seconds, or Manual stop. Automatic modes also stop after 15 seconds
  with no initial speech.
- **Keep model in memory** defaults to 1 minute. Choose Unload
  immediately, 30 seconds, 1 minute, 5 minutes or 15 minutes. Longer
  retention can avoid loading costs on subsequent dictation. Android
  memory pressure or cancellation can release a model earlier.

## Local models

On the [offline APK](building.md#apk-without-internet-permission)
choose **Restore offline copy** to add a model. Downloads and
notification settings below apply to the standard APK.

There are no installed models by default. Choose English swipe,
Parakeet Ultra or Whisper small.en. Open model details to review the
licence and size, then tap Download. You can switch apps.
Pause download keeps partial files. Resume download continues a transfer.
Discard download deletes the partial copy. Completed downloads
are available offline.

Use for voice input selects an installed engine. Verify installation
checks sizes and hashes. Remove model deletes the private copy.
See [installation](features/model-management.md).

### Model downloads in Android settings

Under **Apps → DBoard → Notifications**, enable Model downloads to
see a quiet progress bar with a Pause action. On Android 13 or later
new installs need permission to show it. Allow or decline when
starting a download. You can change this later. Turning notifications
off hides progress outside DBoard and leaves downloads running.
