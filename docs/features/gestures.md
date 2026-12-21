# Editing gestures

- Slide horizontally on the spacebar to move the cursor. Hold until
  “Select text” appears, then slide to extend or shrink a selection.
- Slide left from backspace to preview a number of words. Lift to
  remove them. Slide back to zero to cancel. A subsequent backspace
  can restore the deleted text.
- Slide through letters for [swipe typing](swipe-typing.md) after
  downloading its model. Pause on one key for alternative characters.
  An interrupted touch discards its unfinished action.

Selection and word deletion need an editor that supplies surrounding
text and accepts selection changes. Password and key-event-only
fields disable these gestures. The cursor helper handles joined emoji,
skin tones, combining accents and regional flag pairs. The focus is English
text and emoji, without full segmentation for every writing system.

Touch.kt, Text.kt and Document.kt implement these interactions.
TypingTest covers selection, deletion and restoration on the JVM.
