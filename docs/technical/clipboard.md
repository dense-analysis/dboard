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
