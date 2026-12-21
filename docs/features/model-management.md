# Local model files

ModelStore.kt stages imports in a private folder and verifies the
length and SHA-256 of each file against assets/catalog.tsv. A directory
rename publishes a complete model. Startup discards incomplete imports
and restores a previous directory if publication was interrupted.
Opening a model verifies the hashes again before native parsing.

A model ZIP must contain exactly the files named by the catalogue.
Unexpected members, embedded libraries, duplicate paths and excessive
output fail validation. Extraction uses names from the application.
Whisper accepts individual supported GGML files. Allow free space for
the new copy plus 16 MiB. Re-import to recover a damaged model.

## Preparation on a separate computer

The optional Gradle task below fetches separately licensed weights on
the development computer. No model is included in the application.
Review the weight licence before selecting a pack.

    ./gradlew prepareModel -Pmodel=SWIPE

Choose SWIPE, PARAKEET, ULTRA, TINY, BASE or SMALL. Copy the file from
build/models to the phone. To use files already downloaded, add
`-Pfrom=/path/to/files` with paths matching the catalogue. Do not
redistribute these packs as part of the GPL source.

- [FUTO Swipe Model][swipe] uses a separate [weights licence][terms].
  With this pack installed, swipe is powered by FUTO Swipe technology.
- [Parakeet v3][v3] and [Ultra][ultra] exports use CC BY 4.0.
- [Whisper models][ggml] are English tiny, base and small GGML files.

Open DBoard → Local models. Choose Import model under the relevant
name. Select the local file with Android’s document picker. Wait for
verification. Verify installation rechecks every file. Replace model
keeps the original until publication. Remove model deletes the private
copy. A system picker or process interruption can require a retry.
Switch engines under Voice input. Storage figures show uncompressed
files. No broad file access permission is required.

[swipe]: https://huggingface.co/futo-org/futo-swipe
[terms]: https://huggingface.co/futo-org/futo-swipe/blob/main/LICENSE.md
[v3]: https://huggingface.co/istupakov/parakeet-tdt-0.6b-v3-onnx
[ultra]: https://huggingface.co/Olicorne/parakeet-tdt-0.6b-v3-ultra-onnx
[ggml]: https://huggingface.co/ggerganov/whisper.cpp

Android 11's system picker successfully installed SWIPE.zip and
ggml-tiny.en.bin in the emulator. The pack card shows required space
even when the pack is absent. The total at the top counts existing
files. The quick inventory checks lengths first. Verification marks
damaged files unavailable for this process until repaired. Every
fresh load still checks the full hash. Use Remove model to clear an
incomplete installation.

The import caps the compressed stream at expected bytes plus 2%
and 1 MiB, in addition to checking the exact uncompressed file sizes.
Locks are per pack. A slow speech import cannot delay opening a
different, installed swipe pack. ModelStoreTest exercises this race.
