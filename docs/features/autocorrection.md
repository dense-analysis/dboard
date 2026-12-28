# Autocorrection

The C++ language engine ranks alternative spellings while you type.
A candidate and an automatic replacement are separate decisions.
For example, “cant” is a word. “can't” can be suggested while “cant”
is left intact. “teh” can become “the”.

The search in src/main/cpp/language.cpp traverses a dictionary trie
with one row of edit costs per depth. Swapped neighbours and duplicate
presses cost less than unrelated letters. Key centres and the position
inside the tapped key affect substitution costs. The ranker combines
these costs with word frequencies and preceding words. It also checks
plausible splits such as “thankyou” and dictionary spelling shortcuts
such as “wierd”. The original spelling is protected for known entries,
mixed case and explicitly typed apostrophes. The pronoun “I” has a
capitalisation rule.

An exact [personal spelling](personalisation.md) is protected.
After three letters the keyboard can also complete a saved name.
The engine chooses any automatic fix before adding these completions
and keeps that fix visible. A fuzzy match to a name can otherwise
displace a useful spelling correction.

With learning on, selecting the same alternative spelling twice for a
typo in the same phrase can change which fix goes in the centre and
gets applied. The offered word must still be available. This only
redirects an existing fix. It cannot make a known word or a protected
spelling eligible for automatic replacement.

The alpha compares the squared distances to the pressed and proposed
keys and weights vertical misses more heavily. A two-letter unknown
word can be changed only for a close, common two-letter candidate
with a clear lead. The recorded-tap tables describe earlier tuning
runs. Final thresholds still need independent validation.

An ambiguous alternative can be offered without replacing the original.
The thresholds are conservative on short words. There is no guarantee
that a missing letter has a unique interpretation. See the synthetic
[tests](../benchmarks.md) and [dictionary limits](dictionaries.md).

## Editing

Tap a suggestion to accept it. Space and common punctuation can apply
a ready, high-confidence correction. Backspace immediately afterwards
restores the typed text and remembers that rejection in this process.

Swiping the next word can also provide the space. For “teh” followed
by a swipe for “cat”, DBoard can predict after “the” and write “the
cat” in one edit. A failed gesture leaves the typo alone. Backspace
through the swipe and once more to undo the correction. In live
dictation the first spoken words appear beside the typo. DBoard
applies a ready correction when it confirms the first phrase.
Cancelling before that point leaves the typo as typed.

Place the cursor on a word to see alternatives. Choosing one replaces
the whole word, including letters after the cursor. Hold a suggestion
and drag it to the bin to [remove it](personalisation.md).
Turn off Auto-correction in Typing to require explicit acceptance.
Private mode avoids personal data. Passwords, URL, email and
no-suggestions fields skip the ranker.
See Typing.kt and TypingTest.kt for editor behaviour.

On Android 11 the test editor received “Teh”, then “The ” on space.
Backspace restored the original spelling. The centre suggestion in
the [screen capture](../images/correction.png) is the correction.

A quick space or punctuation tap can arrive before ranking finishes.
The separator is inserted immediately. If the pending result arrives
within 200 ms, the keyboard can still correct that exact token and
separator. It gives up after an intervening edit, cursor movement,
focus change or expiry. Backspace also undoes a late correction.
TypingTest reproduces the original missed correction and verifies
these conditions with a controllable clock.

The next letter drops the previous token's pending correction. Even
if the old answer arrives last, the current suggestions remain
selectable. A recognised spelling normally appears in the centre.
With a proposed replacement, the original stays on the left.

With Next-word suggestions enabled, the installed English swipe
model can help rank a partly typed word. It supplies likely
spellings once per context. DBoard still requires a plausible match
to the keys before suggesting a correction. Native tests check
context-dependent order, filtering, duplicate and known words.
See [predictions](predictions.md) and [recorded taps][taps].

[taps]: ../benchmarks.md#recorded-taps
