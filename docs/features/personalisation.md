# Local personal words

DBoard keeps an English list of up to 2,048 words. Words may use 1–32
characters including ASCII letters, internal apostrophes and hyphens.
Straight and curly apostrophes match. Capitalisation is kept for
display. The list stays in DBoard, separate from Android's system
dictionary.

Learning is off by default. With learning on, three observations of a
new word followed by a space in eligible text can add it. Evidence
is limited to 256 spellings in memory. Undoing a correction protects
that spelling in the current process even with learning off. Only the
word list is stored. Private fields use neither the list nor the
evidence. Rejected spellings and evidence are cleared along with words.

Add hyphenated names manually in Personal dictionary. Swipe the
letters without moving to punctuation. The personal trie provides
suggestions and swipe alternatives. Exact matches inhibit automatic
replacement. See Vocabulary.kt, Typing.kt
and language_jni.cpp. PreferencesTest, LexiconTest and TypingTest cover
learning, memory-only rejections, private flags and removal. The
settings page is available. Device checks are listed in testing.md.

The dictionary page requests Android's secure window mode to exclude
the word list from ordinary screenshots and recent-app thumbnails.
Show more pages through 50 additional words without repeating rows.
