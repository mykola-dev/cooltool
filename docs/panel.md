# Panel

The panel is one non-focusable overlay window with no touch actions, dragging
or long-press modes. Everything about it is set in the Panel tab: **Layout**,
**Style** and **Position**. All of it belongs to the active profile
except the position, which is stored per device.

## Layout

### Labels

Labels are arranged in Columns only. Each row is a sequence of cards; columns
share widths across rows (minimum 32 dp of panel content).

- A row's last label overflows to the panel edge. Other labels overflow only
  into their own **Space** cells. Overflow stops at the next card, whether or
  not it has a reading, so text never shifts with reading state.
- A **Space** card draws nothing and belongs to the card on its left (stored as
  that card's `labelSpaces`, at most 15). In the editor a card and its Spaces
  render as one wide card and move together. The palette Space card lifts on
  touch; long-pressing the Space part of a merged card splits it out.
- Long press lifts a card. Dropping it past the last row creates a row, past the
  right end creates a column. While a card is held, the add button becomes the
  trash in the same place.
- Column widths are edited with handles between cards.

### Gauges

- **Orientation**: Vertical (default) or Horizontal. Horizontal bars fill left
  to right with the caption in a slot on the left; the stored gauge rows then
  hold columns.
- **Gauges position**: Left, Top, Bottom or Right of the labels. Left and Right
  add to the panel width; Top and Bottom share it. Its Layout control follows
  the Charts cards and ends Layout.
- Switching orientation animates the editor cards (shared elements; reduced
  motion switches at once).
- Gauge captions (text, icon or none) stay visible in the editor even when live
  captions are off.

## Readings and templates

A reading template allows exactly one `{value}`, plus `{icon}`, `{label}`,
`{units}`, literals and escaped braces. The default is `{icon} {value}{units}`.
Templates keep formatted units and the CPU raw/percent choice. The date/time
sensor's format is its own `java.time` **Pattern** setting (default
`HH:mm:ss`), not part of the template.

## Style

- **Typography**: panel font (System default, Chakra Petch, Share Tech Mono,
  Exo 2, JetBrains Mono, Oxanium, Rajdhani), text style, text size (1–64 sp)
  and text outline with its color, then text paddings, line spacing and icon
  spacing. The outline is drawn on the panel only, never in the editor.
- **Gauges**: captions, Match gauge color, gauge width, length and spacing, and
  corner radius (gauge bars only).
- **Charts**: global bar width, chart gap and chart opacity (default 60%).
- **Default colors** for sensors and alerts. Per-sensor colors inherit them
  until overridden.
- **Panel**: width and height (Auto or exact, down to 1 dp), panel background
  and **Pass touches through**. The panel stays square.

The panel is drawn fully opaque; its background color keeps its alpha.
**Pass touches through** is
on by default: Android 12+ then caps the window's opacity (the
obscuring-opacity limit, usually 80%), which the setting's explanation says.
Turning it off blocks touches underneath and removes that cap.

With Auto size the panel fits its labels and gauges. A panel with neither uses
the status-bar height (24 dp fallback) and three times that width.

## Chart

The Charts cards live in **Layout**, alongside labels and gauges. The chart owns
the panel's background. It is split into up to five **lanes**,
side by side from left to right; each draws its own source in its own color.

- The **Charts** header works like the layout editor: + opens a checklist of
  sources (every plottable sensor, with **Audio** drawing the spectrum), each source at most once;
  while a lane is held, + becomes the trash. With no lanes there is no chart.
  The last lane cannot be removed while the panel has no labels or gauges.
- Lane cards fill the editor's width; long titles scroll. A tap selects a lane;
  a second tap on any selected lane opens
  its sensor's **Appearance** tab, including Audio. Sources change through the + checklist.
  At five lanes, unchecked sources in the checklist and a sensor's **Chart**
  placement are disabled; the sensor says the maximum is reached. A long press
  lifts a lane to reorder it or drop it on the trash.
- Each lane takes a share of the chart width by its weight; new lanes get the
  average. A long press on the gap between two cards moves width between them
  (each keeps at least 10%).
- A lane draws in its sensor's color (its own, else the plot color; the
  spectrum's default is its own), without that color's alpha, at the chart
  opacity: the source's own, else the global one (default 60%).
- **Style › Charts** holds global bar width, **Chart gap** (0–32 dp, half-dp
  steps, default 0) and chart opacity; **Sensors › Defaults** holds the global
  history interval. A sensor's **Appearance** tab has its own width
  and opacity and **Advanced** its own interval, with a leftmost **Global**
  detent showing the resolved value. Opacity, interval and width are remembered
  per profile/source when removed or switched off; Reset resumes inheritance.
