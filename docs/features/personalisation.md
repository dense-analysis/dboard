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

## Learning a new spelling

Type a name and continue with another word, space or a successful
send action. After punctuation, wait for a word boundary. For example,
typing a domain must not add its first part to your dictionary.

- Two uses can teach a spelling if you deliberately capitalised it,
  chose the literal or corrected another word to it. The keyboard
  can remember your capitalisation across restarts.
- For plain typing it takes three uses across at least two preceding
  contexts and a vowel, including Y. Repeating the same short phrase
  in one editor counts once towards a new spelling.
- Automatic additions need at least three letters. Runs along a row
  of keys and triple letters are filtered. These checks can miss real
  names and admit repeated mistakes. Add unusual names by hand.

Until a new spelling qualifies, DBoard keeps evidence without offering
it as a learned successor. A saved name can be swiped or completed
after three letters. The personal dictionary protects exact matches.
A similar name cannot suppress an unrelated automatic correction.

## What swipes teach DBoard

DBoard remembers the words you choose and keep. The keyboard's own
swipe winners and automatic corrections earn no points. You can undo
a prediction immediately without teaching it. Undoing an automatic
correction protects the original spelling for the current process.

An accepted completion or next word helps later swipes in the same
phrase. DBoard checks up to three preceding words, so “coffee in the”
and “stars in the” can have different favourites. A single pick can
break a close tie when the finger movement also favours that word.
After repeated picks a name can overcome a low language score. The
name still has to fit the motion and appear in the decoder results.
Shorter matches can help the strip without changing the insertion.

The next word, a space or a successful send confirms your pick.
Closing the keyboard can also confirm a known suggestion if DBoard
can still verify it in the original field. Moving the cursor, undoing
or switching to a different editor first discards the pending pick.

For example, change “my cat” to “my car” by tapping an alternative or
by editing the word. Continue typing to confirm. A future ambiguous
swipe after “my” can favour “car”. A clear stroke for “cat” can
still win. The same memory helps when typing “ca” or predicting
what comes after “my”. Picking the original result can reverse a
learned correction. See the [design notes][design].

If you erase the entire swipe and try again at the same position,
the keyboard briefly favours other plausible results. Only a choice
or edit you confirm teaches a lasting preference. Swiping in another
place starts fresh. DBoard never saves the path.

[design]: ../technical/typing-plan.md

## Learning from taps

When you keep a suggested correction, DBoard can also learn whether
you tend to tap off-centre. It uses an average for the open dictionary
to order suggestions. Keys stay in place and the automatic fix stays
the same. Only replacements of the same length with nearby letters
count. Picks after a swipe or a cursor move do not affect the average.

Editing the dictionary, disabling learning or unloading the dictionary
resets the average. Neither tap locations nor the average go to disk.

## Learning from swipe height

If you often start and end swipes a little high or low, DBoard can
adjust where it reads the next stroke. Only an alternative you pick
and keep can teach it. A single correction, an automatic choice, an
undone pick or a retry does not move the next swipe.

The keys and trail stay under your finger. Only recognition changes,
by at most 16% of a row. DBoard keeps three numbers in memory and
never saves the path. The same actions that reset tap adjustments
also clear the swipe adjustment.

## Storage

The model keeps eight successors for each of 1,024 recent contexts.
When a row reaches 32 points its counts are halved on the next use.
This lets new habits overtake old ones. It keeps evidence for up to
256 unfamiliar spellings.

Contexts, rejected words, first observations and hidden words use
salted 64-bit identifiers derived from SHA-256. A dictionary can
help someone guess the original words. Confirmed successors also
store their spelling for display. The binary records are
Base64 encoded in private preferences. This encoding provides no secrecy.
The model does not store sentences, app names or timestamps.

Ordinary changes are batched for up to three seconds. Leaving the
editor or changing the dictionary requests a write immediately.
Killing the process before a write completes can lose recent changes.
See [privacy](../privacy.md) and [tests](../technical/typing-evidence.md).
