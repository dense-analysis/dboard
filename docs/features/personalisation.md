# Learning from typing

**Learn from typing** starts on under Typing. DBoard respects an existing
saved choice. Switch it off to stop learning names and using or updating
word counts. This clears pending name evidence. Saved dictionary words
remain available. Private fields skip personal data.

## Saving and removing words

Hold a suggestion until **Remove suggestion** appears. Drag the word
to the bin. Release over the highlighted bin to forget it immediately
or anywhere else to cancel. The text in the editor stays as it was.
Use **Personal dictionary → Add word** to save a spelling manually.

Removing a word hides it from suggestions, swipe results and automatic
replacements in ordinary fields. You can still type it yourself.

Removal deletes the spelling, pending evidence and related context rows.
A local identifier keeps built-in words hidden. Add a word manually in
Personal dictionary to allow it again. **Clear words and learning**
deletes all saved entries, counts, evidence and hidden identifiers.

The personal dictionary holds 2,048 English spellings of 1–32 characters.
Use ASCII letters with optional internal apostrophes and hyphens. Case
is preserved. Straight and curly apostrophes match. Swipe hyphenated
names without moving to punctuation. Exact matches inhibit correction.
The dictionary page requests Android's secure window mode to exclude
the list from ordinary screenshots and recent-app thumbnails.

## Local ranking

Three observations of an unfamiliar spelling can add it across restarts.
Undoing a correction protects the original for the current process.
A space confirms a typed word, including the automatic space before
a swipe. After punctuation, DBoard waits for whitespace. Another letter
discards the pending observation so a domain prefix cannot teach a name.

DBoard counts successors after one or two words and at sentence starts.
It checks the longer match first, then fills gaps from the shorter one.
An ordinary use adds one point, a choice adds two and a correction adds
five. A correction also reduces the rejected word's score. Two points
qualify a match for predictions and completions. A swipe can only promote
one of the decoder's first three visible results.

### What swipes teach DBoard

In ordinary text with readable context and learning on, DBoard counts
a swiped word as soon as it inserts it. That includes wrong guesses.
Tap the intended alternative to count a correction. For example, if
you change “my cat” to “my car”, DBoard can favour “car” next time
you swipe after “my”. If “car” is fourth, you can still pick it, but
the preference can only move it up on a later swipe where it ranks
among the first three.

DBoard learns word choices. It does not save your paths or retrain the
gesture model. More typing can help with familiar phrases. It can also
reinforce a common guess in an unrelated sentence, especially at the
start. If a name never appears, try adding it to Personal dictionary.
See the [swipe review](../research.md#swipe-accuracy-and-learning).

### Storage

The model keeps eight successors for each of 1,024 recent contexts.
Scores stop at 255. It keeps evidence for up to 256 unfamiliar spellings.
Contexts, first observations and hidden words use salted 64-bit identifiers
derived from SHA-256. These can be guessed from a dictionary. Confirmed
successors also store their spelling for display. The binary records are
Base64 encoded in private preferences. This encoding provides no secrecy.
The model does not store sentences, app names or timestamps.

Ordinary changes are batched for up to three seconds. Explicit dictionary
changes request a write immediately. Killing the process before a write
completes can lose recent changes. See [privacy](../privacy.md) and
the [verification notes](../testing.md#swipe-recovery-and-local-learning).
