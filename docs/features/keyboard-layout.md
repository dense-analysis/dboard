# Keyboard layout

The default English (UK) keyboard is a three-row QWERTY layout with
a bottom control row and suggestions above it. Use ?123 for digits,
currency, punctuation and brackets. The second symbols key switches
pages. ABC and the spacebar return to letters. Add a permanent number
row in Keyboard settings. The English (US) option exchanges currency
hints and switches the primary spelling list.

On the main letter layout, the spacebar spans five letter widths.
The smile above the comma marks the [emoji shortcut](emoji.md). Tap
for punctuation or hold to open the picker. Password fields keep a
plain comma and a separate apostrophe.

Email and URL editors expose @ or slash and .com. Number fields get a
keypad with separate sign and decimal controls when requested by the
editor. Phone fields add plus, star and hash. Time and date fields
offer separators. Enter reflects the action requested by the app,
including search, next, go, send and done.

In Keys.kt each row occupies ten letter widths including side insets.
KeyGrid.kt measures the grid from the available screen height. The
optional number row takes 84% of a letter row. Landscape disables the
full-screen editor. The controls use system type and original vector
strokes. [Appearance](appearance.md) covers sizing and colour.

The first Android 11 portrait inspection used a 720 × 1440 display at
320 dpi. The search layout fit the screen. Other layouts and densities
are tracked in [testing](../testing.md).

Editors supplying their own completions disable the keyboard ranker.
Legacy key-only fields receive virtual key events. Support for pasting
and unmapped characters there depends on the receiving editor. A field
requesting its own microphone control can suppress Dictate. For the
Android flags, see [editor sessions](../technical/input-method.md).
