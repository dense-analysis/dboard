# Licensing and distribution

DBoard is a project by Dense Analysis. It is distributed under
[GNU GPL version 3](../LICENSE) only, without warranty. Original icons,
styling, code and independent link predicates are part of DBoard.
[Notices](../THIRD_PARTY_NOTICES.md)
and the [register](technical/dependency-licences.md) cover upstream
material. Several elements are aggregated data files with their own
terms. Keep the licence texts and attribution with every copy.

Open [About and licences](images/licences.png) for the GPL,
warranty statement and component terms. Under **Local models**, open a
model and tap **Read model terms** before or after installation.
Android's permission prompt is separate from licence terms.

Follow the [release checklist](release.md) before distributing an APK.

## Application and dependencies

The GPLv3 standalone swipe library and its public trie interface come
from the library project. FUTO's separate Source First Android keyboard
was used for research only. No implementation, binary, assets or private
dictionary from that keyboard are included. Apache 2.0 code can be used
in GPLv3 projects under [the ASF's compatibility guidance][asf].
Permissive dependencies retain attribution, notice and disclaimer
requirements. Test-only audio retains its Creative Commons terms.

When offering the APK for download, offer the matching, buildable
Corresponding Source at no extra charge with equally convenient access.
Include build scripts, changes, dependency sources, licence files and
the scripts needed to generate or control the build. Keep access to the
exact sources available for as long as required by [GPL section 6][gpl].
Preserve installation information where applicable. A link to a moving
upstream branch is insufficient. Keep signing secrets private. The
local development key is unsuitable for a public release.

## Optional, independently installed models

Weights stay outside the application build, source, APK and public
release. [Downloading a model](features/model-management.md) checks
the bytes against the signed catalogue. Users obtain weights from
the publisher. Check the terms of the selected revision before any
redistribution.

- The [FUTO Swipe Model][model] uses the FUTO Model Weights License
  1.0. Its [terms] distinguish inference code, datasets and weights.
  Retain the visible “Powered by FUTO Swipe technology” attribution.
  The model details page offers the bundled terms from the pinned
  revision in FUTO Model Weights.txt. Use the required name “FUTO
  Swipe Model” in published results. The terms apply on use, limit
  trademark use and have patent and termination provisions. They also
  cover derivative models, including models trained on outputs.
  Keep those terms separate from the GPL. Do not condition use of the
  keyboard itself on accepting them.
- [NVIDIA] created Parakeet TDT 0.6B v3. [Moondream] post-trained Ultra.
  [Olicorne] converted and quantised it. The earlier v3 ONNX export
  is by istupakov. Both exports specify [CC BY 4.0][cc]. Retain the
  credits, notices, source and licence links and identify changes
  when sharing. DBoard does not modify the downloaded weights.
- [OpenAI Whisper][whisper] and [the GGML conversion][ggml] specify
  MIT. Retain copyright and licence text if distributing weights.

The generator scripts do not collect or submit any keyboard input.
DBoard contacts the listed model host after a user confirms a
download or resume. See [privacy](privacy.md).

[NVIDIA]: https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3
[Moondream]: https://huggingface.co/moondream/parakeet-ultra
[Olicorne]: https://huggingface.co/Olicorne/parakeet-tdt-0.6b-v3-ultra-onnx
[cc]: https://creativecommons.org/licenses/by/4.0/legalcode.en
[asf]: https://www.apache.org/licenses/GPL-compatibility.html
[gpl]: https://spdx.org/licenses/GPL-3.0-only.html
[model]: https://huggingface.co/futo-org/futo-swipe
[terms]: https://huggingface.co/futo-org/futo-swipe/blob/main/LICENSE.md
[whisper]: https://github.com/openai/whisper
[ggml]: https://huggingface.co/ggerganov/whisper.cpp
