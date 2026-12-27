# Swipe, tap and learning decisions

27 December 2026. See [measurements](typing-evidence.md) for the
experiments and [learning](../features/personalisation.md) for the
controls. This records the behaviour we want, the changes in this
patch and questions for later phone tests.

## Continuing on another machine

Install Git LFS, then run the following in the checkout.

    git lfs install --local
    git lfs pull
    ./gradlew :testDebugUnitTest :assembleDebug

See the [build prerequisites](../building.md) first. The standard
tests include a scored 12-word example. For the real FUTO model,
follow the [Linux replay instructions](typing-evidence.md#reproduce-on-linux).
The host decoder, weights and public recordings are external inputs.
A normal build skips the model replay when no pack is supplied.

Start with [Typing](../../src/main/kotlin/org/dboard/editor/Typing.kt)
for accepts, edits and retries. In the sibling language directory,
Swipe.kt handles decoding and WordPreferences.kt ranks the results.
SwipeReplayTest.kt in the JVM tests drives the complete loop.

The next check is an Android session with independent repeats and
topic changes. Compare immediate retries with deliberately repeating
a correct word. Keep the original reachable and verify that reversing
a correction after restart cancels it. The recorded results use
simulated repetitions. See the [test log](../testing.md) for limits.

## What prompted the change

An occasional wrong word is very noticeable in a sentence. Even
independent 95% word accuracy gives only about a 54% chance of a
perfect 12-word sentence. In practice an earlier mistake changes
the context, so count whole sentences directly.

The request was for a glide experience close to [Gboard][glide],
with easy [repairs][edit], using the installed [FUTO model][futo]
and learning locally. Our check is to practise a 12-word sentence
three times, then get it right twice in a row with fresh variations
of the strokes. Include everyday speech, software terms and names.
Track first choices and words available in the strip separately.
The [emulator comparison][paired] used the Gboard versions included
in two Google APIs images and a small public sample. We have no
head-to-head measurements against current Gboard on phones.

[paired]: ../testing.md#public-sample-for-android-27-december-2026

### Erasing a swipe and trying again

A tester described getting an unwanted word, deleting it and trying
a similar motion. This is useful feedback even without a chip tap.
Repeating the same answer is frustrating. Deletion tells us which
answer to avoid here, but gives no reliable label for its replacement.

- Track the last swipe in this editor while deleting characters or
  dragging left on Backspace. Require the entire word to disappear.
  Keep whole-word undo and ordinary character deletion.
- On another swipe at that position within eight seconds of deletion,
  prefer the first fresh result within three FUTO score units of the
  decoder winner if the usual insertion was erased. Keep that insertion
  accessible. Remember up to three attempts to avoid alternating between
  two rejected words. If no alternative qualifies, trust FUTO.
- Typing elsewhere, changing selection, cancelling input or switching
  fields ends a retry. An automatic retry earns no long-term credit.
  An explicit selection or edit can teach the final word. Private
  fields and disabled learning skip this feature.
- Eight seconds is a usability choice. Verify it with slower users.
  A person can also delete a correct word and want the same word back.
  The [retry measurements](typing-evidence.md) cover both directions.

## What the decoder contributes

The previous adapter discarded the scores. Popular choices in unrelated
phrases could beat clear gestures. Automatic guesses also became
evidence for future guesses, especially at sentence starts.

1. Keep the existing touch geometry, timing, selective smoothing, beam
   width 100 and English scoring file. FUTO receives up to eight words
   from the current sentence. The final score already includes its
   context model when available. Adding that prediction again would
   count the same evidence twice.
2. Usually request eight results. With a specific correction, repeated
   word or explicit pick in a matching phrase, give one confirmed
   spelling a small additional trie for this search. Take the spelling
   and frequency from the active dictionary. This lets FUTO score paths
   pruned from the large trie. All tries use the same neural pass.
   Request up to 32 results in this case. Keep the raw gesture score
   (CTC) alongside the contextual and combined scores.
3. The language worker owns all tries and the native decoder. The
   temporary trie has a stable handle. Clear it after the call, even on
   failure. No file access, second encoder or background training is
   needed. Sentence starts supply no extra trie.
4. Compare the first eight results when the first two are within
   two score units or fourth and fifth place are that close.
   Measure start and lift errors in key pitches. Compare the shapes
   of the recorded and ideal paths. With previous words, also compare
   total travel and consult the stronger of two bundled phrase counts.
   Require a quarter unit more evidence if both model components
   agree. At sentence start, give common spellings a small boost
   and halve the weight on endpoints. Limit the change relative to first
   place to two units. A fourth option can therefore change even if
   the leader was clear. Keep the original combined winner in the
   first four. Leave deeper results for personal ranking.
5. Compare scores only within this swipe. Personal ranking must find
   the spelling among FUTO's candidates. Display one insertion and
   up to three alternatives. A promoted word leaves the original
   available in the strip. Preserve the original through edits,
   including a partially deleted apostrophe or hyphen.

## Comparing paths

SwipeShape samples the trace at 13 equally spaced points including
the start and lift. Sample the line through each candidate's letter
centres the same way. Count distance in key pitches. Ignore stationary
segments so a pause or a doubled letter cannot cause division by zero.

Subtract the mean displacement before comparing matching samples.
This leaves the start and lift checks to handle absolute position.
At the 11 interior samples, compare the direction between the adjacent
points on each path. Add the average cosine of those angles and
subtract the mean distance between centred samples. A sharp reversal
with no net direction contributes zero to the cosine sum. With history
also subtract 0.2 per pitch of length difference, up to 1.2 units.

Sample the actual trace once. Reuse the candidate buffers across
spellings. This takes one walk to measure each path and one to
sample it. No training, path archive or second decoder call is needed.
The overall two-unit limit still applies.

## Adjusting swipe height

Keep the first and last heights with the pending alternatives. For
a confirmed choice, measure vertical errors relative to the first
and last keys in the selected word. Limit each to ±0.6 row pitches
and average the two. Editing the choice cancels this sample and
invalidates its score gap. Automatic insertions supply no sample.

The language worker keeps a count, sum and sum of squares in memory.
At 32 examples discount both sums by 31/32 before adding another.
Require at least three choices. The absolute sum must reach 1.5
times the square root of the sum of squares, with a floor of 0.04
per example inside the square root. Add six neutral examples to the
denominator of the mean. Ignore shifts up to 0.03 rows and cap the
rest at 0.16 rows. Subtract that shift before filtering the trace.
This changes neither the visible trail nor which key starts a swipe.

Updating the dictionary clears these totals. Private inputs bypass
the adjustment. The [replay](typing-evidence.md#swipe-height) uses
other strokes in the same public session and counts regressions too.

## How much a choice counts

One table covers up to three preceding words and sentence starts.
Update all shorter nonempty suffixes as fallbacks. Only the exact
context can overrule a swipe. An ordinary completed literal adds one
point, a choice adds two and a correction adds five. Reduce the rejected
word by the same amount. The points order the history. They are on
a different scale from the decoder scores.

This is a small adaptive cache alongside a fixed neural model. For
background see [Adhikary and Vertanen on personalisation][cache].
Do no model training on the phone. At 32 total points, halve the
row before adding the new evidence. Forget entries rounded down to
zero. Clear readable spellings and automatic promotion evidence for
entries reduced to one point. Keep only the eight highest scores,
breaking ties by the most recent confirmation.

[cache]: https://www.keithv.com/pub/personalization/adhikary23_interspeech.pdf

For example, suppose the gesture after “please send” yielded “legs”
and the user chose “logs”. Compare the gap between the scores for those
two words on the next gesture. A tiny gap between first and second
says little about a distant fourth option.

| Evidence in the same context | Initial gap on the next swipe |
| --- | --- |
| Sentence start, same rejected winner | 1.25 per correction |
| One previous word, first correction | 1.25 |
| Two previous words, first correction | 4 |
| Two previous words, a new mistake | 1.25 after one correction |
| Repeated uses worth four points | 0.5 after one word, 1.25 after two |
| Only a shorter fallback row matches | No automatic change |

After two or three words, a confirmed pick with a better motion
score can win within 0.75 units. Two picks raise this to 2.5. If
the motion scores differ by at most one against the preferred word,
also consider the general language penalty. Offset at most the model's
actual contribution, capped at 5.5 extra units above 1.25. Read the
weight after recognition, since FUTO changes scoring profiles inside
the call. The pinned model uses 0.7016 with history and no context
score at sentence start. A preference cannot
insert a word absent from this gesture's results.

For repeated explicit corrections of the same winner, use the gap
seen at selection, rounded up with one unit of slack. Keep the larger
of the first two observations. From the third, a closer selection can
reduce this allowance by one unit at a time. Keep at
least the first allowance and cap it at 10 or 18 for one or two
previous words. Without an observed gap, as after retyping a missing
word, allow four more units per repeat. A different winner can use
this count only with two matching previous words. Cap correction
counts at three. Sentence starts always keep their own smaller limit.

With only one preceding word, two corrections of the same winner
can offset at most 1.25 units of the model's language penalty. Require
a measured gap and a raw motion deficit within twice the allowance.
Keep the total at or below 10.

Generic tie breaking cannot increase the gap a correction must clear.
With two matching words, check why a correction lost. A rare name
within two raw motion units of the winner can recover up to half
the language disadvantage, capped at four extra units. When the
language model favours the correction and a measured allowance
supports it, allow another 1.5 units of variation instead. Keep
the overall cap. Repeated selections matching three previous words
can also use one extra unit on a measured gap. Apply only one such
adjustment and require the same rejected winner.
For a different mistake a better motion score can lift the initial
limit from 1.25 to 2.5. Missing scores leave the basic rule in place.

These are empirical choices for the pinned English model. Recheck
them when changing models. A close call should not become a rule
that overrides every clear stroke. Selecting the decoder's original
word cancels a promotion without creating the opposite rule.

## One path for feedback

- Typing holds one pending observation. Settle it after a successful
  boundary, including an implicit space, a following prediction or
  a successful send. On close, confirm an explicit known suggestion
  only after checking the same editor, cursor, text and dictionary.
  Discard it on undo, an edit or detachment. Punctuation waits for
  separation so a domain fragment cannot teach a name. Swipes and
  automatic fixes never teach their own guesses.
- When the next key overtakes a dictionary request, a small exact
  lookup can check membership on the worker without cancelling newer
  suggestions. Stale replies cannot change text. Discard feedback
  after navigation, deletion, dictionary changes or session closure.
- Gate unfamiliar words before publishing either the spelling or a
  readable successor. Preserve intentional case with a bit mask. See
  [admission and removal](../features/personalisation.md). Manual
  additions stay available for names the heuristic misses.
- Native spelling decides an automatic fix before allowing personal
  prefix matches of three or more letters. Keep exact personal words
  protected. Skip fuzzy matching of personal names. The literal and
  the actual fix remain visible. A repeated explicit spelling choice
  can redirect an existing fix to another candidate after the same
  typo and context. Keep separate rejected identifiers and counts
  for spelling and swiping so the two can coexist after a restart.
- Predictions and completions share this history. They can fill a
  blank strip. Otherwise move one plausible word into reach. Require
  repeated use in that context before introducing an absent word into
  a full strip or letting it lead. A known correction already in the
  spelling list can lead sooner. FUTO predictions still combine with
  [local counts](../features/predictions.md).

## Privacy and recovery

Keep the existing on-device storage and field policy. The profile
contains bounded counts, a small correction allowance, confirmed
spellings and salted identifiers. No traces, per-swipe score lists,
sentences, timestamps, app identities or network calls are added.

Version 1 did not distinguish accepted words from automatic guesses.
The version 3 reader retains removals and reduces those successors
to anonymous first uses. Discard ambiguous pending evidence. Keep
version 2 counts, removals, corrections and pending names in their
original contexts. They have no third word or explicit pick counts.
The personal dictionary is separate and survives. Invalid learning data
falls back to empty history. For unwanted choices use the bin or
**Clear words and learning**. See [privacy](../privacy.md).

## What still needs testing

Measure end-to-end latency, accidental deletions, missed frames and
edits per sentence on phones. Include opposite corrections, new
phrases, abrupt topic changes, quick retries and people who rarely
use the strip. Check the 65 ms strip delay, 200 ms late-fix window
and the 350 ms budget for gestures ahead of a tap. Use prepared
prompts and aggregate counts. Do not record personal conversations.

[Adaptive tap offsets](typing-evidence.md) can reorder suggestions.
Some profiles regressed in replay. Check those cases and measure
latency on actual hardware before considering changes to key geometry
or automatic replacements.

[futo]: https://huggingface.co/futo-org/futo-swipe
[glide]: https://support.google.com/gboard/answer/2811346?hl=en
[edit]: https://support.google.com/gboard/answer/7068415?hl=en
