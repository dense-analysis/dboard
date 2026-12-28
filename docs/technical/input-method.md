# Editor sessions

Each Typing instance belongs to one input session. Document keeps a
bounded mirror of text around the selection and an ordered list of
expected positions. A notification for a later position acknowledges
earlier changes. Other cursor changes invalidate suggestions and undo.
The password path never calls Editor.read. Literal fields disable tap
suggestions and learning. AndroidEditor checks the live InputConnection
for session ownership. API 31 and newer support a single surrounding
text call.

Tap characters are committed immediately. Candidate search is asynchronous.
A monotonically increasing request number rejects late suggestions. A
quick separator can leave a correction pending for at most 200 ms.
The editor checks nearby context before batch deletion and insertion.
For a word spanning the cursor it checks both parts in full and uses a
single deleteSurroundingText call. Undo and swipe alternatives require
matching context. Android does not provide atomic updates
conditional on matching text.
An editor that rewrites text can invalidate a pending result. Prefer
leaving its text intact over applying a delayed change at a new cursor.

Touch tracks the Shift finger by pointer ID while another finger types.
Once a second key joins, lifting Shift cannot trigger a tap or caps lock.
Cancellation, a page change or closing the keyboard clears the hold.
Typing treats held capitals as intentional, even at a sentence start.
Board captures the hold with each edit before queuing it. Releasing
Shift during swipe recognition leaves the word and its alternatives
in the case requested by the gesture.

The suggestion strip keeps only the latest set of labels. Each change
restarts a 65 ms timer. Repeated results leave the deadline alone.
Only display waits. Key presses, candidate searches and corrections
continue immediately. A label that no longer matches its slot cannot
be tapped or held while the next set is pending.

Empty and whitespace-only fields, selections and session changes clear
the strip immediately. Swipe alternatives and explicit removals also
bypass the timer. SuggestionUpdatesTest passed with a simulated clock.
On an Android 11 emulator, KeyboardViewTest checked the main-thread
timer, stale taps and holds, and clearing the strip on deletion.

Android clamps keyboard touches to the input method window. Board
extends the transparent window above the keys and anchors the input
frame at the bottom. The frame still defines the editor's insets and
the area where a new keyboard touch can start.

SuggestionDrag draws the bin and floating word inside that window.
The button keeps tracking the finger above the strip. The drag never
uses Android's clipboard or system drag and drop. Changing the held
suggestion, closing the keyboard or switching fields cancels the drag.
Only releasing over the bin removes the word. Accessibility services
have a separate named removal action.

InputOrder queues edits made after an unfinished gesture. A cold
model has up to 30 seconds to open, and a ready model gets eight
seconds. Once a tap is pending, each previous gesture uses only the
remaining portion of the tap's 350 ms budget. An expiry invalidates
the gesture before replaying later work. Cursor changes invalidate
both the ordered edits and the recogniser callback.

A microphone tap waits for an earlier swipe. During dictation the
keys remain active under the recording controls. A tap or swipe asks
for Stop once. InputOrder holds that edit and any following edits
until speech has finished writing to the same field. Cancel also
releases waiting input if its original destination still matches.
A swipe followed by a tap gets its 350 ms budget once speech has
finished. All swipes ahead of that tap still share one budget.
A cursor or session change discards the queue.

Each queued swipe checks readiness when it starts. A model deadline,
a failed recognition call or three consecutive empty results request
a fresh decoder on the next attempt. Yielding to a tap does not. After
an allocation failure the worker also rebuilds the dictionary. It
releases the old decoder before replacing its borrowed tries. If the
editor window no longer matches at commit time, discard that result and
read a fresh window so the next gesture can succeed.

Unit tests exercise asynchronous callbacks, correction reversal, invalid
connections, selection replacement, cursor movement, emoji, password
fields and incognito input. Verify lifecycle wiring with the emulator.

Board retains the latest reported selection while the editor remains
connected. This avoids resetting to the cursor at first focus after a
keyboard hide or settings change. When the [surrounding text][around]
has a known offset, check the absolute cursor too. This prevents a
late voice or swipe result from jumping to an identical passage even
before Android reports a selection change. Earlier systems and editors
returning an unknown offset rely on callbacks and nearby text.
If a repeated phrase fills the read window, an insertion can leave
both sides looking unchanged. When the app also hides the absolute
cursor, stop without retrying that ambiguous edit.

