# Appearance and feedback

Open Keyboard → Theme. Follow system tracks Android night mode. Light
uses white keys on a pale blue-green surface. Dark uses dark slate
keys. The enter or search key uses a contrasting accent. Shift fills
when active and shows a second stroke in lock mode.

The theme applies to settings, model details and the keyboard. The initial
launch screen is dark while preferences load. Dark is the default
when there is no saved theme. Updates honour existing choices,
including Follow system.

Tap a setting to expand its choices. Tap a value to select it. Back
closes the list without changing the value. Destructive actions show
their consequences and a second confirmation beside Cancel.

On Android 11 with the device in light mode, the
[selector](../images/theme.png) opened with Dark selected when no
preference was saved. Follow system also updated the
[keyboard](../images/dark.png) while visible. See [testing](../testing.md).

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
