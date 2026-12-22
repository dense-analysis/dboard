# Appearance and feedback

[Dark keyboard](../images/keyboard-dark.png) ·
[Light keyboard](../images/keyboard-light.png) ·
[Settings](../images/settings-dark.png)

Open Keyboard → Theme. Follow system tracks Android night mode.
Light uses white keys on a cool pale grey surface. Dark uses a charcoal
background (#282E32) and grey letter keys (#474C4F). Settings uses
the same surface with lighter blue controls for legibility. The blue
Enter or search key has a white icon and a pill shape. Shift and
Backspace use rounded rectangles. Shift fills when active and shows
a second stroke in lock mode.

The keys use Android's sans-serif family with medium weight for hints.
The system selects the font, so the shapes can vary between phones.
KeyGrid.kt changes only the painted faces. Touch targets and swipe
coordinates stay the same. The keyboard asks Android to match the
navigation bar and pick contrasting button icons while it is visible.
The operating system still controls button positions and may override
colours. See [editor sessions](../technical/input-method.md).

The theme applies to settings, model details and the keyboard. The initial
launch screen is dark while preferences load. Dark is the default
when there is no saved theme. Updates honour existing choices,
including Follow system.

Tap a setting to expand its choices. Tap a value to select it. Back
closes the list without changing the value. Destructive actions show
their consequences and a second confirmation beside Cancel.

With the Android 11 emulator in light mode, Dark was selected when
no preference was saved. Follow system also updated the keyboard
while visible. See [testing](../testing.md).

Keyboard height adjusts letter rows from 80 to 130 percent. The
suggestion strip remains 44 dp tall. Landscape uses a smaller base
height. A short screen can limit the requested scale. Number row
adds digits without changing letter centre positions horizontally.
Panels use the key grid height so a long clipboard list can scroll
inside the keyboard. Multi-window sizing still needs a device check.

Keypress feedback uses Android's standard keyboard tap. Soft uses the
clock tick effect and Firm the virtual key effect. Off skips haptics.
No vibration permission is requested. Feel depends on the hardware
and the device's system settings. See Style.kt, KeyGrid.kt and
[configuration](../configuration.md). Physical feedback is unverified.