If text retrieval fails, suppress learning, suggestions and automatic
sentence case. Otherwise an inaccessible field looks like the start
of a sentence for every letter. [TYPE_NULL][type] requests virtual
key events. KeyCharacterMap supplies key combinations where possible.
Some older editors ignore multi-character events for unmapped text.

## Explicit recognition

DBoard ignores `nm` and `noMicrophoneKey`. Number, phone and date
keypads still skip both forms of recognition. Auto-complete and
no-suggestions fields keep their own candidate UI. Neither flag
disables dictation or swipe. The swipe decoder uses available preceding
words locally. Personal ranking and learning still require an eligible
field with readable context.

An ordinary text editor requesting no suggestions can still receive
each word as it arrives. Keep word spacing independent of suggestions
and learning so a tap, swipe or second recording can follow speech.
Auto-complete, filter and search inputs get one result on Stop so
partial queries cannot trigger repeated actions.

Both inputs can replace the initial selection. The session, document
version and reported cursor changes guard delayed results. When possible,
DBoard rechecks the surrounding text and up to 512 UTF-16 units of the
selection. A failed check discards the result and refreshes the window
for the next attempt. On older Android versions some address bars
return text on both sides but omit the selected string. For explicit
recognition, require matching surrounding text and the same reported
selection in that case. A hidden selection cannot be compared by value.
Password and key-only fields never read the editor. They and
other editors without readable context use direct
writes. DBoard cannot detect unreported changes in those fields.

Dictation uses [live edits](speech-inference.md) in ordinary text fields.
[Termux][terminal] accepts commitText even in TYPE_NULL mode and clears
its buffer on commit. Treat its terminal as write-only even when it
requests a normal text editor. Send one Unicode transcript. Replace
control characters and line separators with spaces in terminals and
single-line fields. Only fall back to virtual keys on explicit rejection
by a raw editor. DBoard never submits a command or a search on stop.

TypingTest covers swiping through a pending typo, undoing the implied
space, cancelled speech, a hidden address selection and edits ignored
by the app. See the [remote editor checks][remote]
for Android results in Termux, DuckDuckGo, the WebView test browser
and YouTube's offline search.

[remote]: ../testing.md#remote-speech-input-27-december-2026

[terminal]:
https://github.com/termux/termux-app/tree/master/terminal-view

[around]:
https://developer.android.com/reference/android/view/inputmethod/SurroundingText
[type]: https://developer.android.com/reference/android/text/InputType

## Switching keyboards

When Android stops the IME, InputMethodService.onDestroy can synchronously
call onFinishInputView and onFinishInput. Those paths cancel requests and
may use the clipboard and speech workers. Board detaches its preferences
observer first and keeps workers open for the framework callbacks. It
then cancels any remaining session even if Android skipped those callbacks,
removes delayed releases and closes each worker. Shutting down language
work first previously caused a RejectedExecutionException on switching.

## Navigation area

Board sets the input window's navigation background and divider to
the keyboard colour when creating or reconfiguring its view. It asks
Android for dark icons on light backgrounds and the reverse in Dark.
The IME never changes the editor app's window. Android 10 and later
allow disabling the automatic navigation contrast overlay. On Android
15 and later, a background clipped to the bottom navigation inset
also covers [edge-to-edge windows][edge] with a transparent bar.

An edge-to-edge IME can put its bottom row under the gesture handle.
After layout, subtract any gap below the keyboard in the input window
from the [bottom navigation inset][inset]. Reserve the remainder below
both the keys and the active panel. This keeps the model name and Stop
button above the bar, even when Android fits only part of the inset.
Changing panels keeps the same height. On earlier releases the IME
parent handles the gap. The settings activity draws its own background
behind the insets.
Check manufacturer overrides, rotation and gesture mode on a phone.

[edge]: https://developer.android.com/reference/android/view/Window
[inset]: https://developer.android.com/reference/android/view/WindowInsets.Type
