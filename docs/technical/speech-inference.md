# Speech inference

The capture worker and one serial ScheduledThreadPoolExecutor run in
parallel. Dictation.kt owns the recording identity on the UI thread.
Every queued UI callback tests that identity. Model preparation is
queued before any audio can be decoded. Cancellation clears the identity
synchronously and requests native cancellation off the UI thread. A
new recording cannot use a model while an earlier decode still owns it.

## Parakeet

Parakeet.kt opens the exact [published export files][models] with
ONNX Runtime CPU sessions. There is one preprocessor thread, three
encoder threads and one decoder thread, with inter-op parallelism
limited to one and spinning disabled. Memory pattern and CPU arena
allocation are disabled to curb retention between segments. Session
logging is fatal-only. Telemetry is disabled.

The NeMo preprocessor consumes a 16 kHz floating point waveform and
length. The INT8 encoder provides 1,024 channels at each output step.
A joint session uses one frame, the prior token and two 2 × 1 × 640
state tensors. Direct buffers and named, preallocated outputs keep
the recurrent step small. The first 8,193 logits select a token or
blank. Five more select a duration. Non-blank tokens advance recurrent
state. Blank or ten consecutive emissions force at least one frame
of progress. Only final windows publish state, including any duration
beyond the end. SentencePiece word markers become spaces. The exact
vocabulary, order, output dimensions and spelling of the graph names
are part of the model contract.

## Whisper

Decoder.kt owns a handle to whisper.cpp through audio_jni.cpp. The CPU
path uses three threads, greedy decoding, English and no timestamps.
Internal context is disabled. The last 256 characters of final text
can prompt the next window. Native code checks an atomic cancellation
flag and suppresses progress and text diagnostics. Text uses UTF-8
byte arrays across JNI. No user-supplied library is loaded.

## From sound to the editor

A preview uses a copy of the recurrent state. A pause resets all
engines. Since 0.1.1, a continuous cut also resets Parakeet v3.
Carrying state failed on several disjoint windows in the [cut trials][cuts].
Ultra and Whisper retain context over these cuts.

Parakeet can reuse a completed preview at a pause or Stop when the
final samples are identical. Within a window, capture only appends
samples. Compare lengths and discard the cached result at every
boundary. Never reuse across a continuous cut where the decoder may
need to advance its state. If Stop has newer audio, interrupt the
obsolete Parakeet preview. Separate ONNX run options let final
inference continue. Only cancellation can interrupt both.

The worker delivers one window at a time, with a leading space
when needed. A partial can change the current window. A final closes
it immediately. The completion callback carries no transcript. It
only follows the last window, including any still queued at Stop.

A low-energy cut can land earlier than the last preview. If the
confirmed words match its beginning, the remaining words can stay
visible. Compare the words in order, allowing case and punctuation
changes. The next result revises those remaining words. This does
not send the same audio into two final windows.

### Live editing

SpeechInput tracks the text actually sent for the open window.
Document checks the session, cursor, selection and previous text
before editing. Find the longest shared prefix ending at a character
cluster boundary. For example, when "Good" grows to "Good morning",
send only " morning" with Android's [commitText][connection]. If
"Good mourning" becomes "Good morning", replace "urning" with "rning".
On Android 14 or later, use [replaceText][connection] when the
pre-edit read supplies an absolute cursor offset. Otherwise delete
and insert relative to the cursor in one batch. Both paths work in
editors that ignore composing spans.

A second read checks what arrived. If the editor still reports the
original text, read it once more before deciding it ignored the edit.
When a revision shortens the text, retain any newly visible context.
A partial can occupy up to 480 UTF-16 units including spacing. This
reserves 32 units of the 512-unit lookback for a pending spelling fix.
Longer results wait for a final window and are never truncated. A
correction to a typed word can only accompany the first confirmed
boundary.

Use normal word spacing on both sides of an insertion, including
when the selection itself contains the spaces. If a letter or digit
follows the cursor, keep one separating space at the end of the
live window. Leave the cursor before that space on completion.
This also applies to a single finished write between existing words.
Check the insertion before moving and verify the move before releasing
queued keys or swipes. If the app ignores the move, discard waiting
edits to avoid typing into the next word.

Cancel restores the current window's original text and any complete
selection it replaced. It checks the same destination first. A
confirmed phrase stays in the editor. A recognition error also leaves
unconfirmed words in place without using them for learning. Leaving
the field or moving the cursor invalidates the recording and leaves
the visible words alone.
Android cannot make a write conditional on an earlier read. An app
can still change text between those calls.

### One final write

Private fields, search queries, addresses, auto-complete and key-only
editors, Termux and fields without readable context skip previews.
This also applies when the full original selection cannot be read.
Only these sessions need to collect finished windows before insertion.
Turning off suggestions alone still allows live speech and word
spacing. Suggestions and learning stay disabled.

A remote connection can accept a call and ignore the edit. If the
original destination is unchanged, switch to the single-write path
and turn off previews for the rest of the recording. At completion
replace any previous live text only if it still matches. A changed
destination stops dictation. Check the final write too if the editor
previously ignored an edit. A repeated phrase can look like an ignored
edit if the app only reports a short, identical suffix and no cursor
offset. Stop in this case to avoid inserting the words twice.
See [editor sessions](input-method.md).

[connection]:
https://developer.android.com/reference/android/view/inputmethod/InputConnection

## Model lifespan

Before processing any window, try the preferred model, then other
installed speech packs. Discard a failed handle before trying another.
Capture continues during startup. Decide whether to reset at a cut on
the inference thread once the actual pack is known. Never switch
mid-transcript or retry a permission denial. The memory check may
select a smaller installed pack. An actual allocation failure ends
the recording.

A completed model can remain warm for the [chosen interval][prefs].
Cancellation, memory pressure, settings changes and teardown can free
it earlier. Recording waits for neither network nor another app.
See [capture](audio-processing.md) and [measurements](../benchmarks.md).

[models]: ../features/model-management.md
[prefs]: ../configuration.md
[cuts]: ../benchmarks.md#segment-boundaries

A load failure can coincide with a microphone error. A per-recording
atomic flag selects a single error, suppresses queued edits and
prevents further writes from the failed recording. On cancellation
during model loading, serial disposal closes a decoder that finishes
opening late. VoiceTest covers a blocking audio read, simultaneous
failure paths and cancellation during load and decoding.
