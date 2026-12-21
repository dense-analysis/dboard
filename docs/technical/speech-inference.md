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
survives a decoder reset. The keyboard retains the final transcript
in memory and displays a recent tail plus provisional text. Stop drains
final windows. The UI commits once through Typing.dictation after
checking session, cursor revision and surrounding text. Movement,
selection, app switch and cancellation invalidate the destination.
A non-cooperating editor can still change text between checking and
committing. Android does not offer a conditional atomic commit.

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
