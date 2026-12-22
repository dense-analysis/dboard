# Component and data register

This inventory covers DBoard 0.1.3. [Notices][notices] are
shipped in assets/licenses and displayed in About and licences.
[Distribution guidance](../licensing.md) and the [build](../building.md)
describe how to provide the source and build the application.

## Android runtime graph

The direct and transitive JVM and AAR inputs below are the complete
releaseRuntimeClasspath. [Checksums][sums] pin the four artifacts.
Both debug and release builds reject changes until they are reviewed.

- [Kotlin standard library][kt] 2.1.20 and [annotations][jb] 13.0
  from JetBrains, Apache 2.0. The AAR's Kotlin request resolves to
  the app compiler's version. No Jetpack or Play services at runtime.
- [ONNX Runtime][ort] Android 1.28.0 from Microsoft, MIT, Maven Central.
  Includes libonnxruntime.so and libonnxruntime4j_jni.so. See
  ONNX-Runtime.txt and ONNX-Runtime-dependencies.txt. The latter is
  Microsoft's full release notice inventory, including components
  that may be disabled in this CPU use case. The Linux test runtime
  uses the same upstream version.
- [swipe-library][sw] 0.5.2 from FUTO's Maven registry, GPLv3.
  Tag v0.5.2 resolves to b2e39928b27bd463623fb84b4b490ab9a69b0a03.
  It includes Kotlin bindings, libswipe_jni.so and libc++_shared.so.
  The only vendored header is unmodified include/swipe_decoder/itrie.h.
  Inference sources and JNI match the e8ade0e0 Linux checkout used
  for benchmarking. The tag includes build and publishing changes.
  CMake embeds the library's models/scoring.json in engine.cpp.
  This is supplied in the GPL source tree. It shares numeric values
  with the separately licensed scoring file, but lacks the extra
  chosen_planarian entries. See [release review](../release.md).

## Native dependencies

CMake fetches the following two immutable source archives and checks
their SHA-256 digests in [audio.cmake][audio].

- [whisper.cpp][wc] with ggml at
  2eeeba56e9edd762b4b38467bab96c2517163158, MIT. Only CPU code is
  selected. See whisper.cpp.txt and Components.txt.
- [py-webrtcvad][vad] at e283ca41df3a84b0e87fb1f5cb9b21580a286b09.
  The package is MIT. The application compiles only the upstream
  WebRTC C and C++ VAD and signal processing code, BSD-3-Clause.
  WebRTC.txt contains both notices. There is no Python runtime.

The Android NDK r28c compiles DBoard with static C++ support. The
swipe library uses r30. Both packaged shared C++ runtimes match the
r30 binaries after stripping. The runtime ELF note alone reports r28.
Microsoft's libraries identify NDK r28 build 13004108. The notices
in Android-NDK.txt and Android-toolchain.txt cover r28c. The extra
r28 BSD notice is in ONNX-Android.txt. Swipe-NDK.txt and
Swipe-toolchain.txt cover r30. LLVM and libc++ include Apache 2.0
with LLVM exceptions. A toolchain-wide notice includes host tools too.
Android supplies libc, libm, libdl, libandroid, liblog and zlib.

### ONNX Runtime Android build

Both ABIs report build da9b5e364c, matching [v1.28.0][ort] at
da9b5e364c465de65c49d91e696cd6485270757f. DBoard uses CPU inference.
The full AAR includes NNAPI, XNNPACK and WebGPU provider code. Read
the pinned tools/ci_build/github/android/default_full_aar_build_settings.json
together with cmake/deps.txt and cmake/external. See the
[archive index](source-archives.tsv) for actual download URLs and
SHA-256 digests. The ort- and dawn- prefixes distinguish these inputs
from the differently versioned ExecuTorch copies.

- Eigen 1d8b82b0 uses [MPL 2.0][mpl] with file-specific notices.
  The build defines EIGEN_MPL2_ONLY. Provide the source plus both
  patches named in cmake/external/eigen.cmake. The Android supplement
  gives recipients direct source locations and additional notices.
- ONNX v1.22.0, FlatBuffers v23.5.26, Abseil 20250814.0 and DLPack
  use Apache 2.0. ONNX's own NOTICE also credits wheel build inputs.
  Protobuf v21.12 and RE2 2024-07-02 use BSD-3-Clause. MP11 from
  Boost 1.82 uses BSL-1.0. GSL 4.2.1, SafeInt 3.0.28, date 3.0.1
  and JSON 3.11.3 use MIT. Retain date.h's individual credits.
- XNNPACK 3cf85e70, FP16, FXdiv, cpuinfo and pthreadpool have identical
  top-level licence texts to the swipe versions. PSIMD uses MIT.
  Microsoft's Arm recipe selects KleidiAI 1.20.0, Apache 2.0 kernels.
