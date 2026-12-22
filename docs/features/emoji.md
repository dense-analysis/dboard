# Emoji

Hold the comma key with the smile above it to open emoji. A quick tap
types a comma. Swipe the category strip sideways to browse groups.
Tap an emoji to enter it. Hold one with skin tone variants to choose a
variant. The top-left arrow returns from variants, search or the picker
one step at a time. The same steps work with Android Back when delivered
to the keyboard. Backspace in the category view edits the document.

## Search

Tap **Search** and type on the compact letter keys. The lower-left Space
key separates words. Try `red heart`, `cat`, `laugh` or `uk`. Results update
as you type. Tap a match to insert it or hold it to choose a variant.
The lower-right delete key edits the query. The cross clears it.

Search matches English word prefixes in Unicode names and a small set of
common aliases. It ignores case, accents and word order. An exact name
takes priority. Search keys never type into the app, learn words or use
the clipboard. Closing search discards the query. No search history is
stored. There are no image or sticker suggestions.

## Recent emoji

**Typing → Remember recent emoji** is on by default. The clock opens the
24 most recent distinct emoji, including chosen skin tones. When the
list has entries the picker opens there automatically. An empty history
starts on the first available group.

Tap **Clear** in Recent emoji to forget all entries. Turning the preference
off clears the list and hides the clock. The list is local to DBoard
and survives restarts. DBoard remembers successful selections from its
picker in ordinary text fields. Private and literal fields neither show
nor update this list. Password fields have no emoji shortcut. Clipboard
history and word learning have separate controls.

## Implementation and checks

Emoji.kt reads the bundled Unicode 16.0 data in a worker. Android's own
fonts determine which fully qualified sequences are available. A font
change may therefore hide some recent entries. EmojiPanel.kt reuses
GridView cells and draws dedicated search keys. Board.kt checks the
current editor and DBoardApp.kt persists selections in private app
preferences on a worker. No extra permission or download is needed.

EmojiTest and LayoutTest cover search, variants, recency, storage and
private-field rules. EmojiPanelTest exercises the search controls and
compact layouts. KeyboardTest checks entry into a separate editor. See
[testing](../testing.md) for results and device limits.
