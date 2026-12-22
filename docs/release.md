# Release licence review

Reviewed on 22 December 2026 for DBoard 0.1.2 at 4e3a0d4 plus the
notice, release, theme and clipboard changes in this tree. No confirmed
GPL conflict was found in the reviewed application. The build is for
evaluation.
Public source hosting and production signing remain open. This is an
engineering review with the evidence limits below.

## Changes in the 0.1.3 evaluation build

Based on 9686b74 plus the current patch series. The keyboard switching
fix, swipe filter and emoji picker introduce no new third-party code or
data. Search uses the packaged Unicode names, DBoard aliases and system
glyphs. Neither the reference screenshots nor external models enter the
APK. The licence bundle is unchanged apart from the application version
in Components.txt. The corresponding asset hash is updated. Compressing
native libraries and DEX does not alter their licensing obligations.

Use build/compact for this evaluation. Keep DBoard-0.1.3.apk with
DBoard-0.1.3-source.tar.gz, source-archives.tsv, the matching CC0 data
and SHA256SUMS. The APK is signed with the existing development key.
The source tarball contains the actual screenshots. When exporting
from [Git LFS](git-lfs.md), ensure that any future source export includes
the images and that the signed original history is archived.

## Before sharing an APK

1. Record the exact source tree, including all local changes and the
   build scripts. Keep the [GPL](../LICENSE), [notices][notices],
   change history, component terms, links and visible attribution.
   Never include signing keys. Use a release key you control for public
   builds. Android will reject an update signed with a different key.
2. Offer **DBoard source** next to the binary, with equally easy access
   at no extra charge. Include the matching source archive, build and
   installation instructions, the [upstream sources][index] and
   [component register][register]. Make the source of all linked
   non-system code available, including patches and build configuration.
   [GPLv3 §6(d)][gpl] allows equivalent access from another server.
   Give clear directions next to the download. The distributor remains
   responsible for availability. Keep copies, check links and host
   replacements if needed. A hash or an APK by itself is insufficient.
3. Explicitly point to ort-eigen.zip and onnxruntime.tar.gz in the
   index for the [MPL 2.0 §3.2][mpl] source and build patches. Retain
   both licences and the extra notices. Keep the generated dictionaries,
   prediction table and their generation tools. Preserve the dated
   CC0 input for regeneration. See [predictions](features/predictions.md).
4. Distribute the app without model packs or evaluation downloads.
   Describe recognition as local with optional downloads. Link the
   [model terms](licensing.md) separately. Keep FUTO's attribution
   visible and avoid suggesting endorsement. Do not use a store
   agreement that removes GPL rights. Revisit §6 installation information
   if conveying a device with preinstalled software.
5. Test the public source links without account access and [build][build]
   the archive in a clean directory. Check the final signed APK with
   apksigner and verify the checksums. Reissue the checksums after
   signing. Repeat the review when changing dependencies or data.

### Historical 0.1.2 review files

The review directory is build/release-review. It contains
DBoard-0.1.2-review.apk signed with the development key,
DBoard-0.1.2-source.tar.gz, source-archives.tsv, the matching
eng_sentences_CC0.tsv.bz2 and SHA256SUMS. The older candidate identifies
a different Git revision and predates the notice fixes. Use the new
source and binary together. No release was uploaded.

The source archive includes the Gradle wrapper, project files, test
fixtures and licence assets. Upstream dependencies are external. The
index records 48 downloads with content hashes. This includes build
inputs beyond what is linked. A source archive from Git hosting may
omit submodules. For swipe-library use et.tar.gz for third_party/executorch
and the et- archives for its pinned dependencies. Follow the library's
Makefile, gitlinks and patches. For ONNX Runtime follow cmake/deps.txt,
cmake/external, the Android build settings and the Dawn DEPS file.
Preserve file-specific terms when mirroring third-party sources.
Do not publish entire local caches or build directories.

Check a directory containing the exact upstream downloads on Linux.
The file names in the first column are local names.

    index=docs/technical/source-archives.tsv
    awk -F '\t' 'NR>1 {print $2 "  " $1}' "$index" |
        (cd "$SOURCE_DIR" && sha256sum -c -)

## Findings and limits

- **DBoard** uses GPL-3.0-only. The [APK checks][build] pin the runtime
  libraries and 35 assets, including 30 notice files. The GPL reader
  now shows the project licence verbatim. Credits for the standalone
  library are separate. About explains redistribution and warranty.
- **FUTO** publishes swipe-library 0.5.2 under GPLv3. Its trie header
  matches upstream. A comparison with the Source First keyboard found
  no identical implementation files or matching long lines after
  removing whitespace. The shared LatinIME NOTICE matches AOSP. This
  screen cannot prove independent authorship or rule out adaptations.
- **Scoring defaults** are compiled by upstream from models/scoring.json
  in its GPL library tree. That file shares numbers with a different
  configuration supplied under the [model terms][terms]. Those terms
  include configurations made available under them and exclude inference
  code. No separate restriction was found in the library tag. Keep the
  two origins distinct. If a written guarantee for those shared values
  is needed, obtain clarification from FUTO. Do not copy the downloaded
  file into the GPL application.
- **Prebuilt native libraries** were checked against the published
  source revisions, notices, build recipes and packaged ELF files.
  Microsoft's notice inventory includes some restrictive terms for
  other build options. No evidence of MKL or JSON_checker was found
  in this Android build. Exact membership of stripped static objects
  cannot be proved by string searches. Obtain a supplier link map or
  rebuild from reviewed source for that level of assurance.
- **English data** was regenerated byte for byte. AOSP declares Apache
  2.0 and its NOTICE credits Lexiteria by permission. Keep that notice.
  No separate grant from Lexiteria was inspected. The MIT [gesture
  corpus][corpus] includes prompts the [authors][swipe] describe as
  drawn in part from Wikipedia. Only counts and word forms reach the
  APK. Do not assume a right to republish a raw text collection.
  Source tests include 32 development traces and one credited
  LibriSpeech extract. Neither ships in the app.
- **Theme and clipboard** use Android graphics and system fonts.
  The external screenshots were design references and stay out of
  the release. The fixture generates its own landscape in Kotlin.
  Its private provider exists only in the separate fixture application.
  There are no new runtime dependencies, packaged fonts or permissions.
- **Model weights** were excluded from the source and APK. The
  [licensing guide](licensing.md) covers each publisher, licence,
  derivative use and research credit. The model licences do not
  relicense DBoard. The in-app list now credits Moondream and the
  full terms name NVIDIA, Moondream and Olicorne for Ultra.

See [test evidence](testing.md) for the UI and packaging checks.

[notices]: ../THIRD_PARTY_NOTICES.md
[index]: technical/source-archives.tsv
[register]: technical/dependency-licences.md
[build]: building.md
[gpl]: https://opensource.org/license/GPL-3.0
[mpl]: https://www.mozilla.org/en-US/MPL/2.0/
[terms]: https://huggingface.co/futo-org/futo-swipe/blob/main/LICENSE.md
[corpus]: https://huggingface.co/datasets/futo-org/swipe.futo.org
[swipe]: https://swipe.futo.tech/
