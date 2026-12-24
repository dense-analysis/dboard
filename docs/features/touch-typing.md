# Tap typing

Tap a letter to type it. Tap Shift to change the next letter's case.
For several capitals, keep one finger on Shift and type with another.
You can type across spaces or swipe a whole word. Lift Shift to resume
normal capitalisation. If you lift Shift first, the letter already under
your other finger still comes out in capitals.

To lock capitals, double-tap Shift within 360 ms or hold Shift on its
own and release. A second stroke under the arrow shows caps lock.
Tap Shift once to unlock it.

Hold a key and slide to an accent or symbol, then release. Hints show
the default alternative. Tap the comma to type it or hold it to open
[emoji](emoji.md).

Hold the full stop, slide a little to the right and release to type
`?`. Do the same on `£` to type `$`. Both menus have two rows. Slide up
to reach the top row. Releasing without sliding types a comma on the
letter page, `>` on the symbol pages or `€` on the pound key.
The decimal keypad still offers only a comma on the full stop.

Hold backspace to repeat deletion. It starts after 385 ms and speeds
up after twelve deletions.

Two quick spaces after a letter or number insert a full stop and space.
Backspace can reverse a correction or a double-space stop.
It removes one character at a time from swiped words.
After accepting a suggestion you can type punctuation such as `?!`.
The next letter starts a new word with a space and sentence case.
The keyboard commits ordinary taps without waiting for language work.
If letter taps overlap, the older tap is resolved first. Vertical and
horizontal key offsets feed the spelling ranker. See [autocorrection]
and [editing gestures](gestures.md).

The main files are Touch.kt, KeyGrid.kt, Ribbon.kt and Typing.kt.
TypingTest and the native language tests cover editing and ranking.
The [Android 11 checks](../testing.md#holding-shift) covered held Shift
and caps lock in a separate editor.

[autocorrection]: autocorrection.md
