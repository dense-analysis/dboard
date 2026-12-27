# Swipe typing

Slide over the letters in a word and lift. The top result appears at
the cursor. Tap an alternative above the keys to replace that word or
press backspace to delete a character and see completions for the
remaining letters. Swipe the next word without pressing space. A
following comma or full stop attaches to the previous word.

Swipe typing is enabled by default under Typing. [Install the English
pack](model-management.md) once. Until then a swipe offers setup and
ordinary taps work normally. With the pack, recognition is powered by
FUTO Swipe technology. Recognition runs offline without the microphone.

The first gesture may show “Opening swipe model…” while the pack
is verified. If several gestures are outstanding, a following tap
gives them a shared 350 ms to resolve. Expired gestures are skipped
so typing can resume. The dictionary can still respond during loading.

Both English layouts use the FUTO Swipe Model with local dictionary
constraints and up to eight preceding words. Add unusual spellings to
the [personal dictionary](personalisation.md). Private fields skip
personal data. Pausing briefly at a turn can help with repeated letters.
Proper names outside the dictionaries may need to be typed.

On a close call the keyboard compares the turns in your swipe with
the route through each spelling. For example, “cat” and “cut” have the
same endpoints but turn in different directions. DBoard also checks
the start, lift, distance and words that usually come next. A word
you picked in this phrase before can outweigh a general prediction.
The original remains available as an alternative. These checks use
local data and the same model run.
See [how feedback works](../technical/typing-plan.md).

With learning enabled, erase the whole swiped word and try again
within eight seconds. A similar stroke can now insert a close
alternative. The original stays available in the strip. Backspace
one letter at a time or drag left from Backspace to delete a word.
Deleting a word this way keeps it in the dictionary. To hide it
permanently, use the [removal control](personalisation.md).

Swipe works on the letter keys in every field, even when the app
provides its own suggestions. The result replaces any selected text.
At the end of a search query you can tap, swipe and dictate successive
words. Even when the search app handles suggestions, DBoard supplies
the space after a word. You can still type operators such as `site:`
or edit the middle of a term. Email, URL and password fields add no
spaces.
Number, PIN, phone and date keypads omit swipe typing.

Without surrounding text, DBoard inserts the best match directly.
Enter spaces manually. Alternatives need ordinary text with readable
context. Password fields also hide the swipe trail. See
[sensitive input](../privacy.md#sensitive-input).

DBoard checks for sustained jitter once you lift your finger. It leaves
short paths and isolated corners alone. On very uneven traces it smooths
the interior points while keeping the first and last positions and the
original timing. This runs on the language worker and needs no setting
or extra model.

The trail tapers along the last 230 ms of movement. It follows your
finger, then retracts and fades over 150 ms when you lift. Turn off
system animations to remove the fade and retraction. Password fields
skip the trail entirely. Drawing uses a separate, fixed-size buffer so
the recogniser still sees the whole swipe, even after a pause.

Board.kt, Touch.kt, Trace in Gesture.kt, LanguageWorker.kt, Swipe.kt
and Typing.kt handle the path from touch to insertion. See [technical
details](../architecture.md) and [measurements][results].
GestureTest and TypingTest cover geometry, editing and delayed callbacks.
IntegrationTest exercised the Android engine with an imported pack on
API 30. A horizontal T-to-E gesture in the separate editor returned
“Tee” with “Tree”, “Tet” and “Yet” in the strip. This checks the
interaction. It does not measure recognition quality on a phone.

[results]: ../benchmarks.md

[Swipe alternatives in the test editor](../images/swipe.png)

## Recovery

After a recognition error or three consecutive empty results, the next
gesture requests a fresh decoder. The same applies after a full model
timeout. A 350 ms tap deadline leaves the model alone. If the editor window
has changed unexpectedly, DBoard discards the stale result and refreshes
the window. Swipe again to insert at the current cursor. Recovery needs
the native worker to return and an editor that accepts input.
