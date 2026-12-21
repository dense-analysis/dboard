# Local models

## Download in DBoard

Open **DBoard → Local models**. No
account, computer, separate browser or file picker is needed. Choose
the packs you want. Ordinary typing works without any of them.

[Model list](../images/models.png) ·
[Progress and pause](../images/model-progress.png) ·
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
   [dark](../images/parakeet-dark.png) mode. For English swipe,
   tap Read model terms and use Back to return. Viewing details or
   reading a licence never starts a transfer.
2. Tap Download. The transfer can use mobile data. Keep this page
   open. It shows progress and checks each file before activation.
3. To stop, tap Pause download or leave this page. Resume keeps
   completed files and requests the missing bytes. If a server ignores
   the range request, that file restarts. Discard download frees the
   space. After a process restart, return here and tap Resume.
4. Tap an installed entry to verify or remove it. Confirm removal
   inline or use Back to cancel. Select Use for voice
   input to override Automatic. The first installed voice engine works
   immediately. Swipe can be toggled under Typing.

### Recovery

Free the listed storage plus 16 MiB. A partial file counts towards
the total. Check connectivity if an operation stalls. If Android
cannot verify the HTTPS connection, check the clock and try another
network. Retry with the same button. An invalid file is rejected and
must be fetched again. If the provider removes the pinned version, an
updated catalogue and APK are needed. No alternate mirror is selected.
See [privacy](../privacy.md) for request details. When changing phones,
install the packs again on the new device.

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
initially checks sizes for speed. If verification fails, remove
the damaged model and download it again. The update keeps existing
models until a replacement passes verification. Startup recovers
interrupted publications and clears obsolete staging files. Locks
are per pack so a speech transfer cannot delay opening swipe.

## Model sources and licences

- [FUTO Swipe Model][swipe] uses a separate [weights licence][terms].
  With this pack installed, swipe is powered by FUTO Swipe technology.
- [Parakeet v3][v3] and [Ultra][ultra] exports use CC BY 4.0.
- [Whisper models][ggml] are English tiny, base and small GGML files.

[swipe]: https://huggingface.co/futo-org/futo-swipe
[terms]: https://huggingface.co/futo-org/futo-swipe/blob/main/LICENSE.md
[v3]: https://huggingface.co/istupakov/parakeet-tdt-0.6b-v3-onnx
[ultra]: https://huggingface.co/Olicorne/parakeet-tdt-0.6b-v3-ultra-onnx
[ggml]: https://huggingface.co/ggerganov/whisper.cpp
