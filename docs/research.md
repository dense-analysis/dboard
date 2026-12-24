# Research and decisions

Repositories were examined during development. Revision identifiers
below are abbreviated. Performance figures in [benchmarks](benchmarks.md)
come from DBoard tests unless explicitly labelled otherwise.

## Keyboard foundation

[HeliBoard] at 10638635 has mature proximity and dictionary handling,
layout resources, Compose settings and a Room clipboard. Its
ClipboardHistoryManager handles listening and persistence together.
Its build uses ndkBuild, API 37 and 150 Java files under app. Its
documented glide route needs an external closed library. Replacing that
path is feasible. Keeping the entire fork would also mean auditing
the broad settings surface, removing dynamic library loading and
migrating inherited code while retaining its behaviour.

[AOSP LatinIME][aosp] at 127336e9 supplies the underlying architecture.
Suggest.java separates correction confidence from candidate retrieval.
Its dictionary package has separate GB and US frequency lists, including
zero-frequency exclusions and shortcuts. Using the lists directly lets
one compact trie serve both touch and swipe without importing the legacy
Java UI or native binary dictionary format. This sacrifices mature
editing behaviour and requires dedicated regression tests.

[The FUTO keyboard][keyboard] at 1749202 integrates layout-aware swipe
with its existing dictionary and prediction stack. Its swipe adapter
checks layout compatibility before using a layout-specific decoder.
Offline operation benefits from small local models and reuse of
language context. Its Source First licence excludes implementation
reuse here. No code or assets were transferred from the keyboard.

The chosen baseline is a fresh Kotlin InputMethodService plus C++
with AOSP language data. There is no inherited Java to port. The
original temporary build invoking SDK tools by hand was replaced
once the empty sandbox Java CA store was repaired.

## Swipe

The [published design][paper] and [demo][demo] separate a layout-aware
temporal encoder, English QWERTY refinement and contextual language
model. The [model card][weights] describes spectral features projected
at the key centres. The neural outputs are emissions, not complete
dictionary decisions. The [standalone library][library] at e8ade0e0
implements timed resampling, CTC beam search, a trie interface and
a second ranking pass over the beam. This library has its own GPLv3
licence. It uses ExecuTorch and XNNPACK. A single engine must be
serialised. Its Android Maven package is 0.5.2.

Choose the standalone engine and externally installed, integrity-pinned
weights. The chosen_planarian model needs the matching scoring.json.
Using only the compiled defaults produced missing-scoring diagnostics
in the host trial. Context can otherwise be silently ineffective.
See the [MIT gesture corpus][gestures] for the distinction between
the original test split and later unfiltered collection rounds.
The web demo sends input to a server and is never used by DBoard.

### Swipe accuracy and learning

The 24 December 2026 review found no demonstrated English accuracy
upgrade for DBoard among the published alternatives checked. DBoard
already pins the latest [FUTO revision][versions], 0a9a44b, with the
FP32 encoder, English decoder and chosen_planarian context model.
The latest addition is a quantised encoder. The [model card][weights]
reports similar accuracy for the encoder alone.

- [YouCoded] reports 91.47% first choices on 1,946 English swipes,
  against 93.32% for its previous FUTO integration with context.
- [Compose] reports 89.07% with its shipped dictionary on a different
  sample. Its 92.00% result adds missing test words to the dictionary.

Both are MIT-licensed encoders and would need changes to the decoder.
The figures come from their authors. We did not run either in DBoard.
For a replacement trial, compare the same traces, dictionary, context
and Android latency, including repeated letters and unfamiliar words.

