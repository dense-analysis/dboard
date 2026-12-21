# Clipboard

The button to the left of suggestions opens the clipboard. Tap an
entry to paste it. The gear opens clipboard settings. Long-press the
clipboard button to reach settings directly. These controls are hidden
in private and password fields.

History starts off. With history enabled the keyboard keeps up to 24
distinct, recently copied plain-text items in application memory.
The initial retention limit is one hour. Choose 5, 15, 60, 240 or
1,440 minutes. Process termination drops history. Clear history
removes saved entries without removing Android's current clipboard.
Disabling history also clears it. Enabling cleaning clears any history
collected while cleaning was disabled.

An explicit panel visit can still show the current plain text with
history off. Rich text, files, images, intents and sensitive clips are
excluded. See [link cleaning](link-cleaning.md) and
[platform limits](../technical/clipboard.md).

ClipboardCore.kt and SystemClipboard.kt implement the policy.
ClipboardTest checks disabled settings, recopy races, recursion, expiry
and deduplication. Android verification is tracked in [testing](../testing.md).

History starts with new copies after opting in. Earlier clipboard
contents and copies made in private fields can still be on Android's
clipboard. Cleaning them later does not add them to history or extend
an item's lifetime. DBoard skips history capture for clips without a
timestamp. The panel refreshes while open and rechecks what can still
be pasted. A removed or expired item is available only if it remains
the current eligible system clip.
