# Application architecture

DBoard has one Android application with a custom InputMethodService,
one settings activity and a non-exported microphone permission activity.
A separate fixture module installs a text editor for cross-process
testing. The keyboard does not depend on that module.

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
    Language --> Strip[Suggestion strip]
    IME --> Voice[Dictation]
    Audio[AudioRecord and WebRTC VAD] --> Voice
    Voice --> Engines[Parakeet or Whisper]
    Voice -->|One final commit| Session
    Settings --> App[DBoardApp]
    Settings -->|User confirms download| HTTPS[Fixed model URLs]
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
- Capture, speech inference and recorder stop use distinct workers.
  Recording starts while a model opens. Progress returns to the main
  thread. [Dictation](technical/speech-inference.md) has its own
  cancellation and destination checks.
- The [clipboard worker](technical/clipboard.md) validates and cleans
  text. A per-configuration generation rejects old operations. History
  uses a short synchronised section for expiry and deduplication.
- DBoardApp loads preferences on a serial queue. Listeners see immutable
  Options snapshots on the main thread. The personal vocabulary belongs
  to that thread. Only word list snapshots go to storage and inference.
- Model installation, verification and removal use a process-wide
  worker. Each pack has its own publication lock. Settings recreation
  reattaches to the same job. The bundled catalogue fixes the contents
  of each pack. Rechecking unrelated models need not reload the decoder.
  The [download worker](features/model-management.md) writes partial
  files in private storage without holding the model lock. Only
  verified packs enter the publication step. The keyboard never
  initiates a transfer.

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
