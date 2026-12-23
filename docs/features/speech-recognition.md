# Local dictation

[Install a model](model-management.md) in DBoard. In any text field,
place the cursor where you want words or select text to replace. Tap the
microphone at the upper right. Android may ask for permission. Return
to the field and tap the microphone again after granting access.

While the keyboard says Listening, speak normally. Watch the volume
indicator and the draft. Tap the square to stop and insert the result.
Use the cross or Back to discard the session. Switching apps, moving
the cursor or closing the keyboard can also cancel dictation. Preview
text stays in the keyboard. The final result is sent to the original
editor once.

The receiving app can restrict what it accepts. Number, PIN, phone
and date keypads omit the microphone.

## Options

Under Voice input, Automatic prefers Parakeet Ultra. The downloads
screen also offers Whisper small.en. Manual choices take priority.
Previously installed Parakeet v3 and Whisper tiny.en or base.en work.
The model provides punctuation and capitalisation. Check the result
for missed words, punctuation and names. See
[benchmarks](../benchmarks.md) for CPU results.

Default automatic stop is four seconds of silence, or fifteen seconds
if no speech is detected. Choose Manual stop for extended pauses.
The default keep time is one minute. Longer retention uses more memory
between sessions. See [settings](../configuration.md) for every value.

## Privacy and limitations

The recorder runs only on request and does not save audio. Speech
needs RECORD_AUDIO and the selected local model. Password fields hide
the draft. Speaking a secret can reveal it to others nearby.
Editors that withhold surrounding text receive the transcript without
automatic spacing or sentence capitalisation. Denying permission
leaves ordinary typing available. Use Android's App info → Permissions
if repeated denial suppresses the prompt. No network fallback exists.

The [audio pipeline](../technical/audio-processing.md) splits long
speech into windows and updates a running draft. Pauses and quiet
sounds can still be mistaken for a boundary. A device unable to keep
up can stop the session. Try a smaller engine and shorter dictations.
Parakeet v3 processes each window independently to reduce errors at
cuts. Capitalisation and word boundaries can still change at a cut.
See [inference](../technical/speech-inference.md) and
[model recovery](model-management.md).

VoiceTest covers windowing, failure and cancellation. SpeechBenchmark
uses recorded English on a Linux host with the application decoders.
Live phone microphone quality, latency and interruptions still require
hardware testing. See [testing](../testing.md).
