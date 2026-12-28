# Audio capture and voice activity

Board asks for RECORD_AUDIO only after a user taps the microphone
with a voice model installed. MicrophonePermission is a non-exported
permission activity. Granting permission can interrupt the input
session. Tap again to record. AndroidAudio.kt checks permission again
at the point of use. No recorder exists during ordinary typing.

Microphone uses [AudioRecord][record] with VOICE_RECOGNITION,
mono 16-bit PCM at 16 kHz and blocking reads on an audio-priority
thread. On Android 11 and later the request is privacy sensitive
to prevent concurrent capture. A separate worker calls stop so a
blocking read can exit. close also releases partially started input.
If the voice preset is unavailable at startup, try MIC with the same
permission and privacy settings. If both reject 16 kHz, repeat at 48
and 44.1 kHz. Both presets support the [privacy flag][privacy].
A security exception ends the attempt. A lost audio route after
speech starts finishes the captured segment once. Cancellation or
an interruption before speech delivers no text.

For higher rates, Capture.kt reads exactly 960 or 882 samples per
20 ms. A 48-tap windowed sinc filter keeps 48 samples across frames
and filters before conversion to 320 samples. The 48 kHz case uses
one phase. At 44.1 kHz the phase repeats every 160 output samples.
Close clears both buffers. Ordinary 16 kHz capture skips conversion.

CaptureTest exercises both rates with continuous 1,037 Hz and 12 kHz
signals, including the boundaries between frames. It checks startup
failures, stop, release and permission denial. VoiceTest feeds a
recording through a simulated disconnection. These tests do not
measure routing or playback interference on physical devices.

## Endpoints and partials

Each frame has 320 samples, or 20 ms. The native WebRTC VAD runs in
mode 2. Segments.kt waits for five speech frames and keeps about
300 ms of pre-roll. A 700 ms pause ends a segment. At most 240 ms
of trailing silence is normally retained. The session continues until
the configured silence interval, stop, cancellation or failure.
Automatic modes time out after 15 seconds without initial speech.

Continuous speech is split around a low-energy point from 8.5 to
12 seconds. A pause starting near the limit can straddle it. Hold up
to 35 extra frames to distinguish a pause from a hesitation. A split
in trailing silence previously allowed the silent count to exceed
the retained audio and caused a negative allocation. VoiceTest
reproduced the failure with 570 speech frames followed by a fading
pause. It checks the fix and all 1–34 frame hesitations at the limit.

Parakeet can start after 36 frames (720 ms including pre-roll) and
try again after 20 more frames (400 ms). If it returned no words,
try after 14 more frames (280 ms). At 240 ms of quiet it can also
try the trimmed audio that would be used if the pause continues.
Whisper waits for 135 frames between attempts. These are eligibility
times. Model loading, inference and editor calls add latency.

An onset check used 120 development clips and the Android sample.
It checked whether the first output began with the letters of the
first reference word, ignoring case, spaces and punctuation. At
36 frames Ultra matched on 92 of 121 clips and v3 on 58. At 33
frames the counts fell to 78 and 47. See the
[live replay](../benchmarks.md#live-replay) for the complete recording.

Only the newest audio in the open window is eligible. A busy worker
skips previews. A rejected provisional decode disables further
previews for this recording. Editors using a single final commit skip
preview inference.

When Stop arrives during model startup with no speech detected, the
keyboard can resume typing immediately. Any audio already recognised
as speech still gets its final pass, even if the model is loading.

Final segments are never intentionally dropped to catch up. More than
16 outstanding segments cancels the session with a visible error.
Once submitted, a window is immutable until the inference worker
clears it. The capture buffer is cleared on exit. Voice is never
written to a file. Memory release does not guarantee secure erasure
of copies inside Android, the JVM or native libraries.

See [speech inference](speech-inference.md) and [tests](../testing.md).
VoiceTest exercises silence, long segments, failure and cancellation.

[record]: https://developer.android.com/reference/android/media/AudioRecord

[privacy]:
  https://developer.android.com/reference/android/media/AudioRecord.Builder
