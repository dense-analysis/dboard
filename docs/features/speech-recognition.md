# Local dictation

[Install a model](model-management.md) in DBoard. In any text field,
place the cursor where you want words or select text to replace. Tap the
microphone at the upper right. Android may ask for permission. Return
to the field and tap the microphone again after granting access.

## Speak and type

When the suggestion row says **Listening**, speak normally. The bars
show the microphone level. Recording can start while the model loads.
In a note or message, words go straight into the app at the cursor.
Parakeet can revise the end of a phrase as it hears more. The app sees
each change, even if you cancel later. If a note editor turns off
spelling suggestions, you can still dictate live. DBoard separates
the words when you switch between speaking, tapping and swiping.

- Tap the square to stop. DBoard finishes any audio still being
  recognised. The words already in the field stay in place.
- You can also tap a key or swipe a word. This stops recording and
  puts your edit after the last spoken words. You may see **Finishing**
  briefly while the model catches up.
- Tap the cross or press Back to cancel the current phrase. Pauses and
  long stretches of speech can already have finished earlier phrases.
  Cancel leaves those words in place. If you replaced a short selection,
  cancelling the first phrase can restore the text and selection.
  You can still cancel during **Finishing**. Keys you pressed while
  waiting go into the same field if its text and cursor still match.
- Moving the cursor, leaving the field or hiding the keyboard stops
  dictation. DBoard leaves the visible text alone and drops waiting
  keys and swipes. Start a new recording to continue at the new position.

If recognition fails, any words already in the app stay there.
Check the end of the phrase before continuing. The model may have
missed a word or stopped before it could correct one.

## When text arrives on Stop

**Text on stop** means DBoard waits and sends one finished result.
This includes search and address bars, auto-complete fields, Termux,
private fields and editors without readable context. It avoids sending
partial commands or triggering a search on every revision. DBoard never
presses Enter for you.

DBoard also waits if it cannot read an entire selection or the app
ignores an edit. If the app changes the text or cursor, DBoard stops
instead of trying to fix a different passage. Check the field before
you try again.

Try typing `how`, dictating `to make` and swiping `pizza` at the end
of a search. With a readable query and the Android Search action,
DBoard inserts the spaces even when the app disables suggestions.
For addresses and shell commands, enter spaces yourself.

Continue with a swipe, a prediction or a tap. In ordinary text DBoard
adds a space before the next word. When dictating between words,
the cursor stays just after your last spoken word, including in
private text fields that wait for Stop. You can type punctuation or
keep writing without joining the next word. A previous
choice can be confirmed by successful dictation. Speech guesses
themselves do not teach words.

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
under **Listening** to see which model opened. The saved choice
does not change. There is no download or second microphone session.

The model provides punctuation and capitalisation. Check the result
for missed words, punctuation and names. For live updates, use
Parakeet. Whisper small.en needs more time and can finish a short
recording without showing any words until Stop. See the
[live replay](../benchmarks.md#live-replay) for CPU results.

Default automatic stop is four seconds of silence, or fifteen seconds
if no speech is detected. Choose Manual stop for extended pauses.
The default keep time is one minute. Longer retention uses more memory
between sessions. See [settings](../configuration.md) for every value.

## Privacy and limitations

The recorder runs only on request and does not save audio. Speech
needs RECORD_AUDIO and the selected local model. Password fields get
only the final result. Speaking a secret can reveal it to others nearby.
Editors that withhold surrounding text receive the transcript without
automatic spacing or sentence capitalisation. Denying permission
leaves ordinary typing available. Use Android's App info → Permissions
if repeated denial suppresses the prompt. No network fallback exists.

The [audio pipeline](../technical/audio-processing.md) splits long
speech into windows and revises the latest one. Pauses and quiet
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

The [editor and recorder tests][live] check that words arrive while
capture is open. They also check corrections, cancellation, quiet cuts,
cursor changes and handing control back to typing. The
[replay test][replay] compares finished text with previews on and off.
Both Parakeet models produced distinct partial results on the recorded
English sample. The Android recorder check uses an emulator with
host microphone input disabled.

The [earlier app checks][test] include Termux, DuckDuckGo and YouTube
search. These apps use a single finished result. Behaviour can depend
on the app version and the field type. Test physical microphones,
timing and search behaviour on your own device.

[live]: ../testing.md#live-dictation-28-december-2026
[replay]: ../benchmarks.md#live-replay
[test]: ../testing.md#remote-speech-input-27-december-2026
