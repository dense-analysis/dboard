# Typing experiments and evidence

27 December 2026. Read the [design decisions](typing-plan.md) alongside
these results. All inputs were invented examples or public datasets.
We did not collect anyone's private typing. The phone tests described
in older guides predate this patch.

## What counts as success

The main question is whether a person can enter a sentence correctly
twice after a few practice attempts. Count an insertion before offering
feedback. Count a word as reachable if it is inserted or among the
three alternatives. Compare words without regard to case. Check name
capitalisation separately. In both evaluation rounds leave mistakes
in the editor, so they affect the next words. A sentence passes only
if all 12 words were inserted correctly on both rounds.

During three practice rounds, choose the target if the insertion
is wrong and the target is offered. Otherwise backspace over the
mistake and type the target. Finish with space. Reload the saved
profile, including the personal dictionary, before the two evaluations.
Only the test harness sees the intended word. The decoder gets the
current gesture and the text already entered.

### Reproduce on Linux

Use the [host build](../building.md#swipe-benchmark), the pinned
[standalone library][lib] and the [FUTO Swipe Model][futo].
Build the optional `swipe_jni`, `dboard_language` and
`gesture_samples` targets. Set MODEL_DIR to the unpacked swipe
pack containing scoring.json. The eight files used here matched
the SHA-256 entries for SWIPE in src/main/assets/catalog.tsv.
The replay used JDK 21, the Android AAR's Kotlin classes and
the corresponding JNI implementation built for Linux x86-64.

    ./gradlew :testDebugUnitTest --tests org.dboard.SwipeReplayTest \
        -PswipeModels="$MODEL_DIR"

For recorded sentences, get [FUTO's public gestures][data] at the
[benchmark revision](../benchmarks.md#dialect-change-and-held-out-evaluation).
Use test.jsonl, dev.jsonl or the informal Run 2 separately.

    mkdir -p .ignored
    build/host/gesture_samples test.jsonl --sentences \
        > .ignored/traces.tsv
    ./gradlew :testDebugUnitTest --tests org.dboard.SwipeReplayTest \
        -PswipeModels="$MODEL_DIR" -PswipeSentences=.ignored/traces.tsv

The test XML under build/test-results/testDebugUnitTest includes
per-pass totals. Use a separate path for each input or rerun the test
task if replacing data. The TSV contains **public** words and traces,
with session strings replaced by ordinals. Keep it out of Git. Do not
use real messages. The app contains neither this exporter nor the
test inputs. The normal Android build uses the published AAR.

Without external models, TypingTest exercises a 12-word loop with
controlled scores, changes in confidence and a profile reload.
SwipePreferencesTest checks how strong a disagreement can be.
Optional model tests require a working host decoder when requested.

### Compare the two rankings on the same stroke

Export the public recordings with the contiguous reference history
before each word. This check uses the actual Kotlin adapter, JNI and
Android trace filter. It excludes practice, app latency and user
interface interactions.

    build/host/gesture_samples test.jsonl --words > .ignored/words.tsv
    ./gradlew :testDebugUnitTest --tests org.dboard.SwipeReplayTest \
        -PswipeModels="$MODEL_DIR" -PswipeStrokes=.ignored/words.tsv

For each eligible stroke compare the highest original FUTO score with
the new first choice. Report both correct answers gained and correct
answers displaced. Both see the same gesture and at most eight earlier
words. No target goes into the history for its own stroke. This replay
can use the correct previous words even when the decoder missed them.
Use the sentence replay to see how mistakes affect later words.

Add `-PcompareSwipeHistory=true` to run the current decoder a second
time on each stroke that has preceding words. Remove just those
words in the second pass. Compare both the first choice and the
first four results. A gain means a correct answer with history
that the same build missed without it. A loss is the reverse.
The replay reports totals without printing the words or paths.

### Does learning transfer to another recorded stroke?

Use the same exported words, replacing `-PswipeStrokes` with
`-PswipeTransfer`. Pair consecutive occurrences of each nonempty
context of up to three words, pooling sessions in file order. Give
the earlier indexed word two votes in a fresh profile. Simulate a
pick if recognised, otherwise a correction. Only score the later
gesture and compare against the empty profile on that same gesture.
Do not use its target to select a hint.

| Split | Next target | Pairs | Empty correct | Gained | Lost |
| --- | --- | ---: | ---: | ---: | ---: |
| Dev | Same | 737 | 729 | 5 | 0 |
| Dev | Different | 6,979 | 6,429 | 0 | 1 |
| Test | Same | 587 | 584 | 2 | 0 |
| Test | Different | 6,064 | 5,620 | 0 | 0 |
| Run 5 English | Same | 478 | 455 | 5 | 0 |
| Run 5 English | Different | 2,940 | 2,621 | 0 | 1 |

Of 1,802 pairs with the same target, the empty profile already got
1,768 right. Two simulated confirmations fixed 12 of the 34 misses.
When the target changed, learning displaced two correct answers in
15,983 pairs. Both stayed visible. This test includes strokes from
different people. It gives little information about unusual words
or the gains a particular person will see.

## Revising the ranking and learning from picks, 27 December

Using the public splits above, compare the same FUTO results before
and after the geometry and phrase checks. The final score already
includes the neural context model when available. On a tie the first
returned maximum wins. This is a paired JVM test, so the raw baseline
can differ slightly from the older native-only results.

| File | Swipes | Raw first | Fixed | Displaced | New first | In four |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Dev | 52,648 | 48,641 | 257 | 110 | 48,788 | 50,588 |
| Test | 48,517 | 44,818 | 231 | 114 | 44,935 | 46,706 |
| Run 2 | 24,757 | 22,042 | 149 | 83 | 22,108 | 23,359 |
| Run 3 | 36,387 | 28,469 | 277 | 107 | 28,639 | 30,750 |
| Run 4 | 47,216 | 36,157 | 789 | 147 | 36,799 | 43,092 |
| Run 5 EN | 26,518 | 23,448 | 137 | 60 | 23,525 | 24,594 |

Across the six files, the new ranking fixed 1,840 mistakes and
displaced 621 correct answers. It improved first choices from
203,575 to 204,794 of 236,043 strokes (86.24% to 86.76%). More
than half the net gain came from Run 4. These totals give every
stroke equal weight. They include the development data.

With only endpoint and phrase adjustments the net gains on dev and
test were 79 and 75. Checking distance travelled with history,
strengthening the frequency prior without history and requiring more
evidence when both model components agree raised them to 108 and 100.
Looking up to eight places deep raised them to 110 and 101.
Comparing turns and relative positions raised them to 147 and 117.
Simply adding raw motion or language scores to the final score
could hurt.

To isolate the cost of the path comparison, time just Swipe.refine
on the host JVM. Rotate through 48 paths of 64 points with eight
candidate spellings. After 20,000 calls, measure the next 30,000.
Alternate versions on the same CPU for five runs each. The median
of the run medians was 2.48 µs before and 5.22 µs after. This omits
the neural model, dictionary and editor. Measure end-to-end latency
and battery use on a phone before drawing conclusions about either.

As a second check, replay test and Run 5 against the Android adapter
from commit `68a336b`. Compare individual stroke positions, including
the actual four returned by each build. First-choice gains and losses
matched the table. On test, visible targets rose from 46,648 to 46,706,
gaining 80 and losing 22. On Run 5 English they rose from 24,558 to
24,594, gaining 51 and losing 15. Reconstructing the former four
from the wider list and the motion winner gave the same net change,
with one extra gain and loss on test. Prefer the direct comparison.

Group that direct comparison by the session ordinals from
[`--profiles`](#swipe-height). Compare the number of correct words
in each session before and after the change, without practice.
The file order and gesture eligibility matched in both builds.

| File | Measure | Better | Tied | Worse |
| --- | --- | ---: | ---: | ---: |
| Test | First | 133 | 488 | 59 |
| Test | In four | 61 | 606 | 13 |
| Run 5 EN | First | 84 | 319 | 39 |
| Run 5 EN | In four | 36 | 396 | 10 |

Most sessions tied. An equal total can include both gains and losses.
A session may contain several sentences, and one person may contribute
more than one session. The counts do not measure individual users.

The biggest net gain in one session was four first choices on test
and twelve on Run 5 English. Removing that session still left a net
gain of 113 and 65 respectively. The largest net losses were two
and three first choices.

To check sensitivity to the mix of sessions, draw as many sessions
as the file contains, uniformly with replacement. Keep all strokes
and both rankings together within a session. Divide the total net
gain by the total number of eligible gestures in that draw. Repeat
20,000 times. The middle 95% of the changes in first-choice accuracy
ran from +0.16 to +0.32 percentage points on test and +0.17 to +0.40
on Run 5 English. This measures variation within these recordings.
It cannot account for development on the data, repeated participants
or the difference between the replay and a phone.

### A separate English sample

Dev, test and Runs 2 to 4 informed development. We first scored
Run 5 after choosing the eight-result ranking. We then tested the
path comparison on the other five splits before returning to Run 5.
From the same [public revision][data] take
`swipe-5/swipe5.jsonl`. Keep rows with language `en`, layout
`qwerty` and dual_finger equal to zero, in file order. That leaves
28,268 of 59,247 rows. The replay accepts 26,518 as gestures.
On this sample the net gain rose from 64 to 77 first choices with
the path comparison. First choices went from 88.42% to 88.71%.
We cannot exclude overlap with FUTO's own training material.

### Switching the dictionary

The table uses British English. Repeat the direct branch comparison
with US English and the same strokes, spelling and model weights.

| File | First before | Fixed | Displaced | First after | In four after |
| --- | ---: | ---: | ---: | ---: | ---: |
| Test | 44,830 | 231 | 111 | 44,950 | 46,716 |
| Run 5 EN | 23,459 | 139 | 67 | 23,531 | 24,587 |

In the first four, test gained 83 and lost 22 from 46,655. Run 5
gained 48 and lost 15 from 24,554. These are alternate dictionary
settings for the same 48,517 and 26,518 gestures. Counting both
locales in the overall total would count those recordings twice.
The [Android replay][android] uses the US dictionary on a much
smaller subset and includes the editor and touch event delivery.

[android]: ../testing.md#public-sample-for-android-27-december-2026

### How much does the preceding text help?

Separate two questions. First, compare the old and new rankings,
giving both the same history. In British English, the net first-choice
gain on test was 47 on the 12,325 swipes without context and 70 on the
36,192 with context. Run 5 English gained 14 on the 3,901 swipes
without context and 63 on the other 22,617.

Second, compare the current decoder with and without history. Removing
the context changes both the model's active scoring profile and the
phrase counts used to rank close calls. Neither pass has personal data.
The comparison measures their combined effect. It cannot say how
much of a gain came from the neural model alone.

Use the [paired comparison](#compare-the-two-rankings-on-the-same-stroke)
with British English. Include the unchanged sentence starts in the
totals. For an independent check, blank the second column of each
TSV, rerun the adapter and compare the positions in file order.

| Set | Measure | Without | Gains | Losses | With |
| --- | --- | ---: | ---: | ---: | ---: |
| Test | First | 44,402 | 802 | 269 | 44,935 |
| Test | In four | 46,604 | 132 | 30 | 46,706 |
| Run 5 EN | First | 23,093 | 565 | 133 | 23,525 |
| Run 5 EN | In four | 24,474 | 140 | 20 | 24,594 |

The net gains of 533 and 432 first choices include the context
support already present in the starting branch. Each stroke gets
the correct preceding words. An earlier mistake in real use could
lead to different predictions.

### Completing recorded sentences twice

Use the [12-word replay](#recorded-sentences) with one profile per
session and the same offsets and timing changes for both builds.
The old columns use the starting point of this work, `68a336b`.
Each count requires two successful attempts at the whole sentence.

| File | Eligible | Old empty | Empty | Old practised | Practised |
| --- | ---: | ---: | ---: | ---: | ---: |
| Dev | 235 | 117 | 119 | 221 | 223 |
| Test | 207 | 93 | 98 | 190 | 192 |
| Run 2 | 32 | 13 | 14 | 28 | 29 |
| Run 3 | 44 | 7 | 8 | 31 | 36 |
| Run 4 | 191 | 22 | 27 | 132 | 152 |
| Run 5 EN | 159 | 49 | 55 | 125 | 131 |

The last two rounds on Run 5 inserted 1,853 and 1,857 intended words
out of 1,908. These tests use variations of the same strokes. The
transfer trial above uses different recordings and shows much smaller
gains. Reloading the saved profile clears the height adjustment.
Height can still affect the alternatives seen during practice.
There is a trade-off between the two new rankings. With the path
comparison, two fewer practised test sentences passed than without
it, while seven more passed in Run 4.

### Mixing taps, suggestions and gestures

With the three-word cache, choosing suggestions during tap practice
made 23, 30 and 125 of the synthetic targets available as next words.
The two later swipe rounds inserted 144 and 143 intended words.
Eleven sentences passed twice, up from ten on the branch baseline.
With swipe practice all twelve passed twice. A separate control
replays six variations of seven other words after repeatedly picking
GitHub in the same phrase. Each correct insertion remained correct.

PreferencesTest checks version 1 and 2 upgrades, row ageing, phrase
backoff, corruption and removal. TypingTest and SwipePreferencesTest
cover immediate undo, closing an editor, exact spelling feedback and
deliberately picking a word that is unlikely in general English.
The following sections retain the 26 December baseline and methods.

## Swipe height

Export session ordinals with each stroke. Replay with the same
decoder and contexts as the cold ranking test. Keep one independent
height estimate per public session. No spelling preferences or tap
adjustments enter this comparison.

    build/host/gesture_samples test.jsonl --profiles > .ignored/people.tsv
    ./gradlew :testDebugUnitTest --tests org.dboard.SwipeReplayTest \
        -PswipeModels="$MODEL_DIR" -PswipeProfiles=.ignored/people.tsv

Score each target before providing feedback. If the first word is
wrong and the intended word is a valid spelling among the other
three, simulate accepting it. A second trial offers this feedback
only when the one-based row number times 37 modulo 100 is below 50.
Both trials use the [production adjustment][height]
and report sessions that improved or regressed. This tests the effect
of past selections under simulated feedback. It cannot predict what
an individual will choose or how long their dictionary stays open.

The numbers in brackets count sessions. Better and worse compare
the first-choice count for a whole session. The last column gives
the net change in targets available among the four choices.

| Split | Rate | Picks | Fixed | Lost | Better | Worse | In four |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Dev (678) | 100% | 1,783 | 51 | 29 | 11 | 7 | +5 |
| Dev | 50% | 868 | 33 | 16 | 9 | 3 | +2 |
| Test (680) | 100% | 1,765 | 39 | 34 | 13 | 11 | −1 |
| Test | 50% | 878 | 25 | 22 | 7 | 6 | 0 |
| Run 2 (261) | 100% | 1,243 | 49 | 36 | 11 | 6 | +5 |
| Run 2 | 50% | 615 | 32 | 27 | 6 | 4 | −2 |
| Run 3 (441) | 100% | 2,099 | 73 | 49 | 17 | 14 | +12 |
| Run 3 | 50% | 1,030 | 47 | 24 | 8 | 7 | +6 |
| Run 4 (959) | 100% | 6,255 | 191 | 139 | 56 | 29 | +14 |
| Run 4 | 50% | 3,033 | 121 | 68 | 36 | 20 | +12 |
| Run 5 EN (442) | 100% | 1,069 | 16 | 8 | 4 | 3 | +8 |
| Run 5 EN | 50% | 542 | 9 | 3 | 3 | 0 | +3 |

At full feedback the estimate affected 47,176 of 236,043 strokes.
It fixed 419 first choices and displaced 295. Of 3,461 sessions,
112 improved and 70 regressed. Most tied. At half feedback the
net gain was 107 words, with 69 sessions better and 40 worse.
This is a small average gain and some people can lose accuracy.
Disabling learning resets the adjustment.

[height]: typing-plan.md#adjusting-swipe-height

## Synthetic strokes

SwipeReplayTest draws 12 distinct 12-word prompts from home, travel
and software work. Examples include “server logs”, Android, GitHub,
Kotlin and an invented name, Vexloria. It moves between QWERTY keys
with eased motion, timing variation and independent aiming errors
up to 0.14 key widths and row heights. Each path passes through
DBoard's Trace and the real FUTO encoder, decoder and context model.

The empty profile got 142 and 140 of 144 words right on the two
evaluation sets. Eight sentences passed twice. With practice, the
previous build passed 11 twice. This patch got 144 of 144 on both,
all 12 sentences twice. A separate exercise teaches Vexloria by
tapping, chooses a completion, reloads, predicts and swipes it,
then checks private input and removal.

In a separate run, practise only by tapping. Pick the next word if
offered, otherwise take a completion or finish typing it. Of 144 words,
22, 31 and 121 were available as predictions in successive rounds.
After reload, swiping inserted 143 and 142 correctly. All 288 intended
words were reachable. Ten sentences passed twice, up from eight.
Choosing completions and predictions can help later swipes even when
the user never practised swiping the sentence.

These prompts helped tune the design. On 32 public strokes bundled
for integration testing, the decoder got 28 first and 30 in four
with no context. Neither test estimates typical phone accuracy.

## Recorded sentences

The converter requires 12 consecutive word positions, starting at
zero, from one prompt and one session. An early experiment skipped
over interrupted sequences. We discarded those figures and reran
with the strict exporter. Skip sentences with a start outside the
letter keys or any path that Trace would route to taps. Keep names,
misspellings and words absent from the GB dictionary.

Start with the recorded path. For attempts two through five, move
each stroke by a seeded offset of up to 0.07 key pitches on each
axis and scale timing by 0.9 to 1.1. The empty and practised runs
use the same two test variants. Give each public session its own
profile. Session IDs need not represent distinct people.

The following counts are complete sentences correct **twice**.
The old column uses the editor, profiles and language engine at
`bb6a245` with the same practice protocol. Its automatic guesses
could still update memory during evaluation. Reset that profile
after the empty-profile comparison and before practice.

| Input | Profiles | Eligible | Empty now | Old practised | Practised |
| --- | ---: | ---: | ---: | ---: | ---: |
| Dev | 161 | 235 | 117 | 196 | 221 |
| Test | 131 | 207 | 93 | 169 | 190 |
| Run 2 | 22 | 32 | 13 | — | 28 |

For the 2,484 words per test pass the counts were as follows.

| Round | Inserted | Reachable | Perfect sentences |
| --- | ---: | ---: | ---: |
| Empty 4 | 2,332 | 2,409 | 99 |
| Empty 5 | 2,331 | 2,412 | 98 |
| Practice 1 | 2,334 | 2,411 | 98 |
| Practice 2 | 2,396 | 2,426 | 133 |
| Practice 3 | 2,456 | 2,479 | 181 |
| Reloaded 4 | 2,472 | 2,479 | 195 |
| Reloaded 5 | 2,472 | 2,479 | 195 |

The old practised counts were 2,443 and 2,446 insertions. A version
with a fixed margin and a separate context trie passed 176 sentences
twice. Preserving the original swipe while deleting through an
apostrophe raised this to 183. Bounding promotion by the evidence at
selection and allowing close matches to a different mistake after
two matching words raised it to 190.

The recorded test split had already been examined during development.
These are simulated repetitions of one underlying recording per word.
The practice user repairs every mistake and knows the exact prompt.
Real users change their motion, skip corrections and change topics.
Do not extrapolate to an accuracy guarantee or a comparison with
another keyboard. Measure new people and independent repeats next.

## Erase and try again

A separate test starts each word with the correct preceding text.
Erase the complete result using the editor's word deletion and replay
a variation of the same stroke. Compare the new decoder winner with
the insertion using the retry rule. There is no saved feedback.
Also erase correct results to measure the cost to a person who
actually wanted to repeat that word.

| Set | First misses | Fresh stroke alone | With retry | Correct displaced |
| --- | ---: | ---: | ---: | ---: |
| Dev | 175 | 2 | 47 | 194 / 2,641 |
| Test | 150 | 7 | 47 | 182 / 2,329 |
| Run 2 | 24 | 1 | 9 | 29 / 360 |

The middle columns count recoveries among the original misses. The
last column is conditional on the first result and the unmodified
retry both being correct. It is not a rate of accidental deletion.
The public prompts do not record intent. This is why a deletion by
itself has a short lifetime and the original remains available.

Replaying the same test scores with a two-unit gap recovered 37
misses and displaced 97 correct repeats. Three units recovered 47
and displaced 182. Four units recovered 51 and displaced 304.
The fourth unit helped just four more errors at a cost of 122 more
displacements in the repeat control. We kept three units. The best
balance depends on how often a deletion means rejection in practice.

## Cost of checking a learned word

On the Linux host, alternate ordinary decoding and a search with
one known word in the extra trie. Use the 32 bundled gestures,
the history “in the” and the target as the hint to measure cost.
Discard two warm-up rounds and time ten rounds per mode. Across
320 calls each, median time was 4.39 ms with ordinary decoding and
4.43 ms with a hint. The 95th percentiles were 5.11 and 5.12 ms.
This measures a warm recogniser on x86-64. It excludes Android
input, scheduling, editor calls and rendering.

## What changed the design

The baseline learned its own automatic guesses. Two swipes for
“the” could make “he” lose at sentence start. A prediction could
survive immediate undo. The old dictionary needed three votes for
a name, but choosing an unknown literal once could already publish
it through the successor table. Delayed lookups could lose all
evidence for a quickly typed name. The same table now waits for
admission. See TypingTest and PreferencesTest for these cases.

### How far can ranking alone go?

The [original replay](../benchmarks.md#swipe-preferences) used the
GB dictionary and the full FP32 model. Of 52,648 dev strokes,
48,641 were right initially, 1,764 had the answer second or third
and 131 had it fourth. Another 690 missed despite a dictionary entry.
The other 1,422 were outside the index. Reordering four words cannot
solve all of those misses.

On 3,266 strokes with a gap under one unit to second place, only
1,548 winners were right. At a gap of four or more, 38,031 of 38,682
were right. Compare each proposed replacement with the winner,
including fourth place. Simply taking four of twelve results also
changed the fourth option on 720 dev strokes. FUTO v0.5.2 preserves
its best CTC match in the last slot after language reranking.
Keep that candidate when widening a search for a known correction.

### How much does the practice user matter?

For a larger, cheaper check, cache four and twelve FUTO results per
stroke. Replay the preference code with one profile per session,
reference context and no new dictionary entries. Use the four-word
list until there is an exact preference. Keep FUTO's CTC option when
expanding. The manual arm also retypes absent **indexed** targets.
These are first-choice error counts. This experiment isolates local
ranking and excludes the extra trie, the editor and unknown-word
admission. Identical traces repeat, without perturbation.

| File | Swipes | Base | First | After picks | Also retype |
| --- | ---: | ---: | ---: | ---: | ---: |
| Dev | 52,648 | 4,007 | 4,002 | 2,118 | 1,954 |
| Test | 48,517 | 3,700 | 3,697 | 1,885 | 1,727 |
| Run 2 | 24,757 | 2,715 | 2,702 | 1,428 | 1,300 |
| Run 3 | 36,387 | 7,920 | 7,919 | 5,715 | 5,450 |
| Run 4 | 47,216 | 11,061 | 11,061 | 4,360 | 3,275 |

First measures an empty start with visible mistakes corrected in
file order. The last two columns evaluate after three practice
passes. Test improved by just three on the first pass against
the bare model. The old ranking made 3,818 first-pass errors.
Avoiding harm mattered more than winning new phrases. Runs 2 to 4
are unfiltered stress sets with informal text and confusable words.

On test, give feedback on roughly half the rows by selecting where
`(oneBasedRow * 37) % 100 < 50`. Errors after practice rose from
1,885 to 2,791. Selecting a wrong alternative when available on
`(oneBasedRow * 41) % 100 < 5` instead gave 1,989 errors.
At 20% the result was 2,272. Repeating mistakes has a cost.

### Sharing preferences across entry methods

Use the same contiguous history for FUTO and local context here.
Ask for three next words when history exists. Also complete clean
two-letter prefixes for alphabetic targets of 4 to 32 letters.
Keep the literal and automatic replacement. On even rows, simulate
choosing a visible completion or typing the known word in full.
On odd rows, correct visible swipe mistakes. Freeze the initial
candidate lists for feedback. Measure both strips before each update.

On 40,510 dev predictions, the base list contained 11,585 targets.
Prepending qualifying preferences gained 26 and lost 98. Allowing
one change, using an existing candidate in the last slot after one
choice and requiring two uses in that context to lead or introduce
a word, gained five and lost four. On 23,042 Run 2 predictions the
respective gains and losses were 46 and 194, then two and one.
The limited rule left all 33,388 dev prefix outcomes unchanged.
These simulations support restraint. They give little evidence of
improvement for new phrases.

## Can a name taught by tapping work for swiping?

Give the existing second trie a glossary in advance. In dev file
order, take the first 128 distinct decoded targets outside the GB
index with 3 to 32 ASCII letters and an initial capital away from
the first word. Fold to lowercase and capitalise the initial. These
are proxies for names, selected using the answers. This tests the
effect of a correct admission. It cannot measure how often the
keyboard would learn a real name.

| Personal frequency | First of 139 | In four | Other correct words lost |
| --- | ---: | ---: | ---: |
| No entries | 0 | 0 | 0 |
| 68 | 98 | 126 | 0 |
| 140 as in JNI | 104 | 129 | 0 |

At 140, ten other swipes changed from one wrong guess to another
among 52,509 controls. As a separate check, three synthetic swipes
for “Vexloria” missed without the entry and ranked it first with it.

The same glossary affected unrelated taps. No target in the 45,757
phone test items was one of the 128 spellings. At 140 a saved spelling
appeared in 3,319 strips, 18 targets lost visibility and 12 automatic
fixes were suppressed, including 11 correct ones. At 68 there were
42 appearances, one visibility loss and no change to automatic fixes.
Reducing frequency also made names harder to complete. With three
centred taps, no history and 123 longer targets, visibility fell
from 108 to 27.

We also tested 140 with exact matches protected. We decided automatic
correction before allowing personal prefix matches, skipped personal
edit-distance matches and preserved the automatic fix in the strip.

| Minimum letters | Unwanted appearances | Targets lost | Fixes changed |
| --- | ---: | ---: | ---: |
| 2 | 3,075 | 15 | 0 |
| 3 | 731 | 3 | 0 |
| 4 | 113 | 2 | 0 |

Starting at three letters still offered 107 of those 123 names.
After four letters, 117 of 118 were visible. All 128 complete
spellings were protected. Real users may value short prefixes and
fuzzy name matches differently. Test the trade-off on phones.

## Recorded taps

Use the [recorded tap recipe](../benchmarks.md#recorded-taps) for
Vertanen and Kristensson's [phone data][phone] with its known word
boundaries, reference history and key offsets. Run `phone_bench` on
`dev_word` with and without `--models="$MODEL_DIR"`. Count the literal
plus two alternatives as visible. Exclude editor vetoes and timing.

On 15,305 targets, counts alone gave 13,366 correct final words. Of
1,939 misses, 1,422 were still visible. With neural context 13,397
were correct. Of the 1,908 misses, 1,398 were visible, 91 were lower
in the five returned alternatives and 419 had no match in that list.
These are baseline runs. The older tables describe other builds.

For 882 cases with neural context, the literal was at least three
characters, unrecognised and unchanged. In 874 it differed from the
prompt. On test the numbers were 4,417 of 4,445. Counting those
spellings within each test profile, seven reached two uses after the
same word. All seven differed from the prompt on that occurrence.
Only one reached three uses overall, also a mistake. The corpus has
difficult small keyboards and very few unfamiliar targets. This
cannot set a useful name threshold by itself.

### What if taps could adapt to the person?

Test a single average offset per profile. [Sivek and Riley][spatial]
describe learning key offsets in Gboard. This trial uses DBoard's own
substitution cost and two running sums. It never moves the keys.

Use the same neural run. Group in file order by experiment, participant,
keyboard and condition. After scoring a word, simulate choosing the
target only if the result is wrong and the target is a known word in
the two visible alternatives. Require at least two letters, equal tap
and word lengths, and corresponding keys within one pitch per axis.
Skip incomplete alignments. Accumulate deviations from the intended
keys, subtracting the ranker's existing 0.16 row bias on Y. Divide each
sum by the number of accepted taps plus 50. Subtract the resulting
offset, limited to ±0.15 key units, from future tap offsets.

| Phone split | Baseline correct | With offset | Fixed | Spoiled |
| --- | ---: | ---: | ---: | ---: |
| dev_word | 13,397 | 13,457 | 112 | 52 |
| test_word | 37,523 | 37,764 | 347 | 106 |

On the 45,757 test targets, visibility rose from 42,741 to 42,929.
Wrong automatic changes rose from 460 to 464. Of 288 profiles, 66
improved and 21 regressed. Profiles are experimental groups, not
necessarily distinct people. This argues for testing display order
before allowing personalised offsets to change committed text.

In a separate run, freeze the native automatic change, keep it first
if present and use adjusted costs for the other suggestions. Learn
only from simulated selections on this new strip. Visible test targets
rose from 42,741 to 42,944, gaining 275 and losing 72. Of 288 profiles,
55 improved and 25 regressed. Sharing one offset across all profiles
gained only 83 on balance. With separate profiles and the half-feedback
rule, the gain was 178. The host compared two tap searches with the
same neural hints. The cost of a second search needs measuring.

### In-memory tap adjustment on 27 December

The shipping version keeps two sums and a count in the open language
worker. It updates them only after a confirmed pick from a fresh
word. Discard the whole example for a missing tap, distant key,
non-letter or word outside the built-in dictionary. Halve the sums
and count after 512 taps before adding a new observation. Use the
offset above only if at least one axis changes by 0.01 key units.

Precompute each letter substitution cost once for the trie search.
When a word is unknown, still decide any automatic fix using the
original taps. Keep that fix first and preserve the whole shortlist
when a previously confirmed spelling could override it. Known words
stay protected. Private fields and disabled learning skip adaptation.
Unloading or changing the dictionary discards all three numbers.

Use [phone_bench](../benchmarks.md#recorded-taps) with the pinned
neural pack. The paired runs agreed on every automatic fix. Measure
visibility of the target in the literal plus two alternatives.

| Split and feedback | Ordinary | Adjusted | Gained | Lost |
| --- | ---: | ---: | ---: | ---: |
| dev_word, all | 14,795 | 14,858 | 77 | 14 |
| dev_word, half | 14,795 | 14,858 | 73 | 10 |
| test_word, all | 42,741 | 42,943 | 279 | 77 |
| test_word, half | 42,741 | 42,923 | 247 | 65 |

On test with all feedback, 58 profiles gained and 26 lost visibility.
The rest tied. The median host search rose from 0.057 to 0.067 ms
and p95 from 0.414 to 0.664 ms. Alternate which lookup runs first.
These figures exclude neural inference, JNI and Android rendering.
Simulated users know the reference, accept a visible missed target
and never choose an incorrect word. Real behaviour may differ.

### Does the wider completion list crowd out spelling fixes?

Promoting completions into both slots without checking for spelling
fixes displaced 53 visible targets on dev_word in an early trial.
The shipped rule protects corrections, personal entries and, after
two letters, every non-prefix alternative. With --adapt --prefixes,
visibility and automatic fixes on all 15,305 dev_word and 45,757
test_word inputs stayed unchanged from --adapt. See the separate
[prefix replay](../benchmarks.md#completing-a-prefix) for earlier
keystrokes. Results on these complete inputs cannot establish that
the new choice will always be preferable while typing.

[data]: https://huggingface.co/datasets/futo-org/swipe.futo.org
[spatial]: https://arxiv.org/abs/2209.11311
[lib]: https://code.futo.org/keyboard/swipe-library/src/tag/v0.5.2
[futo]: https://huggingface.co/futo-org/futo-swipe
[phone]: https://zenodo.org/records/24225302
