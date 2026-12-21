# Emoji

Tap the smile key. Choose a group from the horizontal strip and tap
an emoji to type. Hold an emoji with skin tone variants to choose a
variant. ABC returns to the keys or closes the variants first.
The keyboard does not keep a list of recently used emoji.

The panel uses the phone's fonts. Emoji.kt reads the included Unicode
16.0 test data on a worker and keeps fully qualified sequences for
which Android reports glyph support. Results can vary by system font
and Android version. EmojiPanel.kt recycles cells in a native GridView.
No image downloads, custom fonts, network permissions or suggestions
from other services are involved.

The host editor test includes deletion of joined families, flags and
combining marks. On Android 11 the emoji panel opened and inserted
a selection into the separate editor. See [testing][tests].

[tests]: ../testing.md
