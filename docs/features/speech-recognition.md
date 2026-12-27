# Local dictation

[Install a model](model-management.md) in DBoard. In any text field,
place the cursor where you want words or select text to replace. Tap the
microphone at the upper right. Android may ask for permission. Return
to the field and tap the microphone again after granting access.

While the keyboard says Listening, speak normally. The bars show the
microphone level. In ordinary text fields the words appear at the cursor
and may change as you speak. Tap the square to finish. Use the cross or
Back to cancel the editable portion. In long recordings earlier words
can already be final. The receiving app can see drafts as you speak.
Moving the cursor or switching apps stops the recording.

When the panel says **Text will appear when you stop**, DBoard waits
and sends the whole result once. This includes search and address bars,
Termux, private fields, selected text and editors without readable
context. It avoids sending repeated partial commands or triggering app
searches on every revision. DBoard never presses Enter for you.

Try typing `how`, dictating `to make` and swiping `pizza` at the end
of a search. With a readable query and the Android Search action,
DBoard inserts the spaces even when the app disables suggestions.
For addresses and shell commands, enter spaces yourself.

Continue with a swipe, a prediction or a tap. In ordinary text DBoard
adds a space before the next word. A previous choice can be confirmed
by successful dictation. Speech guesses themselves do not teach words.

Number, PIN, phone and date keypads omit the microphone. Field hints
such as `nm` cannot hide it. Android permission, microphone privacy
controls, available memory and the receiving app still apply.

## Options

If the phone refuses the first recording format, DBoard tries other
microphone settings locally. If a microphone disconnects after speech
is detected, DBoard finishes the audio already captured. Tap the
microphone again to start a new recording.

Under Voice input, Automatic prefers Parakeet Ultra. The downloads
screen also offers Whisper small.en. Manual choices take priority.
Previously installed Parakeet v3 and Whisper tiny.en or base.en work.
If the preferred model cannot open, DBoard tries the remaining
installed voice models in Automatic order for this recording. Look
under the Stop button to see which model opened. The saved choice
does not change. There is no download or second microphone session.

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

## Live input checks

On the host, 97 TypingTest and 15 VoiceTest cases passed. A gated
audio stream required both Parakeet v3 and Ultra to deliver a provisional
result before capture finished. The final windows rejoined exactly once.
Whisper small.en also decoded the recorded sample. Both ONNX graph
checks, debug builds, APK audit and lint passed. Android 11 showed
an Ultra draft in a separate app before Stop and inserted the final
transcript once. A separate test opened the emulated microphone twice.
The editor tests simulate app edits, lost access and long recordings.
With the real Ultra decoder, Termux and DuckDuckGo's address bar each
received one final transcript. YouTube's offline search received a
test transcript with a controlled decoder. See the [editor checks][test].
The receiving app, version and field type can affect the result.
Physical microphones and online searches remain untested.

An injected startup failure tried one damaged model and one that
failed the memory check before Parakeet v3 processed both queued
windows. Capture ran once. Tests for denial and a failure after
startup confirmed that neither triggered a second engine.

[test]: ../testing.md#remote-speech-input-27-december-2026
