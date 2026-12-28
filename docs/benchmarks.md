# Reproducible measurements

## FUTO Swipe Model development experiment

DBoard worktree based on 66bebab, Linux x86-64 AMD EPYC virtual CPU,
GCC 14 release build. This measures host CPU inference only. No Android
touch handling, JNI or rendering is included. The emulator and other
development processes shared this host. These numbers do not establish
performance relative to Gboard.

The first 2,500 rows of the [MIT dev split][data] were processed in file
order. The English GB AOSP version 54 list supplies dictionary frequencies.
The target is lowercased with peripheral punctuation stripped. Contractions
retain apostrophes. OOV uses exact case-folded membership. Context is
at most eight preceding reference words from the same contiguous session
and sentence. No following word or target enters inference. No empty
traces were present. End-to-end recognise latency includes beam search.
RSS includes the process, input parser, dictionary and loaded models.

| Models | Beam | Top 1 | Top 4 | p50 ms | p95 ms | RSS KiB |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Encoder | 100 | 88.00% | 93.04% | 2.70 | 3.38 | 20128 |
| Encoder + decoder | 100 | 88.20% | 92.36% | 3.48 | 4.21 | 20692 |
| Full | 100 | 89.60% | 94.60% | 4.14 | 4.94 | 35456 |
| Full | 300 | 89.68% | 94.72% | 5.84 | 7.34 | 35728 |

Of these, 109 words (4.36%) were OOV. All were missed. The full
beam-100 stack recognised 93.68% top-1 and 98.91% top-4 in vocabulary.
The larger beam cost more time for two additional first choices.
The encoder alone performed better on paths shorter than 250 ms.
This is development data. Reserve the test split for the chosen policy.

Use [the native build instructions](building.md). With the dictionary
in the repository and separately installed [weights][models] at
0a9a44bb, including scoring.json and chosen_planarian, run

    DATA=/path/to/dev.jsonl
    DICT=src/main/assets/dictionaries/en_GB_wordlist.combined.gzip
    build/host/swipe_bench "$DICT" "$MODEL_DIR" "$DATA" 2500 100 full

Use encoder or pair in place of full for ablations. Use zero rows for
the entire split. The utility reports known, OOV, repeated, fast and
short subsets separately. It reports process peak RSS via getrusage.

[data]: https://huggingface.co/datasets/futo-org/swipe.futo.org
[models]: https://huggingface.co/futo-org/futo-swipe

### Tap routing

On 10,000 dev rows the decoder stack at beam 100 recognised just
1 of 270 one-letter targets, yet 96.32% of the 733 multi-letter paths
shorter than 250 ms. These traces include actual stationary taps.
Sending traces with maximum displacement under 0.65 key units to the
nearest down key returned 91.10% top-1 and 93.98% top-4 overall, versus
88.61% and 93.63% without routing. Thresholds 0.48 and 0.85 returned
91.09% and 91.10% top-1. The chosen middle threshold routed 281 taps.
Use the optional final argument 0.65 after full to reproduce this gate.

### Dialect change and held-out evaluation

Adding 3,823 secondary spellings to the GB list and respecting AOSP
exclusions gave 91.42% and 94.40% on the same 10,000 dev traces.
OOV fell from 453 to 409 words. Use the original AOSP list to
approximate the old run. It also predates filtering flagged entries.

The evaluation below uses the revised GB dictionary, beam 100,
FP32 full stack and 0.65 tap radius. It uses the published MIT test
split at d71bf5fd7f45b3e7c2ed2d76a21b0dbd3b4ba566, file SHA-256
`d4e42e34ced1cae925a5ec94672bdaf48b4532598a1e39d72884f9c7b588721e`.
Same host as above, concurrent builds and speech inference. No personal
dictionary. The trial on 21 December 2026 used DBoard 0.1.0 sources
based on 66bebab and GB file hash
`036c800b6b9032d7f5c8863ce8d2b87f152bda07b7deb597ce4b7ffa83ed5568`.

    build/host/swipe_bench "$DICT" "$MODEL_DIR" test.jsonl 0 100 full 0.65

| Test subset | Rows | Top 1 | Top 4 |
| --- | ---: | ---: | ---: |
| All | 49,970 | 91.46% | 94.62% |
| Routed to neural decoder | 48,643 | 91.49% | 94.73% |
| Routed to tap | 1,327 | 90.43% | 90.43% |
| In vocabulary | 48,046 | 95.00% | 98.28% |
| Out of vocabulary | 1,924 | 3.12% | 3.12% |
| Up to three letters | 18,666 | 95.92% | 97.69% |
| Adjacent repeated letters | 4,895 | 84.23% | 89.48% |
| Multiple letters under 250 ms | 4,005 | 95.31% | 97.05% |

No rows skipped. 3.85% OOV with 96.88% error on those rows. A tap can
produce a single letter absent from the dictionary. The constrained
decoder cannot propose arbitrary new names. An apostrophe in a result
counts as a difference if the reference omits it. Repeated letters,
technical vocabulary, long words and proper nouns merit further study.

Median latency 4.292 ms, p95 5.349 ms, peak 36,224 KiB. Dictionary load
104.7 ms, models 40.9 ms. Host reference context avoids error propagation
and is more favourable than uncorrected sequential input. These recorded
web traces do not measure Android interaction or compare against Gboard.

## Tap typing

Generate held-out.tsv as described in [prediction](features/predictions.md).
On the same Linux host with a release C++ build, run

    build/host/tap_bench held-out.tsv

