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

Long-click a suggestion in an ordinary field to show actions in the
strip. The bin and confirmation controls both name the word. Cancel is
available at both steps. There is no confirmation timeout. Returning
to typing dismisses the controls without removing anything.

The image suggestion exposes separate Paste image and Dismiss image
preview buttons. It does not read the image URI or source clip label.
Suggestion text shrinks to fit the strip and can truncate long words.
Phone portrait letter widths are smaller than the usual 48 dp target
because ten columns must fit. Touch exploration and the action menus
still need verification with assistive technology. Enlarging the
keyboard can help vertical targeting. No accessibility service is
required. KeyGrid.kt, Buttons.kt and SettingsScreen.kt define the UI.
Verify touch exploration and spoken navigation with TalkBack on a phone.
