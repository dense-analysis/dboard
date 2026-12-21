# Licensing and distribution

DBoard is a project by Dense Analysis. It is distributed under
[GNU GPL version 3](../LICENSE) only, without warranty. Original icons,
styling, code and independent link
predicates are part of DBoard. [Notices](../THIRD_PARTY_NOTICES.md)
and the [register](technical/dependency-licences.md) cover upstream
material. Several elements are aggregated data files with their own
terms. Keep the licence texts and attribution with every copy.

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
release. [Preparing a pack](features/model-management.md) checks the
published file bytes. Users obtain the weights from the model publisher.
Review the terms for the selected revision. Preparing a local copy does
not grant permission to relicense or redistribute it.

- The [FUTO Swipe Model][model] uses the FUTO Model Weights License
  1.0. Its [terms] distinguish inference code, datasets and weights.
  Retain the visible “Powered by FUTO Swipe technology” attribution.
  Use the model name in published measurements. The licence also
  contains conditions for derivative models and trademarks.
- Both NVIDIA Parakeet exports are marked CC BY 4.0. Retain the
  creator, converter, licence and source links and identify changes
  if redistributing. DBoard does not modify the imported weights.
- [OpenAI Whisper][whisper] and [the GGML conversion][ggml] specify
  MIT. Retain copyright and licence text if distributing weights.

The generator scripts do not collect or submit any keyboard input.
The workstation's network connection is used only for explicitly
requested build dependencies and model preparation. DBoard has no
network permission.

[asf]: https://www.apache.org/licenses/GPL-compatibility.html
[gpl]: https://spdx.org/licenses/GPL-3.0-only.html
[model]: https://huggingface.co/futo-org/futo-swipe
[terms]: https://huggingface.co/futo-org/futo-swipe/blob/main/LICENSE.md
[whisper]: https://github.com/openai/whisper
[ggml]: https://huggingface.co/ggerganov/whisper.cpp
