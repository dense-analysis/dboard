# Local models

## Download in DBoard

The optional [offline build](../building.md#apk-without-internet-permission)
omits Internet permission. With that APK, use installed models or
[restore a saved copy](#keep-an-offline-copy). The steps below apply
to the standard APK.

Open **DBoard → Local models** and choose the packs you want. No
account, computer, browser or file picker is needed. Ordinary typing
works without any of them.

[Model list](../images/models.png) ·
[Progress](../images/model-progress.png) ·
[Notification](../images/notification.png) ·
[Ready offline](../images/models-ready.png)

| Download | Approximate size | Purpose |
| --- | ---: | --- |
| English swipe | 10 MB | Swipe and word context |
| Parakeet Ultra | 668 MB | Recommended dictation |
| Whisper small.en | 488 MB | Alternative English dictation |

Only one voice model is needed. In [host tests](../benchmarks.md)
Ultra had the lowest error rate on the sampled clean audio and
meeting speech. Small.en did better than the smaller Whisper models
on the noisy meeting but ran more slowly. Results vary by device.
Existing installations of earlier models remain selectable.

1. Tap a model to open its details. Review the size, publisher,
   source and licence in [light](../images/parakeet.png) or
   [dark](../images/parakeet-dark.png) mode. Tap Read model terms
   on any model and use Back to return. Viewing details or reading
   a licence never starts a transfer.
2. Tap Download. Transfers can use mobile data. On Android 13 or
   newer, allow notifications for a quiet progress bar. You can
   decline and still download. Switch apps whenever you like.
3. Tap the notification to reopen Local models. Expand it for Pause,
   or tap Pause download in DBoard. The notification goes away when
   the job ends. Look in Local models for the result.
4. Tap an installed entry to verify or remove it. Confirm removal
   inline or use Back to cancel. Select **Use for voice input** to
   override Automatic. The first installed voice engine works
   immediately. Swipe can be toggled under Typing.

### Verify installation

On Model details, tap **Verify installation**. The spinner shows that
DBoard is checking each local file against its expected SHA-256 hash.
A tick and **Verified** mean every file passed. An X and a popup
explain a failed check. Stay on the page to retry or download a repair.
Verification works offline and never starts a download.

### Keep an offline copy

An ordinary update keeps installed models. Before a reinstall, a
change of signing key or a phone move, you can also keep each model in
a file on the phone.

1. In **Local models**, open the installed pack. Tap **Save offline
   copy**. Choose local device storage in the Android file picker.
2. Keep DBoard open until **Offline copy saved** appears. Each file
   needs about as much space as the installed model. Repeat for
   any other model you want to keep.
3. In the new installation, choose **Local models → Restore offline
   copy**. Select the saved `.dboard` file. DBoard identifies the
   model and checks the contents before installing it.
4. After **Model restored**, open the pack to verify it or choose
   it for voice input. A model you saved stays in the location
   you chose until you delete that file yourself.

An offline copy contains the selected model only. It cannot recover
your words, settings or clipboard. The receiving app must support
the same model files. A damaged or incomplete copy cannot replace
a working pack. If interrupted, choose the saved file again. Delete
unfinished copies in the file manager before making a new one.

### Recovery

Install updates over the existing DBoard with the same package ID and
signing key. In particular, debug builds made on different computers
can use different keys. If Android rejects the update, keep the installed
app and rebuild with the original key. Uninstalling or clearing storage
deletes the private models and personal words. Neither can be restored
from the cloud.

Allow the storage check to finish after an update. If it fails, tap
**Check again**. On startup DBoard checks for interrupted installations.
It can restore the previous model, recover a complete older staging
folder or finish installing a fully downloaded pack offline. Recovery
checks the hashes against this build's catalogue. A failed recovery for
one model leaves the other packs available.

After a pause, lost connection or process restart, open the model
and tap Resume download. DBoard keeps completed files and requests
the missing bytes. If a server ignores the range request, that file
restarts. Discard download frees the space. A pending read can take
a moment to stop. There is no automatic restart after a force stop.

If progress is hidden, check Android's notification settings for DBoard
and the Model downloads channel. Local models always shows progress.
Android and some battery savers may interrupt long transfers.

For a new pack, free the listed storage plus 16 MiB. A partial file
counts towards the total. A repair can need much less space. Check
connectivity if an operation stalls. If Android
cannot verify the HTTPS connection, check the clock and try another
network. Retry with the same button. An invalid file is rejected and
must be fetched again. If the provider removes the pinned version, an
updated catalogue and APK are needed. No alternate mirror is selected.
See [privacy](../privacy.md) for request details. On a new phone,
restore a local copy or download the pack again.

## How verification works

HuggingFace.kt sets the model locations for DBoard. The
public HTTPS addresses use the immutable revisions in the
[licence register](../technical/dependency-licences.md). Redirects
are checked against allowed Hugging Face hosts. Android validates
TLS. ModelJobs owns the transfer across rotations. ModelStore keeps
partial files in private, backup-excluded storage. It bounds writes,
checks the length and SHA-256 of every file, including previously saved
data, and publishes only the complete pack. A partial model is never
passed to the native decoder. See [tests](../testing.md).

Each model opens only after another full hash check. The inventory
normally checks sizes for speed. For a damaged pack, tap Download.
DBoard checks which files in the damaged pack it can reuse. A missing
small file need not trigger another large encoder transfer. Allow
space for the missing bytes plus the reserve. For an older pack no
longer offered, choose another model. Locks are per pack so a speech
transfer cannot delay opening swipe.

Verified components stay in place during the transfer. Pausing or
discarding the repair leaves them untouched. When all missing files
are ready, DBoard rechecks the retained files and moves them into
the new pack before publication. This works on Android devices that
deny hard links. If Android stops the process between moves, DBoard
can check both folders together and finish the repair offline. It
prefers a complete, verified installation or rollback copy.

## Model sources and licences

- [FUTO Swipe Model][swipe] uses a separate [weights licence][terms].
  With this pack installed, swipe is powered by FUTO Swipe technology.
- [Parakeet v3][v3] and [Ultra][ultra] exports use CC BY 4.0.
  [Moondream] post-trained NVIDIA's original model for Ultra.
  Olicorne converted and quantised Ultra for ONNX.
- [Whisper models][ggml] are English tiny, base and small GGML files.

[swipe]: https://huggingface.co/futo-org/futo-swipe
[terms]: https://huggingface.co/futo-org/futo-swipe/blob/main/LICENSE.md
[Moondream]: https://huggingface.co/moondream/parakeet-ultra
[v3]: https://huggingface.co/istupakov/parakeet-tdt-0.6b-v3-onnx
[ultra]: https://huggingface.co/Olicorne/parakeet-tdt-0.6b-v3-ultra-onnx
[ggml]: https://huggingface.co/ggerganov/whisper.cpp

## Upgrade checks

All 25 ModelStoreTest cases passed on the host. Tests replace a catalogue,
recover over a same-size corrupt target, interrupt publication, reuse a
verified component and preserve a paused transfer. Other cases restore
into empty storage, omit unrelated files, interrupt copying, simulate
low space and reject altered or truncated copies. A repair with room
for only the missing component and the reserve passed. The tests also
change a file's length after a pause, interrupt the final moves and
reject a component altered during repair. The debug build and
APK audit passed. Android 11 instrumentation saved and restored both
FUTO and Parakeet Ultra through a local MediaStore document. It
intercepted the picker result, checked the request flags and opened
the verified pack after each restore.

The same Android 11 image denied a hard link during development.
The final repair test used private app storage, a two-file example
and a simulated free-space limit of 16 MiB plus nine bytes. DBoard
fetched just the nine missing bytes. The original component kept
the same inode after publication. Separate [upgrade tests][upgrade]
checked every byte of the real packs across APK changes. These tests
do not simulate wiping private storage or changing the signing key.

[upgrade]: ../testing.md#preserving-choices-and-models-27-december-2026
