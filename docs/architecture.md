# Application architecture

DBoard has one Android application with a custom InputMethodService,
a settings activity, a private microphone permission activity and a
private download service. A separate fixture module installs a text
editor for cross-process testing. The keyboard can run independently.

```mermaid
flowchart TD
    Editor[Android editor] <-->|InputConnection| Session[Document and Typing]
    Touch[Keyboard and touch events] --> IME[Board]
    IME --> Order[InputOrder]
    Order --> Session
    Session --> Language[LanguageWorker]
    Language --> Trie[Native dictionaries and context counts]
    Language --> Swipe[Optional neural decoder]
    Swipe --> Trie
    Session <--> Preferences[Local word preferences]
    Session --> Strip[Suggestion strip]
    IME --> Voice[Dictation]
    Audio[AudioRecord and WebRTC VAD] --> Voice
    Voice --> Engines[Parakeet or Whisper]
    Voice -->|Current and final windows| Session
    Settings --> App[DBoardApp]
    Settings -->|Download or Resume| Transfer[DownloadService]
    Transfer -->|Foreground| Job[ModelJobs]
    Job --> HTTPS[Fixed model URLs]
    Job -->|Progress| Transfer
    HTTPS --> Models
    App --> Models[Private model store]
    Models --> Swipe
    Models --> Engines
    App --> IME
    IME --> Clip[SystemClipboard]
    Clip <--> Android[Android clipboard]
    Clip --> Rules[Links and TrackingRules]
```

## Threading

The main thread owns the active field, ordering of edits, selection
callbacks, preferences snapshot and views. Taps commit immediately
through the current InputConnection. Editor methods are synchronous
and can be affected by a slow editing app. Ordinary taps require no
filesystem access or model inference. The strip updates separately.

- A serial language worker owns the native dictionary, predictions
  and swipe calls. A second worker opens the optional decoder so
  ordinary suggestions can start before the weights are ready.
  The callback for a waiting gesture runs on the serial worker
  only once loading finishes. It checks session and model identity
  before using the dictionary, even if the engine has been replaced.
  A confirmed preference can add one temporary trie to the same
  decoder call. The worker returns scored candidates to Typing.
  A separate spelling lookup can finish learning a typed word after
  the next suggestion request has started. See the
  [ranking and feedback rules](technical/typing-plan.md).
- Capture, speech inference and recorder stop use distinct workers.
  Recording starts while a model opens. [Dictation][voice] sends
  each new result to the main thread. The current editor owns the
  words already entered. SpeechInput revises the open window and
  InputOrder queues manual edits behind the last spoken words.
- The [clipboard worker](technical/clipboard.md) validates and cleans
  text. A per-configuration generation rejects old operations. History
  uses a short synchronised section for expiry and deduplication.
- DBoardApp loads preferences on a serial queue. Listeners see immutable
  Options snapshots on the main thread. Personal words and contextual
  counts belong to that thread. The native worker receives a list of
  saved words. It also averages tap offsets for confirmed corrections
  in memory. Kotlin ranks learned words. The preferences queue
  serialises immutable snapshots
  of [local learning](features/personalisation.md).
- Model installation, verification and removal use a process-wide
  worker. Each pack has its own publication lock. Settings recreation
  reattaches to the same job. The bundled catalogue fixes the contents
  of each pack. Rechecking unrelated models need not reload the decoder.
  The [download worker](features/model-management.md) writes partial
  files in private storage without holding the model lock. Only
  verified packs enter the publication step. The keyboard never
  initiates a transfer.

[voice]: technical/speech-inference.md

## Offline model copies

The settings activity requests a local document for one save or
restore operation. The app worker streams a version tag, a pack name
and the catalogue hashes and bytes in order. Every length and private
destination comes from the built-in catalogue. No paths from the
document are used. Restore uses a separate temporary directory and
checks the entire pack before the usual atomic rename. A startup
after an interruption discards the unfinished restore and retains
resumable downloads. The user can select the same file again.

## Background downloads

The shared model store knows how to process a byte stream. The
HTTP source, notification service and their manifest declarations
are in `src/downloads`. The [offline build][local] supplies no
download provider. Settings then offers local files and ModelJobs
rejects transfer requests. Every build uses the same private storage,
catalogue, verification and editor code.

[local]: building.md#apk-without-internet-permission

Settings reserves one ModelJobs transfer after an explicit tap.
Only the non-exported DownloadService can release that transfer to
its worker after Android accepts a foreground dataSync notification.
The service receives a transfer identifier. Model choice and network
locations stay in process. An immutable Pause action is bound to the
current job. The main thread limits notification updates to twice per
second. Tapping the notification opens Local models.

The service stops when the job ends. Local verification and deletion
do not start it. If Android interrupts a transfer, DBoard keeps the
partial files and waits for the user to resume. The service requests
no restart. On Android 15, a [foreground time limit][t] can also
end a data transfer. The timeout handler requests a pause and stops
the service immediately.

[t]: https://developer.android.com/develop/background-work/services/fgs/timeout

## Boundaries and lifetime

[Editor sessions](technical/input-method.md) end on focus changes and
when the keyboard disappears. The selected IME can still receive a
clipboard callback while bound. No service is started to keep it alive.
Large engines load only when relevant. Language resources can be
released after two minutes without a session. The [speech retention
setting](configuration.md#voice-input) is independent.

See [native build](building.md),
[swipe recognition](features/swipe-typing.md),
[audio capture](technical/audio-processing.md),
[privacy](privacy.md) and the [upstream comparison](research.md).
