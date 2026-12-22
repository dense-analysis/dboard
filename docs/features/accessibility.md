# Accessibility

Each key has a focusable Android view, a spoken label and button role.
Modifier labels describe the active state. Icons expose actions such
as Dictate, Cancel and Backspace. Key activation by accessibility
click is separate from raw pointer handling. An accessibility long
click on a letter chooses its first alternative. Its actions menu lists
other characters. Long-click the comma marked with a smile to open
emoji. Shift has a caps lock action. In supported fields
space offers cursor and selection actions. Backspace can delete the
previous word. Android's standard controls provide settings choices,
document selection and emoji cells.

In ordinary fields, the actions menu on a suggestion includes **Remove**
followed by the word. This removes it immediately without dragging.
Activating the suggestion itself still inserts the word. Private fields
omit the removal action.

The image suggestion exposes separate Paste image and Dismiss image
preview buttons. It does not read the image URI or source clip label.
Suggestion text shrinks to fit the strip and can truncate long words.
Phone portrait letter widths are smaller than the usual 48 dp target
because ten columns must fit. Touch exploration and the action menus
still need verification with assistive technology. Enlarging the
keyboard can help vertical targeting. No accessibility service is
required. KeyGrid.kt, Buttons.kt and SettingsScreen.kt define the UI.
Verify touch exploration and spoken navigation with TalkBack on a phone.
