# Third-party notices

DBoard's own code is [GPLv3 only](LICENSE). Included dependencies
retain their licences and credits. The [component register][register]
identifies versions, source locations, build inputs and derived data.
See [distribution notes](docs/licensing.md) before publishing an APK.

The [notice files][assets] accompany the source and are displayed in
DBoard → About and licences. They include copyright and licence text
for the following components.

- Standalone swipe-library 0.5.2 including itrie.h, GPLv3.
  Copyright © 2026 Aleksandras Kostarevas.
  ExecuTorch 1.2.0, XNNPACK, cpuinfo, pthreadpool and PocketFFT use
  BSD licences. FP16, FXdiv and the JSON library use MIT. FlatBuffers,
  FlatCC and KleidiAI kernels use Apache 2.0 with component notices.
- ONNX Runtime Android 1.28.0, Microsoft, MIT. The dependency notices
  are preserved alongside its licence. See ONNX-Android.txt for
  supplementary notices and the Eigen MPL 2.0 source and patches.
- whisper.cpp with ggml, MIT. WebRTC VAD from py-webrtcvad, BSD and MIT.
- Android NDK runtimes and headers. Kotlin standard library 2.1.20
  and JetBrains annotations 13.0, Apache 2.0 with additional credits
  in Components.txt and the Boost notice in Kotlin-math.txt.
- Android Open Source Project LatinIME v54 GB and US word lists,
  Apache 2.0. DBoard combined primary and secondary dialects.
- CSpell technical, company and name lists by Street Side Software,
  MIT. DBoard filters entries and assigns lower frequencies.
- Counts and spellings from Tatoeba CC0 English sentences and the MIT
  FUTO gesture corpus. Test gestures come from the latter.
- Unicode emoji-test 16.0, Unicode License v3. Glyphs come from Android.
- Build-only Gradle wrapper 8.11.1, [Apache 2.0](LICENSE-Apache-2.0).
  See the register for tools and test-only dependencies.

The test APK contains [a credited LibriSpeech excerpt][speech]
(CC BY 4.0). No test audio ships in the application. The benchmark
guides identify the full externally acquired datasets.

Swipe and speech weights are separate downloads. No model weights
are distributed in this source tree or the APK. With the FUTO Swipe
Model installed, recognition is powered by FUTO Swipe technology.
The [model guide][guide] identifies terms for each optional pack.
Ultra is NVIDIA Parakeet post-trained by Moondream and converted to
ONNX by Olicorne. See Speech models.txt for the CC BY 4.0 sources
and OpenAI's MIT licence for Whisper.
No implementation from the Source First keyboard is included.

[assets]: src/main/assets/licenses/
[register]: docs/technical/dependency-licences.md
[speech]: src/androidTest/assets/LibriSpeech.txt
[guide]: docs/features/model-management.md
