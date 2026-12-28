# Privacy and offline use

DBoard works without an account or a network connection. Typing,
correction and local suggestions work immediately. Swipe and voice
use [separate files](features/model-management.md).

## Network access

The [offline APK](building.md#apk-without-internet-permission)
requests only microphone permission and has no download service.
Install it in place with the same signing key or transfer saved model
copies using the local picker. The editor receiving your text and
the document provider keep their own permissions.

The usual APK requests [INTERNET][network] for model downloads.
Android grants it to the whole application, including the keyboard
process. The code
limits requests to model setup. This also applies when updating from a
version that previously lacked this permission. Recognition works
without a connection once the chosen models are installed.

Only confirming a model download or resume initiates a request. The
fixed HTTPS hosts see your IP address, requested model files, timing,
DBoard user agent and, when resuming, byte offsets. No account, keyboard
data, device identifier, audio or telemetry is sent. There is no
update polling, automatic retry or network recognition.

### Model downloads in other apps

A private service uses FOREGROUND_SERVICE and FOREGROUND_SERVICE_DATA_SYNC
to keep a confirmed transfer running when you switch apps. It stops
after completion, pause or failure. It never monitors clipboard events
or uses the microphone.

DBoard requests POST_NOTIFICATIONS on Android 13 and later when you
start a download. The quiet notification shows the model name and
progress and can appear on the lock screen per your Android settings.
You can decline. Use Local models to see progress or pause if Android
hides the notification. See [Android permissions][network] and
[model controls](features/model-management.md).

[network]: https://developer.android.com/reference/android/Manifest.permission

## What leaves the keyboard

- The active Android editor receives keys, selection changes, text and
  requested editor actions. Its app controls what it does with the text.
  This includes pasted clips and dictated text. In ordinary fields the
  app receives committed words as you speak. It can observe and keep
  earlier versions even when DBoard revises or removes them.
  Private fields, passwords, search and terminal inputs receive only
  the final result. No recording goes to the editor. DBoard does not
  send audio, transcripts or learned preferences to a network service.
- While a compatible editor is open, DBoard can ask the clipboard
  provider for the current image. That provider controls access to
  its file and can observe the read. Only tapping **Paste image**
  shares the image URI and a temporary read grant with the editor.
  DBoard never scans the gallery or saves an image to history.
- By default, the selected keyboard can replace the **system** clipboard
  with cleaned text. Apps with clipboard access may see that change.
  To stop automatic reads, turn off link cleaning, image previews
  and history under [Clipboard](configuration.md#clipboard).
- Android controls the input method, system settings,
  spoken accessibility feedback, microphone and OS clipboard prompts.
  There is no cloud sync or analytics service.
  The app does not log typing, voice, clipboard contents or predictions.

## What stays on the device

| Data | Lifetime | Control |
| --- | --- | --- |
| Preferences | App data | [Settings](configuration.md) |
| Saved words | App data | Personal dictionary → Clear words and learning |
| Word choices and name evidence | App data | Clear words and learning |
| Hidden suggestion hashes | App data | Clear words and learning |
| Correction vetoes | Memory | Clear words and learning |
| Last swipe attempts | Current editor only | Type elsewhere or leave |
| Recent emoji | Up to 24 on disk | Typing → Remember recent emoji |
| Emoji search | Current picker only | Leave search |
| History | Memory, up to 24 text entries | Clipboard → Clear history |
| Image thumbnail | In memory, up to 2 minutes | Dismiss or leave the field |
| Model files | Private, excluded from backup | Local models → Remove model |
| Saved model copies | File chosen by you | Delete with file manager |
| Partial files | Private until resumed or discarded | Discard download |
| Average tap offset | Open dictionary in memory | Disable learning |
| Swipe height totals | Open dictionary in memory | Disable learning |
| Audio | Active capture and bounded work queue | Stop or cancel |
| Speech in the app | Controlled by the receiving app | Edit in that app |
| Speech in DBoard | Current recording and editor context | Leave editor |

Saving or restoring an [offline model copy][copy] opens the Android
[document picker][picker] with the [local-only flag][local]. Choose
a folder on the phone. The storage provider you choose controls that
file, including any sync you have configured. DBoard exports only
the catalogue files for the selected model, its ID and checksums.
Copies outside DBoard remain after clearing storage or uninstalling.
The keyboard never reads a copy from the picker during inference.

[copy]: features/model-management.md#keep-an-offline-copy
[picker]:
  https://developer.android.com/training/data-storage/shared/documents-files
[local]:
https://developer.android.com/reference/android/content/Intent#EXTRA_LOCAL_ONLY

Word learning starts **on** and clipboard history starts **off**.
Turn off **Learn from typing** to stop using and updating personal
counts. **Clear words and learning** also deletes saved names and
hidden suggestion identifiers. See [local storage and removal][learn]
for what the keyboard retains, including readable spellings.

The keyboard can remember a rejected result by a salted identifier
alongside a word you explicitly corrected. It can save a bounded
integer derived from the score gap when you chose the correction.
Up to three preceding word identifiers distinguish phrases. Shorter
matches share counts. Small counters distinguish suggestions you picked
from words typed in full and corrections of the same typo.
Pending name evidence includes a capitalisation pattern. Erasing a
swipe for an immediate retry only affects the current editor. The
profile never contains gesture coordinates, raw scores or timings.

Restarting clears in-memory clips and correction vetoes. Clearing
history leaves the system clipboard intact. Clearing app storage
removes settings, learning, recent emoji and all local models.

[learn]: features/personalisation.md

Recent emoji start **on** for ordinary text. Only selected emoji are
saved, without timestamps, app names or surrounding text. Picker searches
stay in memory and never go to the target app or the spelling worker.
Clear the list in the [picker](features/emoji.md) or disable it under
[Typing](configuration.md#typing).

The manifest disables backups. The Android 12 extraction rules also
exclude app files, preferences and databases from cloud backup and
device transfer. The dictionary screen requests secure window mode.

## Sensitive input

You can dictate and swipe in every text field. Private input, including
Android's no-personalised-learning flag, excludes personal vocabulary,
learning, recent emoji and clipboard tools. Private fields get only
the finished transcript. Passwords also disable surrounding-text
reads, suggestions and the swipe trail. People nearby can still
hear you speak. An editor that mislabels a password field as ordinary
text bypasses those signals.
See [editor sessions](technical/input-method.md).

Marked sensitive clips and unsupported formats are skipped. Automatic
access is suspended in private fields. Previously copied eligible links
may be cleaned on a later access. See [clip handling][clip] for the
limits of access, timing, metadata and concurrent copies.

Voice input requests RECORD_AUDIO on demand. Audio, text and model state
can remain temporarily in memory. Cancellation invalidates the destination
and releases capture. It cannot guarantee immediate zeroing of all
copies in the OS, virtual machine or native runtimes.

## Verification

Build checks allowlist the merged permissions, components and runtime
files, compare approved package fingerprints and inspect APK contents.
The voice path disables ONNX telemetry and transcript diagnostics.
The swipe library can emit model setup paths, shapes and runtime
diagnostics. Its audited logging calls do not print input or results.
See [testing](testing.md) for APK and emulator checks. Use the
non-debuggable release build for private input. A device owner,
privileged debugger or compromised OS is outside this protection.

[clip]: technical/clipboard.md
