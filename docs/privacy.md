# Privacy and offline use

DBoard works without an account or a network connection. Typing,
correction and local suggestions work immediately. Swipe and voice
use [separate files](features/model-management.md). You can prepare
them on another computer and transfer them over USB. Select local
storage in Android's picker. A cloud-backed document provider can
use its own network access if you choose a remote file.

## What leaves the keyboard

- The active Android editor receives keys, selection changes, text and
  requested editor actions. Its app controls what it does with the text.
  This also applies to a pasted clip and the final dictation result.
- By default, the selected keyboard can replace the **system** clipboard
  with cleaned text. Apps with clipboard access may see that change.
  To stop automatic reads entirely, turn off both options in
  [Clipboard](configuration.md#clipboard).
- Android controls the input method, file picker, system settings,
  spoken accessibility feedback, microphone and OS clipboard prompts.
  There is no keyboard network client, cloud sync or analytics service.
  The app does not log typing, voice, clipboard contents or predictions.

## What stays on the device

| Data | Lifetime | Control |
| --- | --- | --- |
| Preferences | App data | [Settings](configuration.md) |
| Saved words | App data | Personal dictionary → Clear words and learning |
| Learning evidence and vetoes | Memory | Clear words and learning |
| History | Memory, up to 24 entries | Clipboard → Clear history |
| Model files | Private, excluded from backup | Local models → Remove model |
| Audio | Active capture and bounded work queue | Stop or cancel |
| Drafts | Current recognition job and panel | Cancel or leave editor |

Learning and history start **off**. A process restart clears memory
history and evidence. Clearing history does not clear the Android
clipboard. Clearing app storage removes settings, saved words and
imported models. Copies outside the app, such as Downloads, remain.
The manifest disables backups. The Android 12 extraction rules also
exclude app files, preferences and databases from cloud backup and
device transfer. The dictionary screen requests secure window mode.

## Sensitive input

Password flags disable reading surrounding text, suggestions, learning,
dictation and clipboard tools. Private input, including Android's
no-personalised-learning flag, can still use general local predictions
and swipe. It excludes personal vocabulary, learning, voice and
clipboard tools. Literal fields skip word features. An editor that
mislabels a password field as ordinary text bypasses those signals.
See [editor sessions](technical/input-method.md).

Marked sensitive clips and unsupported formats are skipped. Automatic
access is suspended in private fields. Previously copied eligible links
may be cleaned on a later access. See [clip handling][clip] for the
limits of access, timing, metadata and concurrent copies.

Voice input requests RECORD_AUDIO on demand. No other permission is
requested in the keyboard APK. Audio, text and model state can remain
temporarily in process memory. Cancellation invalidates the destination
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