- Dawn ec7b457e and Tint use BSD-3-Clause. Preserve the DEPS pins,
  ONNX Runtime patches and Khronos and WebGPU header notices. The
  archive list includes secondary build inputs, including glslang
  with its own multi-part licence and SPIRV-Tools under Apache 2.0.
  It does not imply every file in them is linked.

Microsoft's cross-platform inventory includes Intel MKL and JSON_checker
terms with restrictions. Neither appears in the Android build settings
or as an ELF dependency. A search for libmkl, mkl_ prefixes, Intel(R) MKL
and JSON_checker found no matches in either packaged libonnxruntime.so.
These checks cannot prove the absence of every statically linked object.
Keep the notices intact. Recheck the link inputs on upgrades.

### Gesture library build closure

The GPL library pins [ExecuTorch][et] v1.2.0 at
0b0e2c5cdd67c8b4396a46ea1d1aa72ffb0128d7, BSD-3-Clause.
Its Makefile applies the upstream library's XNNPACK exception support
patch. Use the recursive checkout to retain these exact gitlinks.
Include the source of linked components when conveying the APK. The
notices cover the build inputs even where the linker omits unused
operators or a particular ABI does not use a kernel.

| Module in the ExecuTorch tree | Revision | Licence |
| --- | --- | --- |
| google/XNNPACK | 3131afead790 | BSD-3-Clause |
| pytorch/cpuinfo | 8a9210069b5a | BSD-2-Clause |
| google/pthreadpool | c2ba5c50bb58 | BSD-2-Clause |
| Maratyszcza/FP16 | 4dfe081cf6bc | MIT |
| Maratyszcza/FXdiv | b408327ac2a1 | MIT |
| google/flatbuffers | 595bf0007ab1 | Apache-2.0 |
| dvidelabs/flatcc | 896db54787e8 | Apache-2.0¹ |
| nlohmann/json | ac0133ea89a8 | MIT |
| mreineck/pocketfft | 818740744631 | BSD-3-Clause |
| ARM-software/kleidiai, kai kernels | 45bf06030727 | Apache-2.0 |

¹ The FlatCC notice covers its separately attributed support files.
FlatCC is a host build input. The Android link recipe omits flatccrt.
KleidiAI is pinned by XNNPACK's DownloadKleidiAI.cmake. The table
uses GitHub owner/repository names. The submodule tree supplies full
hashes. Use the [library source][sw] for the toolchain, applied patch,
kernel selection and generated configuration. Compare archive hash
`ff64f8ef2182e1848f29c977a2f52a3d441978fb54cbe542bb5448d4ad273088`
for the code.futo.org v0.5.2 tar.gz without submodules.

## Shipped data

- [AOSP LatinIME][latin], commit
  127336e9f29d69607eab55982324b210279ae8c5. Both English combined
  word lists are version 54. The root Android.bp defaults to
  Apache-2.0. The project change 5b85311a explicitly covers
  non-Java files. The English lists carry no exception. The entire
  NOTICE, including the Lexiteria LLC dictionary credit, is retained
  in LatinIME.txt. DBoard marks both modified files and adds secondary
  spellings as described in [dictionaries](../features/dictionaries.md).
- [Tatoeba][ta] English CC0 export dated 19 December 2026, combined
  with unique training prompts from the MIT [FUTO gesture corpus][data]
  at d71bf5fd7f45b3e7c2ed2d76a21b0dbd3b4ba566. FUTO-corpus.txt
  preserves the notice. Only aggregate successor counts and selected
  spelling forms with derived frequencies are packaged.
  See [training](../features/predictions.md) for the generation method.
- [CSpell dictionaries][cs] from Street Side Software at revision
  04b42068da706e029e7bb20539ccceace7d5216a. Software terms 5.4.16,
  companies 3.2.15 and people names 1.1.17, all MIT. See CSpell.txt
  for notices. People names include US Census surname data. DBoard
  filters alphabetic words and assigns lower frequencies. No CSpell
  software or census records are included.
- [Unicode emoji-test][emoji] 16.0 from Unicode, Inc. Unmodified.
  SHA-256
  `24f0c534e86cf142e2496953e8f0e46a3e702392911eddcd29c6cced85139697`.
  Emoji data © 2024 Unicode, Inc. Unicode License v3 in Unicode.txt.
  No font or glyph artwork ships with DBoard.
- Original DBoard icons and URL predicates, GPL-3.0-only. No filters
  from ClearURLs or AdGuard, proprietary artwork, FUTO Source First
  code or external library supplied by a user. Letter keys use Android
  sans-serif and medium system faces. The colour and key geometry
  changes use no bundled fonts, Gboard code, images or glyph assets.

## External packs

All weights are optional. See the [publisher links][packs], [file
catalogue][files] and HuggingFace.kt for exact paths.
No model file is embedded in the app. Use and attribution conditions
are described in the [licensing guide](../licensing.md).

