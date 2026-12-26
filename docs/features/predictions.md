# Next-word prediction

Suggestions stay hidden until the field contains a letter or digit.
Punctuation, symbols and spaces alone keep them hidden, including after
deletion. Typing or swiping a word enables suggestions. A space still allows
next-word predictions. TypingTest passed with learned first words,
late replies after deletion and text cleared by the editor.

The local model in dictionaries/context.tsv.gzip stores the most frequent
successors to one or two words. The language engine tries two words
first, then fills gaps with one-word context. It uses a sentence-start
marker when no previous text is available. The same evidence rewards
contextual completions during typing. No speech or swipe files are
needed. Unseen contexts can yield no predictions.

With **Learn from typing** on, the keyboard can reuse a corrected
swipe when you tap a prefix or ask for the next word. A single
choice can move an existing prediction into view. Repeating it in
the same context can bring it to the centre. A learned word can fill
an empty strip. The [personal counts](personalisation.md) also work
without model downloads. Private fields use the general models alone.

## Training data and reproduction

The [Tatoeba][ta] English CC0 export from 19 December 2026 has compressed
SHA-256
`5f618742ccf2485934b2f56573d6b4f61bc7a6ccc6e87e0c12ddb6a47f554cfa`.
The [swipe training split][sw] supplies extra sentence prompts.
Use revision d71bf5fd7f45b3e7c2ed2d76a21b0dbd3b4ba566.
The uncompressed train.jsonl SHA-256 is
`6e12f113459857e08f235ad7007af5519e6b3f01e0fdaaff39b988827e588365`.
No gesture coordinates or session identifiers are needed by the model.
The exported Tatoeba file is updated periodically. Archive the matching
input if exact regeneration is needed. The trained file is included
so that application builds do not depend on the live export.

    cmake -S . -B build/host -G Ninja -DTRAIN=ON
    cmake --build build/host --target train
    bzcat eng_sentences_CC0.tsv.bz2 > cc0.tsv
    build/host/train cc0.tsv train.jsonl held-out.tsv spellings.tsv \
        > context.tsv
    gzip -n -9 -c context.tsv > src/main/assets/dictionaries/context.tsv.gzip

Install nlohmann-json3-dev for this offline training tool. It deduplicates
the sentences, reserves Tatoeba IDs divisible by ten, weights other
Tatoeba sentences twice and adds each unique training prompt once.
The tool saw 131,051 unique sentences including the holdout. It keeps
up to 32 successors per context with weighted count at least three.
The English dictionary filters unknown predictions at load time.
The last argument exports counts of individual spelling variants
for [dictionaries](dictionaries.md). No held-out record is used.
See tools/train.cpp and tools/tap_bench.cpp.

[ta]: https://downloads.tatoeba.org/exports/per_language/eng/
[sw]: https://huggingface.co/datasets/futo-org/swipe.futo.org

## Optional neural prediction

With Swipe typing enabled and the English pack ready, the same
context model also proposes likely next words. It considers up to
eight preceding words when Next-word suggestions is enabled.
Candidate spelling comes from the active
English dictionary. Exclusions and unknown entries are filtered out.

An equal-weight sum of reciprocal ranks combines up to 12 neural
results with six local count results. A word ranked first by one
source and second by the other scores 1 + 1/2. A tie preserves neural
order. The three leading words are displayed. This keeps the two
sources comparable without assuming their scores mean the same thing.
See the [comparison](../benchmarks.md). Without the model, during
loading or if inference fails, local counts remain available.

Swipe.kt uses the separately licensed FUTO Swipe Model. LanguageWorker
runs inferences serially and drops stale results. Native language.cpp
implements the combination tested by predict_bench and LexiconTest.
The thread handling key presses never waits for model loading.

LanguageWorker reuses the last context and up to 12 predictions in
memory while you type the following word. Each matching spelling gets
a bounded bonus that falls with neural rank. The dictionary limits
and known-word protections still apply. A session change clears this
cache. With the model absent or predictions off, the spelling ranker
uses local counts. See the [recorded tap study][taps].

[taps]: ../benchmarks.md#recorded-taps

Tap a completion or prediction to accept it. The strip can then offer
the following word. Tap that to append it with a space. Punctuation
still attaches directly. Immediately after a swipe, the strip first
offers replacements. Accepting one switches to next-word suggestions.
TypingTest exercises both sequences, including repeated acceptance.

The highest-ranked next word occupies the centre of the strip, as
does the first alternative after a swipe. Shift and caps lock update
the case of next-word predictions immediately. The ranker does not
run again for this display change.
