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
permission and privacy settings. A recorder failure ends that attempt
with a generic message.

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

Only the current window can be previewed. Parakeet first tries after
41 frames (820 ms of buffered audio), then backs off as the window
grows. Whisper waits for 135 additional frames. These are eligibility
times. Loading and inference add latency. A busy worker skips previews.
A rejected provisional decode disables further previews for this
recording. Editors using a single final commit skip preview inference.
Final segments are never intentionally dropped to catch up. More than
16 outstanding segments cancels the session with a visible error.
Once submitted, a window is immutable until the inference worker
clears it. The capture buffer is cleared on exit. Voice is never
written to a file. Memory release does not guarantee secure erasure
of copies inside Android, the JVM or native libraries.

See [speech inference](speech-inference.md) and [tests](../testing.md).
VoiceTest exercises silence, long segments, failure and cancellation.

[record]: https://developer.android.com/reference/android/media/AudioRecord