- FUTO Holdings, FUTO Swipe Model, FUTO Model Weights License 1.0,
  0a9a44bbe4d5b8aa8d1ff579ffc40d4861ae2467. Includes FP32 encoder
  honorable_sturgeon, decoder magic_macaw and chosen_planarian LM.
- [NVIDIA Parakeet][nvidia] TDT 0.6B v3 via istupakov,
  676e7dfc730a954fba4463b3c03611ab513fa273, CC BY 4.0.
- [Moondream] post-trained NVIDIA's model to make Parakeet Ultra.
  Olicorne converted and quantised it at
  1024c48eabd5238be40858ec784ddd2c67ab0a5a, CC BY 4.0.
  Both packages use the INT8 encoder and joint decoder, nemo128
  preprocessor and matching vocabulary.
- OpenAI Whisper tiny.en, base.en and small.en via ggerganov,
  5359861c739e955e79d9a303bcbc70fb988958b1, MIT, GGML format.

## Build, tests and benchmarks only

- Gradle wrapper and distribution 8.11.1 from Gradle, Apache-2.0.
  Distribution digest in gradle-wrapper.properties. Wrapper JAR SHA-256
  `2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046`.
  Android Gradle plugin 8.9.1 and Kotlin Gradle plugin 2.1.20 use
  Apache-2.0. SDK and build tool revisions are in [building][build].
- JUnit 4.13.2 (EPL 1.0), Hamcrest core 1.3 (BSD-3-Clause), AndroidX
  test runner 1.6.2 and AndroidX test JUnit 1.2.1 (Apache-2.0).
  Test harnesses are separate from the app runtime. Do not distribute
  a test APK as the application.
- tools/gesture_samples.cpp exports 32 anonymised development traces
  from the MIT corpus above. The test APK also includes a 16 kHz PCM
  extract from LibriSpeech test-clean 4446-2275-0004, read by Jen
  Maxwell, © 2014 Vassil Panayotov, [CC BY 4.0][cc]. Credits and
  modifications are in src/androidTest/assets/LibriSpeech.txt.
- Other speech input comes from [OpenSLR 83][uk], UK and Ireland
  dialect recordings, CC BY-SA 4.0. See [benchmarks](../benchmarks.md)
  for the downloads, transformations, sample sizes and results.
- [AMI Meeting Corpus][ami] ES2004a, manual annotations 1.6.2,
  CC BY 4.0, Jean Carletta et al. [DEMAND][cafe] PCAFETER,
  Joachim Thiemann, Nobutaka Ito and Emmanuel Vincent. Use the
  authors' CC BY-SA 3.0 terms for the recordings. Local evaluation
  mixes these in memory only. Neither dataset is distributed here.
- Keith Vertanen and Per Ola Kristensson, [A Dataset of Noisy Typing
  on QWERTY Keyboards][typing], IUI 2023. Supplementary JSON archive
  from [Zenodo][taps], CC BY 4.0. The host replay extracts the phone
  conditions, projects touch coordinates and reports aggregate counts.
  No participant data is packaged.
- Host tools use system zlib (zlib), nlohmann-json (MIT), libsndfile
  (LGPL-2.1-or-later) and libsamplerate (BSD-2-Clause). No host
  libraries ship in the Android app.

[mpl]: https://www.mozilla.org/en-US/MPL/2.0/
[Moondream]: https://huggingface.co/moondream/parakeet-ultra
[build]: ../building.md
[notices]: ../../src/main/assets/licenses/
[sums]: ../../gradle/runtime.sha256
[kt]: https://github.com/JetBrains/kotlin/tree/v2.1.20
[jb]: https://github.com/JetBrains/java-annotations
[ort]: https://github.com/microsoft/onnxruntime/tree/v1.28.0
[sw]: https://code.futo.org/keyboard/swipe-library/src/tag/v0.5.2
[et]: https://github.com/pytorch/executorch/tree/v1.2.0
[audio]: ../../src/main/cpp/audio.cmake
[wc]: https://github.com/ggml-org/whisper.cpp
[vad]: https://github.com/wiseman/py-webrtcvad
[latin]:
  https://android.googlesource.com/platform/packages/inputmethods/LatinIME
[ta]: https://downloads.tatoeba.org/exports/per_language/eng/
[cs]: https://github.com/streetsidesoftware/cspell-dicts
[data]: https://huggingface.co/datasets/futo-org/swipe.futo.org
[emoji]: https://www.unicode.org/Public/emoji/16.0/emoji-test.txt
[packs]: ../features/model-management.md
[files]: ../../src/main/assets/catalog.tsv
[nvidia]: https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3
[cc]: https://creativecommons.org/licenses/by/4.0/
[uk]: https://www.openslr.org/83/
[ami]: https://groups.inf.ed.ac.uk/ami/corpus/license.shtml
[cafe]: https://zenodo.org/records/1227121
[typing]: https://doi.org/10.1145/3581754.3584174
[taps]: https://zenodo.org/records/24225302
