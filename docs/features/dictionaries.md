# English dictionaries

British English is selected initially. In Typing → Language you can
switch to American English. Each list also accepts words from the
other dialect at a lower weight. Both lists include inflections,
technical terms, names and contractions. No permissions or model
files are needed.

The English index uses ASCII letters. Apostrophes and internal hyphens
are skipped on the path. For example, swipe the letters of “wellknown”
to enter “well-known”. Two spellings on one path, such as “shell” and
“she'll”, can both reach the gesture ranker. The tap ranker can use all
forms. DBoard keeps accented letters you type. They are outside this
English index. Unknown names can be [added](personalisation.md).

## Contents

- AOSP LatinIME GB and US version 54 lists provide frequencies, exclusions
  and corrections. Lower-priority dialect entries lose 30 units, with
  a floor of 5 and a ceiling of 68. The normal autocorrection threshold
  is 75. Offensive labels never exclude words. When the source zeroes
  a flagged frequency, use its original value or 75 if unavailable.
- CSpell software terms, tool names, company names and people names
  contribute 29,609 entries. This includes GitHub, JSON and Kotlin.
  Use at least five letters for people and companies, four for technical
  terms. Keep alphabetic tokens only, up to 22 letters.
- An additional 27,932 entries come from the same public training
  sentences as [prediction](predictions.md). Observe each sentence
  once and keep the most frequent case per spelling. Retain forms of
  5 to 23 characters. Each doubling of count adds five frequency units
  to a base of 34, capped at 68. This is a weak signal. Unusual names
  and training spellings can still be mistaken for intended words.

Supplementary lists cannot overwrite a protected spelling, shortcut
or existing path. They can help recognise swipes, protect exact
spellings and supply alternatives. The result has 218,378 British and
220,900 American indexed forms. See [measurements](../benchmarks.md)
for the trade-off in speed, corrections and vocabulary coverage.

## Regeneration

Use tools/dialect.cpp and tools/train.cpp from the [host build][build].
A is the dictionaries directory of AOSP LatinIME at 127336e9.
C is the dictionaries directory of cspell-dicts at 04b42068.
Generate spellings.tsv using the training instructions above. Use gzip
with timestamps disabled. Preserve the accompanying notices. See the
[licence register][licences] for full revisions and sources.

    D=src/main/assets/dictionaries
    GB=en_GB_wordlist.combined
    US=en_US_wordlist.combined
    build/host/dialect "$A/$GB.gz" "$A/$US.gz" spellings.tsv 1 "$C" |
        gzip -n -9 > "$D/$GB.gzip"
    build/host/dialect "$A/$US.gz" "$A/$GB.gz" spellings.tsv 1 "$C" |
        gzip -n -9 > "$D/$US.gzip"

Omit the last three arguments for just the dialect merge. Test both
lists with src/test/cpp/language_test.cpp and the JNI path with
LexiconTest. See lexicon.cpp for indexing and language.cpp for ranking.

[build]: ../building.md
[licences]: ../technical/dependency-licences.md
