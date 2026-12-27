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

## Text and model lifespan

Preview text does not advance saved state. A pause resets all engines.
Since 0.1.1, a continuous cut also resets Parakeet v3. The same model
state failed on several disjoint windows in the [cut trials][cuts].
Ultra and Whisper still carry context over these cuts. The transcript
survives a decoder reset. Stop drains all final windows.

SpeechInput receives the current window and its leading space, if any.
A final window advances the confirmed prefix. Revisions replace the
unfinished window via Android's [composing span][compose]. Before an
edit, verify the session, cursor, text around it and the exact previous
draft. Restore the verified composing region if its mark was lost.
Limit previews to 480 UTF-16 units. At a final window boundary with
at least 256 units, commit that prefix and advance a transcript offset.
Stop commits only the remainder. Back discards the current span when
it still matches. Previously committed prefixes are preserved.

An unsupported first composition falls back to one final write. A
remote connection can acknowledge a draft that its view ignores.
If a read still matches the entire original window after dispatch,
keep the old cursor and switch to one final write. TypingTest covers
ignored first drafts, later revisions and changes during fallback.
If the editor refuses to revise a later preview, stop sending partial
results.
On completion, finish the previous span and verify the entire suffix
again before replacing it. Abort if the editor moved or changed the
draft. A pending spelling fix can extend the first confirmed commit
over a verified typed word. It never extends a provisional span.

Search bars, URLs, private and key-only fields, Termux, selections
and missing context use one final write from the outset. No draft appears
on the keyboard. Movement, app switch and cancellation invalidate the
destination. A receiving app can change the text between checking and
committing. Android does not offer a conditional atomic commit.

[compose]:
https://developer.android.com/reference/android/view/inputmethod/InputConnection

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
atomic flag selects a single error, suppresses waiting drafts and
prevents a successful commit from the same recording. On cancellation
during model loading, serial disposal closes a decoder that finishes
opening late. VoiceTest covers a blocking audio read, simultaneous
failure paths and cancellation during load and decoding.