The [preference replay](benchmarks.md#swipe-preferences) found a
separate problem. Swipe.kt discards decoder scores. WordPreferences
can then promote a distant third choice because it was common in a
similar context. Sentence starts share one context. Even two automatic
insertions can qualify a word for promotion there.

Prioritise explicit corrections at sentence starts. For example, a
previous change from “he” to “the” is stronger evidence than using
“the” twice. This distinction helped on both passes of the replay.
Also test retaining decoder scores to limit large overrides, and
whether to promote a fourth choice after an explicit correction.
Measure both new phrases and deliberate repeats on fresh data.

[versions]: https://huggingface.co/futo-org/futo-swipe/commits/main
[YouCoded]: https://huggingface.co/youcoded/swipe-typing
[Compose]: https://huggingface.co/xxparthparekhxx/compose-keyboard-swipe-encoder

## Speech

[Outspoke] at 5226b7a and [Parakeetype] at 71465d7 are GPLv3 projects.
Their inference implementations show how to carry token and recurrent
state across TDT chunks and how to avoid reprocessing whole recordings.
Parakeetype separates text injection from alignment. Outspoke's
ParakeetEngine resolves decoder outputs by name because export order
and extra outputs vary. Both projects include lifecycle infrastructure
outside this keyboard's scope. Keep inference in a serial worker and
bound the lifetime of PCM to the active dictation.

[ONNX Runtime][ort] offers direct buffers, named outputs and CPU tensor
execution. The 1.32.0 Android manifest introduced a telemetry provider
and network permissions into our trial build. Inspected 1.29.0, 1.30.0
and 1.31.1 also have these. 1.28.0 has neither in its AAR. The privacy
check failed on the former and passed on the latter.

[whisper.cpp][whisper] at 2eeeba5 provides native CPU decoding,
cancellation callbacks and text segments. Use fixed, known GGML model
files. [Silero][silero] at 446da2a offers recurrent ONNX VAD but needs
weights and an extra session. [WebRTC VAD][vad] uses small fixed
signal-processing routines and a statistical speech classifier. It can
run directly on capture frames and does not require distributing a VAD
model or loading ONNX for Whisper. Check noisy and paused speech before
assuming parity.

## URL rules

[ClearURLs Addon][addon] at 5fdc21e and [Rules][rules] at 0024e16
are LGPLv3 projects. Provider rules distinguish service-specific
parameters and redirects. Browser-level patterns such as broad ref
matching and redirect decoding risk changing the meaning of arbitrary
clipboard text. Use independent Kotlin predicates, literal raw query
parts and local exceptions. Never follow redirects. Review the
[cleaning reference](features/link-cleaning.md) when extending rules.

[HeliBoard]: https://github.com/HeliBorg/HeliBoard
[aosp]: https://android.googlesource.com/platform/packages/inputmethods/LatinIME
[keyboard]: https://github.com/futo-org/android-keyboard
[demo]: https://swipe.futo.tech/
[paper]: https://arxiv.org/abs/2606.25247
[library]: https://gitlab.futo.org/keyboard/swipe-library
[weights]: https://huggingface.co/futo-org/futo-swipe
[gestures]: https://huggingface.co/datasets/futo-org/swipe.futo.org
[Outspoke]: https://github.com/minburg/outspoke
[Parakeetype]: https://github.com/theScrabi/Parakeetype
[whisper]: https://github.com/ggml-org/whisper.cpp
[ort]: https://github.com/microsoft/onnxruntime
[silero]: https://github.com/snakers4/silero-vad
[vad]: https://github.com/wiseman/py-webrtcvad
[addon]: https://github.com/ClearURLs/Addon
[rules]: https://github.com/ClearURLs/Rules

### Sharing identifier review

Cross-checked independent predicates against [AdGuard's specific
rules][ag], the [Bluesky embed implementation][sky] and the
[Snapchat click ID explanation][snap]. Bluesky sets ref_src=embed
and optionally ref_url. Only that context qualifies. X status links
can carry cxt and referral keys beyond s and t. No evidence supports
blanket removal on search URLs. Threads uses xmt. Snapchat ScCid can
appear on the destination domain. The implementation avoids removing
ambiguous sender and search information. No upstream rule files ship.

[ag]:
  https://github.com/AdguardTeam/AdguardFilters/tree/master/TrackParamFilter
[sky]:
  https://github.com/bluesky-social/social-app/tree/main/bskyembed
[snap]:
  https://businesshelp.snapchat.com/s/article/troubleshooting-click-id