The first 2,000 eligible words of length 4–14 form a development set.
Use a rotating interior position to omit a letter, repeat it or swap
with its predecessor. Equal-letter swaps are omitted. No touch offsets.
The next-word metric uses 49,128 targets with preceding words. It sees
the previous reference tokens. Both word prediction and corrections
use the local count model without any optional neural model.

| Input | Count | Top 1 | Top 3 | Auto fixed | Wrong change |
| --- | ---: | ---: | ---: | ---: | ---: |
| Unaltered | 2,000 | — | — | — | 2 |
| Missing | 2,000 | 1,187 | 1,634 | 594 | 100 |
| Repeated | 2,000 | 1,904 | 1,938 | 1,627 | 5 |
| Swapped | 1,947 | 1,826 | 1,884 | 1,551 | 9 |
| Three-letter prefix | 2,000 | 739 | 1,170 | — | — |
| Next word | 49,128 | 7,705 | 11,926 | — | — |

Latency p50 0.093 ms and p95 0.675 ms for nonempty input. The first
version changed nine intact words, including “thud”. Respecting AOSP
exclusions, requiring stronger split evidence and cross-dialect lookup
reduced this to two. More conservative short-word thresholds lowered
wrong changes on missing letters from 204 to 100 but also lowered
fixes from 681 to 594. The benchmark excludes capitalisation and the
editor's final vetoes. Synthetic errors do not represent real tap rates.

## English speech

### Reproduction

Use [LibriSpeech test-clean][ls], CC BY 4.0 by Vassil Panayotov, and
[OpenSLR 83][uk], CC BY-SA 4.0 UK and Ireland speech. Download
test-clean.tar.gz, line_index_all.csv, midlands_english_female.zip
and scottish_english_male.zip. Keep the CSV at the root of a local
data folder. Extract the tar there and both ZIPs directly to uk with
unzip -j. Do not include audio in the keyboard. See [model preparation]
for separately licensed files. Use the published catalogue revisions.

[ls]: https://www.openslr.org/12/
[uk]: https://www.openslr.org/83/
[model preparation]: features/model-management.md

    cmake -S . -B build/host -G Ninja -DCMAKE_BUILD_TYPE=Release \
        -DDBOARD_AUDIO=ON -DSPEECH_DATA=ON
    cmake --build build/host -j4
    build/host/speech_data "$DATA_ROOT" 40
    for engine in PARAKEET ULTRA TINY BASE SMALL
    do
        ./gradlew :testDebugUnitTest --tests '*SpeechBenchmark*' \
            -PtestModels="$MODEL_DIR" -PspeechData="$DATA_ROOT/pcm" \
            -Pengine="$engine" -Plimit=40 --info
    done

Use libsndfile1-dev and libsamplerate0-dev on Debian. MODEL_DIR has
parakeet, ultra and whisper subdirectories with the unpacked files
named in src/main/assets/catalog.tsv. Use the pinned revisions
in the [register](technical/dependency-licences.md). Place Ultra's
INT8 files and vocabulary directly in ultra with nemo128.onnx.
Put the three English .bin files in whisper.

SHA-256 checksums in the same order as the downloads above, followed
by pcm/labels.tsv for this sample, are

    39fde525e59672dc6d1551919b1478f724438a95aa55f874b576be21967e6c23
    c4edc0328629278b1ba4288eec8615ba2bdff43137c88823629a56171a404da3
    aa1083a319e52d658b85c162905ec27cdf2ac6d5645b4caeab05a385a2c8a37f
    c7d2d9cd581c48a8323f6cc3886d879e2e7aca5931d98228e07d07b350d9f9a9
    d332e86e5b5ad2300795c887890d98e1e02110aa245adf46c372fd083cd59dfc

### Method

The 21 December 2026 CPU run used DBoard 0.1.0 based on 66bebab on
the same Linux host as the swipe test. JDK 21, one 4 GiB JVM per
model, three inference threads, ONNX Runtime 1.28.0 or whisper.cpp
2eeeba56. Development builds and emulator shared the machine. This
measures the application decoders with WebRTC VAD and Segments before
the fix for fading pauses spanning a full window. No live microphone,
Android UI, model verification or phone measurements are included.

Within each set, sort utterance IDs and sample floor(i × N / 40)
for i = 0 through 39. Resample mono audio to 16 kHz using libsamplerate.
The 120 recordings total 868.53 s and 2,056 reference words. Process
again with additive Gaussian noise scaled for 15 dB SNR using
java.util.Random(42) per clip. The long trial joins the first six
clips from each group in order with one second of silence after each.
It has 427 reference words in 188.50 s. This exercises multiple
sentences, speakers, reading styles and accents. It cannot establish
accuracy in unscripted conversation or real acoustic noise.

WER is word-level edit distance divided by reference length, summed
over each set. Lowercase text, delete straight and curly apostrophes,
then take ASCII letter and digit runs. Numbers are not verbalised.
No spelling equivalence, case or punctuation credit. Real-time factor
(RTF) divides total wall decoding time by audio duration. Below one
indicates faster than real time in this offline replay. First and final
are upper median milliseconds per clip from the start of processing
to the first non-empty preview or result and to completion. Empty
results use completion time. This benchmark stops requesting previews
after the first result. Live dictation keeps updating the editor.

### Live replay

