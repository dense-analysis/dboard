# Clipboard architecture

SystemClipboard registers a ClipboardManager listener while DBoard is
bound and a clipboard feature is on. A worker checks the selected IME,
then validates a single text/plain item without HTML, URI, intent,
style spans or a sensitivity marker. A generation number invalidates
outdated work. Disabled automatic features skip access entirely.
Explicit panel access is independent. Clip limits are 131,072 UTF-16
units for cleaning and 32,768 for memory history.

Links.kt uses URI for validation and slices raw query fields. Bare
sharing links use a temporary HTTPS prefix only during parsing.
Service rules match the raw path. Protected routes are also checked
after decoding, so encoding a letter cannot disable the exception.
The parser checks
punctuation and rejects unstable rewrites. TrackingRules.kt contains
only local predicates. ClipboardCore retains only the resulting text
when history is enabled. Re-entry on the same worker is ignored. Later
callbacks are idempotent. A second read checks timestamp, eligibility
and text immediately before publishing a copy of the description and
extras with a new item. Android owns the final timestamp and attribution.
No public API offers atomic compare-and-set across processes.

[Android's clipboard API][api] restricts access to the default IME
or an app with focus on recent systems. The OS can stop the service
when the keyboard is hidden. Apps can mark clips sensitive. The system
can show [clipboard feedback][feedback] even without any app toast.
Background delivery and OEM restrictions require on-device verification.
Clipboard handling uses no foreground service or accessibility privilege.

[api]: https://developer.android.com/reference/android/content/ClipboardManager
[feedback]:
  https://developer.android.com/develop/ui/views/touch-and-input/copy-paste

## Retention and paste

History is process-local. On startup, opt-in, clearing and leaving
private input it skips older timestamps. Cleaning a private or expired
copy can cause Android to issue a fresh timestamp. After writing, read
the new description and check the payload once. Ignore that publication
time for history, including delayed listener calls. The history item,
if eligible, has the time of the source copy. A missing timestamp or
two copies in the same millisecond can suppress a history entry.

While the panel is open, changes and scheduled expiry refresh its
contents. Each tap rechecks the panel selection on the worker. The
text must still be an eligible current item or belong to unexpired
history. Closing the panel releases its callback. A generation check
prevents the result from being pasted into a different field.

## Copied images

Board asks SystemClipboard to watch only while a non-private editor
advertises compatible [image MIME types][keyboard] and the preference
is enabled. This is independent of the text worker. For a single
image-only content URI, ClipboardImages checks the timestamp, selected
IME, declared type, sensitivity, file bounds and decoder type. A
separate worker decodes a thumbnail up to 160 pixels on its long side.
It goes in the suggestion strip and never in the text panel. There
is no file cache. The Android content provider serves the original.

- Accept PNG, JPEG, WebP, GIF, BMP, HEIF, HEIC and AVIF when supported
  by both the device decoder and the editor. No animation is needed
  for a still thumbnail. Mixed clips and generic URI-only descriptions
  without a concrete image MIME type are skipped.
- Require a regular descriptor with a known length up to 32 MiB
  (16 MiB on Android 9, which buffers it in memory). Limit dimensions
  to 16,384 on either axis and 64 million pixels overall. Reject pipes,
  missing permission or undecodable content. Provider latency and
  mutation of bytes behind an unchanged URI are outside DBoard's control.
- A generation check excludes stale work. A timer expires the preview
  two minutes after copy. Dismissal and typing hide it for this field.
  A new session may offer the current unpasted image again within that
  window. The clipboard listener keeps no bitmap after leaving the field.
- On tap, recheck the clip and the live editor. Call commitContent with
  the original URI, a neutral label, the image format and a temporary
  read permission flag. Never paste the URI as text on failure. A true
  return means the app accepted the request. The app must obtain the
  permission and handle the attachment. DBoard cannot confirm delivery.

See [image tests](../testing.md#image-paste) and [privacy](../privacy.md).

[keyboard]:
  https://developer.android.com/develop/ui/views/touch-and-input/image-keyboard