- Editor cards show a made-up, still sample chart (seeded fractal noise per
  source), never readings; the equalizer card does not start capture.
- **History** draws fixed-width sticks in sample order with exactly one physical
  pixel between slots, newest at the right of its lane, up to 8192 slots,
  clipped at the edge. There is no time expiry or adaptive squeezing. Missing
  samples leave gaps; signed values use the zero baseline. In Percent units,
  bars grow from the bottom (0%) to the top (100%), including signal and
  temperature sensors whose native ranges contain negative values. **Chart update
  interval** sets how often each history lane adds a slot (it holds the current
  reading), independently of sampling and other lanes. The sensor's Advanced tab
  alone shows approximate visible duration using the running panel's measured
  width, lane weights, pixel gap and bar width; unknown geometry is omitted.
  A sensor that leaves the chart releases
  its history; switching a sensor off keeps its lane in place,
  empty on the panel and dimmed in Layout, like its label and gauge.

### Equalizer

At most one lane is the equalizer; its settings live in **Audio › Chart**. The
spectrum has its own capture and redraw cadence, independent of sampling.
Bass is on the left.

| Source | Backend | FFT | Needs |
| --- | --- | --- | --- |
| Mic | `AudioRecord`, Hann-windowed FFT | 2K / 4K / 8K | Microphone |
| Playback (default) | `Visualizer(0)` output mix | Native size, shown read-only | Microphone (Android requires `RECORD_AUDIO`) |
| Playback Alt | `AudioPlaybackCapture` PCM, Hann-windowed FFT | 2K / 4K / 8K (default 4K) | Microphone and Screen sharing consent; Android 10+ |

- Settings: frequency range (20 Hz–20 kHz, log detents), display slope
  (0–4.5 dB/oct, default +3, visual only), decay (0–3000 ms, default 1000 ms;
  rises are immediate) and redraw interval (16–250 ms, default 100 ms).
- The panel service captures while a visible panel shows Audio. Otherwise, like
  any enabled sensor, Audio is captured while the sensor list or its page is on
  screen (Mic and Playback; Playback Alt needs the panel's consent). Choosing a
  source or importing a profile never asks for access or consent; a visible
  Allow action does. Stop, leaving the screen or source, screen-off and losing
  access release capture.
- Playback Alt consent is held in memory only and never persisted. Android may
  call it screen sharing and show its sharing indicator although no video is
  captured. Only players that allow capture are included.
- Nothing is recorded: only the latest spectrum is kept.

Audio is also a sensor entry. **Sensor** owns source/access settings, the
Show on panel Label / Gauge / Chart, units (dBFS or %) and the scale;
**Advanced › Measurement** holds the update interval (capture cadence for text,
gauge and spectrum alike); **Label and gauge** selects RMS or Peak and the linear
level decay (immediate attack); **Equalizer** holds the spectrum settings,
including its own decay. PCM backends use
unwindowed samples; Playback uses Android's optional
[peak/RMS measurements](https://developer.android.com/reference/android/media/audiofx/Visualizer#MEASUREMENT_MODE_PEAK_RMS).
Levels are dBFS (decibels relative to digital full scale), not acoustic dB SPL;
digital silence reads as the 16-bit floor, −96 dBFS. The scale is always set in
dBFS: −60 to 0 by default, minimum −90 to −20, maximum −40 to +6. As for other
sensors, % is the position in that scale, exactly what the gauge shows; new
profiles use it. A lower maximum makes the meter more sensitive. The output mix
may exceed 0 dBFS; the gauge and % clip while dBFS text keeps the measured
value. Unsupported measurements remain unavailable. Label, gauge and spectrum share one capture.

## Position

The Position tab moves the panel with a joystick (velocity control with a dead
zone, up to 240 dp/s), one-dp nudge buttons and Quick alignment. Portrait and
landscape positions are independent fractions of travel from the physical top
left, recalculated on layout and display changes. Full-display coordinates are
allowed; critical System UI still stacks above application overlays. The
preview moves without starting the panel; a running panel moves live.

## Colors

The shared color chooser is a full-screen editor: hue/saturation wheel,
brightness, optional opacity, editable HEX (`#RRGGBB` or `#AARRGGBB`) and Reset
to default, with an explicit **Save**; Back cancels.

- Every sensor starts with its own fixed palette color, the same on every
  install, stored when the sensor joins a profile (`SensorColors.kt`). Showing
  it on the panel never changes the color.
- Reset removes a per-sensor override so the color keeps following the global
  default; resetting a global default restores the theme fallback.
- The palette (up to 64 exact ARGB swatches) is an app-wide convenience stored
  in `chooser_swatches`, not in profiles. + adds the edited color, long press
  deletes one entry. Profile colors are values, never swatch references.