Use the files prepared under [English speech](#english-speech).
This optional probe checks the production capture and inference
queues with a warm local model. Each recording runs twice. Decode
once without previews, then supply 20 ms frames at microphone speed
with previews enabled. Apply the edits to an in-memory editor with
the same read limits as the keyboard. Fail if the two final strings
or the editor contents differ, including case, spaces and punctuation.
Completion must cause no further write. No transcript is printed.

    for engine in ULTRA PARAKEET
    do
        ./gradlew :testDebugUnitTest --tests '*SpeechBenchmark*' \
            -PtestModels="$MODEL_DIR" -PspeechData="$DATA_ROOT/pcm" \
            -Pengine="$engine" -Plimit=40 -Pprobe=live --info
    done

Use `-Plimit=1` for a first check with one recording per group.
The output gives times in milliseconds. `first` is time to the first
non-empty result, including any silence at the start of the file.
`visible` counts distinct successive text changes before the end of
input. `gaps` lists the time between them. `stop` measures the
remaining time from the last frame to completion. `words` counts
the finished words. `remaining` is the word edit distance from the
last text in the field before input ended to the finished result.
It ignores case and punctuation. The test excludes Android input
calls and drawing.

On OpenJDK, `cpuMs` counts process CPU time across all threads during
the paced run, including native inference. This excludes model load
and the separate decode without previews. Divide total `samples` by
16,000 for seconds of audio. Divide total `cpuMs` by 1,000, then by
the minutes of audio to get CPU seconds per minute. This can exceed
60 when several cores work at once. It does not measure battery use.
If the host JVM lacks the process counter, `cpuMs` is `null` and
the timing and transcript checks still run.

On 28 December 2026 the comparison used 40 clips per group, 120 per
model, with OpenJDK 21 on the Linux AMD EPYC host. For the previous
version, run the same probe against the classes from `acfe407` with
an adapter for its draft and completion callbacks. The old editor
accepted composing spans. A change to a composing span counts as a
visible edit too. Compare final strings in recording order, including
punctuation and spacing.

The first run gave each build its own three logical CPUs, swapping
sets for the second model. It used ordinary text before a follow-up
spacing fix for specialised fields.

Times are in ms. First and Stop are medians. Gap gives the median
and 95th percentile of all intervals between changes. Edits are
all visible changes before the last frame.

| Model | Editor | First | Gap | Stop | Edits |
| --- | --- | ---: | ---: | ---: | ---: |
| Ultra | Previous | 1,348 | 1,427 / 2,458 | 1,039 | 499 |
| Ultra | Inline | 1,269 | 531 / 1,369 | 763 | 1,037 |
| v3 | Previous | 1,548 | 1,511 / 2,483 | 758 | 431 |
| v3 | Inline | 1,319 | 509 / 1,309 | 536 | 1,064 |

The final strings matched across builds for all 240 comparisons.
Ultra showed text during all 120 recordings in both builds. For v3
that count rose from 116 to 119. The total word edits remaining at
the last frame fell from 388 to 278 for Ultra and from 384 to 191
for v3. This measures how much of the result is already in the app.
It does not measure accuracy against the reference or phone latency.

The repeat used the final build and ran all four processes together
on separate sets of three logical CPUs. CPU gives processor seconds
per minute of audio. The recordings total 868.53 seconds per row.

| Model | Editor | First | Gap | Stop | Edits | CPU |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Ultra | Previous | 1,374 | 1,426 / 2,411 | 1,016 | 501 | 91.2 |
| Ultra | Inline | 1,295 | 534 / 1,427 | 751 | 1,041 | 139.7 |
| v3 | Previous | 1,550 | 1,478 / 2,489 | 775 | 427 | 55.6 |
| v3 | Inline | 1,298 | 542 / 1,348 | 577 | 1,023 | 102.5 |

All 240 final strings again matched the previous build. Both models
showed text during all 120 recordings with inline editing. Ultra
made more visible changes on 118 clips and v3 on 115. The other clips
tied. Stop finished sooner on 78 clips with Ultra and 85 with v3.
It took longer on 35 clips with Ultra and 24 with v3.

The median interval between changes fell by about 63% with each
model. This required 53% more CPU time for Ultra and 84% more for v3.
The separate reference decodes stayed within 1% of the original CPU
time for each model. Check [sustained use on a phone][phone] before
drawing conclusions about battery life or heat.

[phone]: testing.md#phone-checks-still-needed

In a separate check with `-Pengine=SMALL -Plimit=1`, Whisper small.en
matched its reference decode on all three clips. None showed text
before the last frame on this host. The live editor supports both
engines, but the time to the first update depends on the decoder.

For longer speech, join consecutive utterances from one chapter
per reader, with no added silence. The sample builder skips the
two shorter samples and stops after at least a minute of speech.

    build/host/speech_data "$DATA_ROOT" 12 --chapters

Repeat the live probe with `-PspeechData="$DATA_ROOT/pcm-chapters"`
and `-Plimit=12`. This covers repeated pauses and continuous cuts in
a single recording, including text longer than the editor lookback.

In a stress run both Parakeet models finished all 12 joined recordings
(786 seconds per model). Ultra made 572 visible changes during capture
and v3 made 690. All 24 results matched the corresponding decode without
previews. Even the least frequently updated recording changed 24 times.
Under concurrent builds and emulation some gaps lasted several seconds.
Fast updates depend on the CPU keeping up with the speech.

Repeating those 12 recordings with three logical CPUs per model on
the final build also gave 24 exact matches. Ultra made 678 changes
and v3 made 780. Median gaps were 997 ms and 819 ms respectively.
The 95th percentiles were 2,408 ms and 2,080 ms. The longest gaps
were 5.0 s and 8.2 s. These intervals include pauses in the audio
as well as time spent decoding.

### Measured results

Pairs below give clean and noisy WER in percent. Books is test-clean,
Mids is Midlands English female and Scot is Scottish English male.

| Engine | Books | Mids | Scot | Long clean |
| --- | ---: | ---: | ---: | ---: |
| Parakeet v3 | 10.55 / 6.40 | 2.99 / 2.81 | 5.87 / 5.70 | 6.09 |
| Ultra | 1.80 / 2.36 | 2.81 / 2.81 | 5.03 / 5.20 | 3.98 |
| Tiny.en | 7.74 / 9.99 | 8.96 / 8.96 | 11.41 / 13.76 | 10.54 |
| Base.en | 5.50 / 5.84 | 5.45 / 4.57 | 8.89 / 10.07 | 6.56 |

Load is milliseconds to construct the decoder from local files.
VmHWM is the peak RSS in KiB of the whole JVM including native work.
Storage is unpacked bytes. Clip times are for Books clean. The long
trial reports seconds for final processing and includes its preview.

| Engine | Bytes | Load | VmHWM | First | Final | RTF |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Parakeet v3 | 670619706 | 3783 | 1414800 | 284 | 974 | 0.131 |
| Ultra | 667868786 | 2875 | 1686692 | 383 | 1323 | 0.181 |
| Tiny.en | 77704715 | 84 | 584120 | 1157 | 2390 | 0.298 |
| Base.en | 147964211 | 214 | 655528 | 2398 | 4963 | 0.610 |

| Engine | Mids RTF | Scot RTF | Long first ms | Long s | Long RTF |
| --- | ---: | ---: | ---: | ---: | ---: |
| Parakeet v3 | 0.118 | 0.131 | 293 | 16.41 | 0.087 |
| Ultra | 0.173 | 0.189 | 382 | 24.51 | 0.130 |
| Tiny.en | 0.365 | 0.360 | 1115 | 31.10 | 0.165 |
| Base.en | 0.794 | 0.826 | 2400 | 66.38 | 0.352 |

In this sample Ultra gave the lowest clean WER in all groups. V3 gave
the quickest first preview. Tiny loaded fastest and used the least
space. The v3 Books result improved with noise, an unexpected outcome
that calls for error inspection. A later INT8 v3 export had severe
errors in initial screening. Use 676e7dfc for this comparison.

## Prediction comparison

On the same Tatoeba samples and Linux host as the tap experiment,
compare the built-in counts with predictions from chosen_planarian
in the FUTO Swipe Model. Pass the unpacked English pack directory.
Use the optional third argument for a limit on the number of predictions.

    cmake --build build/host --target predict_bench
    build/host/predict_bench "$MODEL_DIR" held-out.tsv

### Confidence scores, 27 December 2026

With the current [corpus recipe](features/predictions.md), the GB
dictionary and the pinned FP32 model, compare the two rankings in
one process. Use the same preceding text, model output and dictionary
filter for each pair. Personal preferences are empty. The SHA-256 of
the local held-out.tsv used here was
`73413ae94bf5fbbc9365f49350938198cf52ce0ed0fdb83ae0af1ea47bd1303e`.

| Method | Targets | First | In three |
| --- | ---: | ---: | ---: |
| Counts | 49,885 | 7,718 | 11,938 |
| Neural | 49,885 | 8,824 | 13,862 |
| Rank only | 49,885 | 8,952 | 14,595 |
| Ranks and confidence | 49,885 | 9,322 | 14,738 |

The new order gained 1,020 first choices and lost 650. Median lookup
and filtering took 0.66 ms on the Linux host, 0.88 ms at p95. This
excludes editor, rendering and scheduling costs. Both public gesture
prompts and this text set informed the scoring choices. The held-out
sentences were excluded from the bundled counts. They could overlap
with the neural training set. These figures measure word availability
and ordering, without a claim about typing speed or competing keyboards.

### Completing a prefix

    build/host/predict_bench "$MODEL_DIR" held-out.tsv --prefixes

After the same lookup, try the first one, two and three letters of
each longer alphabetic target up to 32 letters long. Compare the
ordinary ranker using twelve model results with promotion of matching
completions from the top 128. Count gains and losses in the two
visible slots alongside the literal. Use the same target and context
for both searches. No personal history or offsets are provided.

| Keys | Targets | Old first | First | In two | Gained | Lost |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 47,123 | 13,984 | 15,889 | 21,758 | 4,128 | 1,217 |
| 2 | 39,276 | 12,919 | 15,232 | 20,059 | 3,930 | 724 |
| 3 | 29,687 | 11,500 | 13,359 | 17,587 | 2,436 | 274 |

Next-word results stayed at 9,322 first and 14,738 in three. The
same sample informed the prefix rule. These are exact reference
prefixes. See the [phone replay](technical/typing-evidence.md) for
the effect of the same rule on finished words with typing errors.

With a limit of 5,000 and three runs of each variant on the shared
Linux host, the median neural lookup and filtering time ranged from
0.66 to 0.72 ms for 12 results and 0.69 to 0.79 ms for 128 results.
These times exclude prefix ranking, JNI allocation and Android. One
model pass serves the whole prefix in LanguageWorker. SwipeReplayTest
also checks that the Kotlin adapter can reach deeper predictions.

### Earlier rank-only comparison

The harness uses the preceding eight reference tokens at most,
skips sentence starts, filters the neural top 12 through the GB
dictionary and combines these with up to six count results. Each
method saw the same 49,128 targets. Other programs shared this host.

| Method | Top 1 | Top 3 | Empty |
| --- | ---: | ---: | ---: |
| Counts | 7,705 | 11,926 | 4,051 |
| Neural | 8,779 | 13,803 | 0 |
| 30% neural rank | 8,318 | 14,188 | 0 |
| 40% | 8,594 | 14,366 | 0 |
| 50% | 8,914 | 14,534 | 0 |
| 60% | 8,861 | 14,537 | 0 |
| 70% | 8,779 | 14,480 | 0 |
| 80% | 8,779 | 14,119 | 0 |

Equal weights gave the highest first-choice count and three fewer
top-three hits than 60%. Rerunning through Language::suggest reproduced
each of the equal-weight top-six rankings. Counts alone reached 15.68%
top-1 and 24.28% top-3. Combined ranking reached 18.14% and 29.58%.
Median neural lookup plus filtering took 0.680 ms and p95 0.979 ms.
Process peak 41,624 KiB. This is a development comparison on a text
corpus, selected using these results. The external neural training
corpus may overlap. No real-world keystroke savings can be inferred.

## Meeting speech and room noise

This experiment adds conversational English, hesitations and other
voices. Use [the AMI Meeting Corpus][ami] ES2004a and [DEMAND][cafe].
AMI was created by Jean Carletta and colleagues, CC BY 4.0. DEMAND
is by Joachim Thiemann, Nobutaka Ito and Emmanuel Vincent. Observe
their CC BY-SA 3.0 terms. Local samples only. No meeting recordings,
noise or transcripts are packaged with DBoard.

Download ES2004a.Headset-0.wav through ES2004a.Headset-3.wav from
the meeting's audio directory and ami_public_manual_1.6.2.zip
from AMI. Keep the four WAVs in a directory named by MEETING.
Extract words/ES2004a.*.words.xml there, preserving the directory.
Extract PCAFETER/ch01.wav from DEMAND's PCAFETER_16k.zip alongside
the words directory. Use the host speech build from above.

    for engine in PARAKEET ULTRA TINY BASE SMALL
    do
        ./gradlew :testDebugUnitTest --tests '*SpeechBenchmark*' \
            -PtestModels="$MODEL_DIR" -Pmeeting="$MEETING" \
            -Pengine="$engine" -Plimit=6 --info
    done

SHA-256 in order of channel, followed by annotations and noise

    abb4917719c6e033b066fbd400b6d37fe46ddd62c89b513f77016a51f54e2ad1
    9be8e84e4ef93ea7eef669470cd6db017856f38f7321e0054199ad7393a1199c
    a4f2f8ea7d965ede2c010e36bfc31c14c7792d07419bd5bc9519c8ddd1c8bc28
    5b3cf59816d5160d77ff00315dc7f6db816c175edb65e0d61691679fae633572
    b56e5babb2496b8795deeeda7e71178d7fbc9963f94276cf2a3f4b56ebbc9f9d
    89be7194b83cd583c4b12f4bf7c19e9cf0e612b95312e9f4aedc968cd811bcd5

Meeting.kt associates channels 0–3 with speakers A–D. Break before a
pause over 850 ms or a word extending a segment beyond 11 s. Keep
3–11 s turns of at least six words. Select six evenly spaced turns
per channel in file order. Include 300 ms before and 400 ms after each.
For the second pass add mean-centred cafeteria noise scaled to 15 dB
using whole-clip energies. Start 11 s later per clip, wrapping offsets
modulo the room length minus clip length. Clip peaks at full scale.

Same host, engines, app revision, WER and timing definitions as above,
including the correction for fading pauses in this run. The 24 clips
have 488 reference words and total 191.9 s. Concurrent development,
emulation and benchmarking affect timings. Some speech can be audible
outside the annotated turn. This small sample represents one meeting.

| Engine | WER | Café WER | RTF | Café RTF | First ms | Final ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Parakeet v3 | 25.00% | 24.80% | 0.178 | 0.172 | 408 | 1,403 |
| Ultra | 11.89% | 14.75% | 0.223 | 0.217 | 483 | 1,719 |
| Tiny.en | 21.31% | 34.22% | 0.446 | 0.507 | 1,374 | 3,175 |
| Base.en | 21.72% | 28.69% | 1.066 | 1.008 | 3,434 | 7,630 |
| Small.en | 22.13% | 21.93% | 4.223 | 4.898 | 12,962 | 32,984 |

Ultra gave the lowest error counts on both versions of this meeting.
Small was slowest, especially under higher CPU contention. A single
word changes WER by about 0.2 percentage points here. The slightly
lower noisy errors on Small and v3 were one word each.

[ami]: https://groups.inf.ed.ac.uk/ami/download/
[cafe]: https://zenodo.org/records/1227121

## Swipe development follow-up

DBoard 0.1.0 on the Linux host above, 21 December 2026. Same dev file,
first 10,000 rows, no skipped traces. Beam 100, full FP32 stack,
GB dictionary, 0.65 tap gate and reference context. Concurrent builds,
emulator and speech runs make small speed differences inconclusive.

| Variation | OOV | Top 1 | Top 4 | p50 ms | p95 ms | KiB |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Dialect merge | 409 | 91.42% | 94.40% | 4.95 | 6.32 | 35912 |
| Second trie | 409 | 91.47% | 94.75% | 6.36 | 8.33 | 37012 |
| Hyphens | 401 | 91.50% | 94.48% | 5.46 | 6.87 | 35620 |
| Packed single | 401 | 91.50% | 94.48% | 5.19 | 6.32 | 35636 |
| Packed forms | 401 | 91.54% | 94.81% | 5.18 | 6.46 | 36116 |
| Training count ≥2 | 357 | 91.86% | 95.20% | 5.21 | 6.35 | 36108 |
| Training count ≥1 | 295 | 92.27% | 95.69% | 5.22 | 6.36 | 38416 |
| Also CSpell | 269 | 92.41% | 95.93% | 4.83 | 5.92 | 39916 |

The initial implementation always returned the most frequent form
on each path. A second search for other forms gave 35 more top-four
hits. Packing alternate terminals into the first search, including
hyphenated forms, gave 41 more than the initial implementation.
Among the first 10,000 traces, 73 references contained hyphens.
The original index missed all 73. The final variation found 31.
Capitalised targets of at least two characters with a nonzero word
index are a proxy for names. On 1,382 such targets, top-one rose
from 76.92% to 80.68%. This proxy includes some ordinary words.

The final variation adds about 4 MiB to process peak memory. On
the 2,000 clean tap words above, two wrong changes remained. Among
1,909 words with a simulated neighbouring key hit, fixes fell from
1,375 to 1,356 and wrong changes from 32 to 30. With the recorded
tap 0.45 key units towards the intended letter, fixes went from
1,560 to 1,546 with eight wrong changes in either case. Missing-space
fixes changed from 943 to 937 of 1,693, with five wrong changes each.
New names can compete with ordinary corrections. This trade-off is
accepted for the higher gesture recognition rate.

Use [the dictionary recipe](features/dictionaries.md) for the last
three rows. Omit the CSpell path for the training-only runs. The
packed index is the default. Use --single to skip alternate forms or
--alternates to separate them. Earlier rows predate the hyphen change.
The last run also predates filtering one additional low-frequency
offensive entry from the GB list. No test traces were used for tuning.

### Stress cases

Use a final argument after the 0.65 tap threshold. These trials used
the first row above. Each stressor was applied separately on the same
10,000 dev rows. The jitter generator uses MT19937 seeded with 42
and sums 12 uniforms minus 6 for approximate standard normal noise.
Scale each axis in units of its respective key spacing.

| Option | Change | Top 1 | Top 4 |
| --- | --- | ---: | ---: |
| --sequential | Previous guesses as history | 91.36% | 94.38% |
| --stride=3 | Every third sample and endpoints | 91.01% | 94.34% |
| --jitter=0.12 | Noise per coordinate | 90.21% | 94.00% |
| --speed=2 | Halve elapsed times | 91.16% | 94.40% |

Changing time and sampling independently is a controlled stress
test. Real errors may correlate across a path and with finger speed.

### Complete dev split

Replayed all 54,269 development rows on 21 December 2026 with no
skipped rows. Same host, revision, CSpell supplementation, beam 100,
0.65 gate and full models as above. Reference context unless marked.
The SHA-256 of dev.jsonl is
`8d9d34ec1c12f564d02dcb69cf132ba19d45b75632a205af90d3a81290e24972`.
The English GB dictionary used for these measurements has SHA-256
`0d8f8d221bc28b8df432b079aef7a2122db061f79c03f3fd33c340398cc60ad8`.

| Flag | Top 1 | Top 4 | p50 ms | p95 ms | KiB |
| --- | ---: | ---: | ---: | ---: | ---: |
| None | 92.32% | 95.79% | 5.10 | 6.30 | 40300 |
| --sequential | 92.24% | 95.76% | 5.39 | 7.48 | 40224 |
| --jitter=0.12 | 91.05% | 95.36% | 5.53 | 11.08 | 40120 |
| --stride=3 | 91.97% | 95.64% | 5.39 | 9.19 | 40248 |
| --speed=2 | 92.07% | 95.72% | 5.53 | 10.71 | 40340 |

In the unmodified case 1,530 words were OOV with 95.82% error.
The other 52,739 scored 94.88% and 98.45%. For 5,189 adjacent
repeats the scores were 85.32% and 91.42%. For 4,361 fast multi-letter
traces they were 94.15% and 96.40%. The 7,102 capitalised targets
away from sentence starts scored 78.54% and 85.15%. These are web
traces. They omit competing touches, long presses, Android dispatch
and editor delays. The machine was also running speech experiments.

### Selective swipe smoothing

On 22 December 2026, tested the changes based on 9686b74 on the same
Linux x86-64 AMD EPYC host. Used the GB dictionary above, the full FP32
pack, beam 100, reference history and Android-style routing. The C++
replay mirrors the Kotlin filter. It excludes UI, worker queuing and JNI.
Each comparison took the first 10,000 rows in file order, none skipped.
Use the development and test splits and hashes above. Set DATA to each
file in turn. Append --jitter=0.12 to each command for the stress case.

    replay=build/host/swipe_bench
    "$replay" "$DICT" "$MODEL_DIR" "$DATA" 10000 100 full 0.65 --android
    "$replay" "$DICT" "$MODEL_DIR" "$DATA" 10000 100 full 0.65 --android \
        --adaptive --smooth=27

Use the second command for the new behaviour. For each interior point
compare its position with the time-interpolated line between neighbours.
Count deviations over 0.105 key units when the neighbours span 1–48 ms.
At least six and 70% of all interior samples must qualify. Then apply
triangular weights falling to zero at 27 ms, keeping endpoints and time.
This protects short gestures, deliberate corners and sparse paths.

On development data the original paths scored 92.27% top one and 95.79%
top four with either policy. With added jitter these rose from 90.59%
and 94.92% to 91.31% and 95.06%. Chose the filter on development data.
The following results use the separate test split. Four concurrent runs
shared the host, so timing differences are descriptive only.

| Input / filter | Top 1 | Top 4 | p50 ms | p95 ms | Peak KiB |
| --- | ---: | ---: | ---: | ---: | ---: |
| Original / off | 91.43% | 95.52% | 4.35 | 5.08 | 39884 |
| Original / on | 91.43% | 95.52% | 4.34 | 5.06 | 39888 |
| Jitter / off | 89.64% | 94.35% | 4.34 | 5.25 | 39840 |
| Jitter / on | 90.28% | 94.62% | 4.39 | 5.24 | 39836 |

Filtering activated on 4 original and 7,459 perturbed traces. With
jitter the net improvement was 64 first choices, including 5 among 989
repeated-letter words. OOV error among 282 words stayed at 93.97% clean
and 94.33% with jitter. Added noise is synthetic. The recorded sample
does not establish a clean accuracy gain or an advantage on real phones.

### Including flagged dictionary entries

On 22 December 2026, compared b63a408 to the revised English dictionary
loader on the same Linux host. Replayed the full test split with the
GB dictionary, reference history, full FP32 pack and adaptive smoothing.
Both runs processed all 49,970 gestures. These native tests exclude the
keyboard UI and personal ranking.

    replay=build/host/swipe_bench
    "$replay" "$DICT" "$MODEL_DIR" test.jsonl 0 100 full 0.65 --android \
        --adaptive --smooth=27

| Dictionary | Top 1 | Top 4 | Outside dictionary |
| --- | ---: | ---: | ---: |
| Previous | 92.03% | 95.68% | 1,365 |
| Revised | 92.08% | 95.74% | 1,329 |

The native test checks both the tap index and swipe terminals for
all 1,304 flagged GB entries and 1,301 US entries. This establishes
eligibility. Gesture shape and context still affect rank.

For each dictionary, kept the test gestures whose normalised target
matched a flagged entry, ignoring case. Set each word_idx to zero to
remove preceding context and replayed with the same options. The sets
overlap. Each revised dictionary recognised every target as a known word.

| List | Gestures | Previous top 1 | Revised top 1 | Revised top 4 |
| --- | ---: | ---: | ---: | ---: |
| GB | 36 | 0 | 31 | 35 |
| US | 56 | 23 | 50 | 54 |

Ran tap_bench on held-out.tsv with each dictionary. Across the 11,458
synthetic omissions, repeats, swaps, adjacent keys, boundary offsets
and missing spaces, correct automatic changes went from 7,575 to 7,583
for GB and 7,497 to 7,505 for US. Wrong changes went from 107 to 103
and 99 to 96 respectively. Each configuration changed two of the
2,000 unaltered controls incorrectly.

### Swipe preferences

The [26 December replay](technical/typing-evidence.md) measures whole
sentences twice after practice, including changes of motion, taps,
retyping and erasing an unwanted swipe. The following results describe
the earlier ranking policy.

On 24 December 2026, a temporary host probe logged the top four
results and scores from the revised GB replay above. The full 49,970
rows again scored 92.08% first and 95.74% in the top four. Excluding
1,318 taps and 135 paths outside the grid left 48,517 decoded swipes.

| Intended word | Swipes |
| --- | ---: |
| First | 44,817 |
| Second or third | 1,699 |
| Fourth | 130 |
| Absent from all four | 1,871 |

Of the 3,700 misses, 2,001 were beyond the reach of the earlier
top-three preference rule. Of those, 1,263 were outside the dictionary.
Adjacent repeated letters scored 85.98% first on 4,873 swipes.

The JVM replay gave each of 680 anonymous sessions a fresh Vocabulary.
For each swipe in file order, open a normal text field with the reference
words before word_idx. Pass the decoder results to Typing.wordSwipe.
Compare the inserted word to the target ignoring case. In the correction
trial, call Typing.choose whenever a miss has a correct visible alternative.
The next field retains the session's preferences. The decoder still uses
only contiguous reference history as above.

Repeat the same inputs in the same order, retaining each session's
preferences. Both columns count first-choice errors before any tap.

| Preferences | First pass | Exact repeat |
| --- | ---: | ---: |
| None | 3,700 | 3,700 |
| Learn every insertion | 3,876 | 4,030 |
| Also pick correct alternatives | 3,818 | 2,190 |

On the first pass with 1,947 simulated corrections, preferences changed
132 first choices. They fixed six, spoiled 124 and changed two wrong
guesses to other wrong guesses. Of the 124 regressions, 119 came at
sentence starts, including 84 changes from “he” to “the”.

Exploratory trials used WordPreferences directly with the same simulated
corrections. The unchanged rule reproduced both error counts. Each row
below changes only how sentence starts are handled.

| Trial | First pass | Exact repeat |
| --- | ---: | ---: |
| Skip personal ranking | 3,704 | 2,272 |
| Only count explicit corrections | 3,703 | 2,071 |
| Require the same previous correction | 3,701 | 2,054 |
| Limit the score gap to 1.0 | 3,701 | 2,124 |

The third trial allowed a promotion only if the last explicit correction
of that first guess at a sentence start led to the proposed replacement.
The fourth rejected promotions more than 1.0 decoder score unit below
the winner. This threshold came from the first 10,000 development rows.
The scores are uncalibrated. We explored the other rules after seeing the
test errors. They need independent validation. None shipped in DBoard.

These are prompted web gestures. Reference text avoids carrying forward
mistakes. Repeating identical phrases favours memorisation. The simulation
omits manual retyping, dictionary additions, phone touch handling and
longer-term personal histories. See the
[model review](research.md#swipe-accuracy-and-learning).

## Recorded taps

Use Keith Vertanen and Per Ola Kristensson's [IUI 2023 corpus][iui].
Get vertanen_noisy_typing_json.zip from [Zenodo][taps] under CC BY 4.0.
The archive SHA-256 is
`286468f58cc2d91acda2955035db15ec06eb309ae40dce1af16ebdb24e7fa821`.
Extract keyboards.json and noisy_typing.json together under TAPS.
Only the supplementary JSON data is needed. See [build](building.md).
CMake with SWIPE_ROOT enables both variants. For counts alone use
-DTAP_DATA=ON with nlohmann-json3-dev.

    cmake --build build/host --target phone_bench
    build/host/phone_bench "$TAPS" dev_word --centred
    build/host/phone_bench "$TAPS" dev_word
    build/host/phone_bench "$TAPS" dev_word --models="$MODEL_DIR"
    build/host/phone_bench "$TAPS" test_word --models="$MODEL_DIR" --adapt
    build/host/phone_bench "$TAPS" test_word --models="$MODEL_DIR" --half
    build/host/phone_bench "$TAPS" test_word --models="$MODEL_DIR" \
        --adapt --prefixes

With --adapt, replay each profile in order and simulate a correction
when a missed target is available on the strip. Use --half to take
every other opportunity. Both trials check the original automatic
fix on every word and time both native searches in alternating order.
Add --prefixes to compare visibility before and after using more
model results for completions. This still replays completed words.
See [results and limitations](technical/typing-evidence.md).

The program reads the word-aligned phone partition. Ignore deleted
chunks. Use the first observation per tap. Compute the QWERTY pitch
from Q to P and row spacing from Q to Z, then choose the nearest row
and letter within the row. Bound each offset to ±0.6 of one spacing.
The centred trial hides those offsets from the ranker. The reference
provides previous words, up to eight. Use --sequential to substitute
previous results. No identifiers or sentences enter the report.

The 21 December experiment used the same Linux CPU and GB file as
the complete dev swipe trials. Of 2,362 development records, one
lacked a reference and one did not align. 2,360 sentences supplied
15,305 targets, 22 OOV. Case is ignored. The raw key sequence matched
9,282 words (60.65%). Visible counts the original plus two suggestions.
Wrong counts all automatic changes to a non-reference spelling. Each
variant changed one correctly typed word to an incorrect one.

| Experiment | Correct | Correct % | Visible | Wrong |
| --- | ---: | ---: | ---: | ---: |
| Counts, centres | 11,252 | 73.52 | 13,491 | 157 |
| Counts, offsets | 12,342 | 80.64 | 14,398 | 148 |
| Plus neural context | 12,375 | 80.86 | 14,429 | 140 |

This benchmark measures the ranker. Known boundaries and nearest
letters exclude mistakes involving space and control keys. It also
excludes the editor's confidence vetoes, latency and case handling.
Conditions include deliberately difficult entry on tiny keyboards.
For vt_exp3/normal the final variant gave 679 of 769 (88.30%). For
vt_exp3/tiny it gave 547 of 1,296 (42.21%). Interpret the combined
figure only as a comparison on this sample.

On 22 December 2026, repeated the offset runs on test_word for b63a408
and the revised dictionary. Of 45,757 targets across 7,757 sentences,
25,403 matched the raw taps. Six unaligned and six unlabelled sentences
were omitted. Out-of-dictionary targets fell from 115 to 76. Correct
counts the final word after any automatic replacement.

| Variant | Correct | First suggestion | Visible | Wrong |
| --- | ---: | ---: | ---: | ---: |
| Previous counts | 37,369 | 18,468 | 42,646 | 478 |
| Revised counts | 37,364 | 18,462 | 42,651 | 478 |
| Previous neural | 37,527 | 18,720 | 42,735 | 460 |
| Revised neural | 37,523 | 18,719 | 42,741 | 460 |

With neural context, final accuracy fell from 82.014% to 82.005%.
Each neural run changed four correct inputs incorrectly. Each
counts-only run changed three. These comparisons use no learned profile.

[iui]: https://doi.org/10.1145/3581754.3584174
[taps]: https://zenodo.org/records/24225302

## Segment boundaries

Use the speech data recipe with a separate 40-item midpoint sample.
The command below creates pcm-dev using floor((i + 0.5) × N / 40).
The 120 clips have no duplicate IDs with the original sample. The
same JVM, models, WebRTC VAD and WER metric apply.

    build/host/speech_data "$DATA_ROOT" 40 --dev
    ./gradlew :testDebugUnitTest --tests '*SpeechBenchmark*' \
        -PtestModels="$MODEL_DIR" -PspeechData="$DATA_ROOT/pcm-dev" \
        -Pengine=PARAKEET -Pprobe=windows -Plimit=40 --info

Repeat with ULTRA and with pcm instead of pcm-dev. This selects
clips at least twelve seconds long. No previews. The first number
in each pair is errors carrying token, decoder state and duration
over a continuous cut. The second resets all three. Both reset on
a pause. The 18 s trial always carries state.

| Engine | Sample | Words | 12 s | 18 s | 24 s |
| --- | --- | ---: | ---: | ---: | ---: |
| v3 | Midpoint | 387 | 14 / 9 | 12 | 6 / 6 |
| v3 | Original | 352 | 83 / 8 | 17 | 14 / 7 |
| Ultra | Midpoint | 387 | 5 / 6 | 7 | 7 / 7 |
| Ultra | Original | 352 | 9 / 9 | 8 | 9 / 9 |

The original group includes eight clips, the midpoint nine. A few
unstable results can dominate WER. In a separate -Pprobe=libri run
with v3 on all 40 midpoint book clips, there were 22 errors over
877 words with the original windowing versus 14 on entire utterances.
Adding noise at 60, 40 or 25 dB gave 14, 15 or 17 errors respectively.

The 0.1.1 candidate uses the 12 s reset condition for Parakeet v3.
Earlier production-path measurements are for the original carry
condition. Ultra and Whisper retain their previous behaviour. Use
the same windows probe for direct comparisons of the two settings.
