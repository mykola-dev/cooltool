# Android TV

The same APK supports phones and Android TV (Android 8.0+). TV is detected from
the configuration's television UI mode, not from screen width. There is no TV
flavor, separate profile format or alternate sensor engine.

## Remote controls

- Navigate with the D-pad and activate controls with OK. Cockpit controls show
  an accent focus outline shaped like the control, with a dark inner line so it
  stays visible on accent fills; selecting a tab remains separate from focusing it.
- In settings pages and the color chooser, Up/Down step through rows in
  reading order and land on the control nearest the previous column, so
  right-hand controls are reachable, and scroll so the control's title above it
  stays visible. Left/Right stay within the current row;
  they never jump to another group or scroll the page. Leaving a page's first
  or last row falls back to normal spatial search (tabs, top bar, bottom bar).
- Tab rows and the bottom navigation bar take focus at the selected item.
  Focusing a tab does not switch it; OK does. Up from the bar goes to the
  page, never to the power disc, which stays focused through Start/Stop.
- Text fields do not open the keyboard on focus. OK starts editing; Back closes
  the keyboard and leaves focus on the field so navigation can continue. From a
  button inside a field (clear, restore), arrows move focus instead of the caret.
- Down from the color chooser's last row stays there instead of wrapping to the top bar.
- Scrolling follows focus only as far as needed, as on phones; Compose's TV default
  of pivoting every focused item to 30 % of the viewport is not used.
- Long text without controls (About) is a focus stop: Up/Down scroll it, and at its
  ends move focus on. The dialog fits the screen so OK stays reachable.
- On a Vernier ruler, Left/Right change the value; Up/Down move to another
  control. Values keep the existing live-save/settle behavior.
- In Position, focus the joystick and press OK to enter movement mode. Arrows
  move the panel, with faster steps during a held key. OK or Back leaves movement
  mode; Back is consumed there rather than closing the settings activity.
- In Layout, OK on a label/gauge opens its menu: sensor settings, ordering,
  moving between rows/columns, creating a row/column and removing the card.
  Labels also expose Add/Remove Space and a scrollable column-width dialog.
  Each occupied column, including the card's Space cells, can be resized.
- In Sensors, hold OK on a row to open ordering and, for custom sensors,
  cloning/deletion. Short OK opens settings; Right focuses its enable switch
  and Left returns to the row. There are no extra action icons in TV rows.
- The existing power disc and bottom navigation cradle are retained on TV and
  phones; the proposed TV Start/Stop replacement was withdrawn by the maintainer.
- Color chooser keeps its wheel, palette and explicit Save. TV adds Hue and
  Saturation rulers and a button to delete the selected palette color. Brightness,
  Opacity and exact HEX entry retain their existing behavior.

Settings and full-window color editors have 40 dp horizontal and 16 dp vertical
TV safe margins. The application declares an optional Leanback feature, an
optional touchscreen, a TV launcher category and a vector banner. Banner text
is outlined from the already bundled OFL Chakra Petch Bold font.
Page content scrolls behind the bottom bar and its cradle as on phones; bringing
a focused control into view keeps it above the bar instead. Panel pages and sensor detail tabs are not
composed beyond the visible one on TV, so focus search cannot enter a hidden page.

## Overlay behavior

Grant **Allow display over other apps** in the TV's system settings. The API 36
TV image opens an application list for this request, even with a package URI;
select Cool Tool there and enable its switch. The app verifies the actual grant
when returning, using the existing access flow.

The live panel remains a non-focusable `TYPE_APPLICATION_OVERLAY`. Remote keys
belong to the foreground application; movement happens inside Cool Tool's
settings. Root or Shell Link is not required for the overlay. System windows
and applications that explicitly suppress overlays may hide it. Firmware can
also affect permission availability and service lifetime. HDMI inputs and
vendor TV playback are not qualified by an Android emulator.

Hardware-dependent sensors and audio sources keep their existing explicit
availability states. A TV declaration does not imply that the device has GPS,
telephony, a battery, or that protected playback can be captured.

## Emulator setup

For an interactive Android TV AVD set `hw.keyboard=yes`, `hw.screen=multi-touch`
and `hw.dPad=yes`, then cold boot, so the guest exposes both the D-pad and
touch input. Physical TV firmware, HDMI inputs, protected playback and TV audio
capture are not covered by the emulator.
