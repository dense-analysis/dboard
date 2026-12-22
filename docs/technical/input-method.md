# Editor sessions

Each Typing instance belongs to one input session. Document keeps a
bounded mirror of text around the selection and an ordered list of
expected positions. A notification for a later position acknowledges
earlier changes. Other cursor changes invalidate suggestions and undo.
The password path never calls Editor.read. Literal fields disable word
features. AndroidEditor uses the live InputConnection and checks session
ownership. API 31 and newer support a single surrounding text call.

Tap characters are committed immediately. Candidate search is asynchronous.
A monotonically increasing request number rejects late suggestions. A
quick separator can leave a correction pending for at most 200 ms.
The editor checks the suffix and nearby context before batch
deletion and insertion. Undo, swipe alternatives and dictation use the
same guards. Android does not provide atomic conditional updates.
An editor that rewrites text can invalidate a pending result. Prefer
leaving its text intact over applying a delayed change at a new cursor.

InputOrder queues edits made after an unfinished gesture. A cold
model has up to 30 seconds to open, and a ready model gets eight
seconds. Once a tap is pending, each previous gesture uses only the
remaining portion of the tap's 350 ms budget. An expiry invalidates
the gesture before replaying later work. Cursor changes invalidate
both the ordered edits and the recogniser callback.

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

If text retrieval fails, suppress learning, suggestions and automatic
sentence case. Otherwise an inaccessible field looks like the start
of a sentence for every letter. [TYPE_NULL][type] requests virtual
key events. KeyCharacterMap supplies key combinations where possible.
Some older editors ignore multi-character events for unmapped text.
Auto-complete fields use their own candidate UI. DBoard also respects
the AOSP nm and noMicrophoneKey hints and private learning exclusions.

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
also covers [edge-to-edge windows][edge] with a transparent bar. The
settings activity draws its own background behind the insets.
Check manufacturer overrides, rotation and gesture mode on a phone.

[edge]: https://developer.android.com/reference/android/view/Window
