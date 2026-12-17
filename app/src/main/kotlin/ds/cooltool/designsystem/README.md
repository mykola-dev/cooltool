# Settings design system

Color visuals share `ColorSwatchShape` (1 dp radius), including chooser selection
outlines and alpha checkerboards. Keep their existing touch targets.
`InheritedColorSetting` shows a read-only resolved swatch while Use global is
checked; each property is independent and null means inheritance, not a copied
default. Unchecking starts an override from the resolved color.

App-specific settings pieces live in `ds.cooltool.designsystem` and are built
on the Cockpit components and tokens in `:ui:designsystem` (see
[its component index](../../../../../../../ui/designsystem/README.md)), under
`CockpitTheme`. Do not introduce a screen-local palette or alternate section
heading/drop-target style. Where an entry below differs from the Cockpit
components, the Cockpit components take precedence.

- `SettingsGeometry`: compact 40 dp Panel tabs, 4 dp constructor gaps/insets,
  48 dp label surfaces and fixed 48 dp editor gauge tiles.
- `SettingsSectionHeader`, `SettingsSectionDivider`, `AddSectionAction`: common
  transparent section structure, typography and accessible selection action.
- `SettingsHint`: subdued body-small supporting text, used by Chart for concise
  history and background explanations.
- Icon actions and selection fields now use `CtIconButton` and `CtDropdown`
  from `:ui:designsystem` directly (the `EditorActionButton` and
  `SettingsDropdown` wrappers were removed 2026-12-01).
- `AnimatedConstructorCard`: 180 ms drawing-only sibling placement animation
  for Columns and gauge rows. Stable outer layout/drop bounds never follow animation.
- `AlignmentChoice`: native line-icon radio segments using the same outer
  contour and selection colors, with named accessible horizontal/vertical
  choices. Used by Layout for whole text-block placement, never constructor
  card alignment.
- `ConstructorDropZone`: permanent 48 dp target geometry; new-row takes
  remaining width without an outline. Red removal reserves 48 dp width, drawing
  its 40 dp dashed outline with 5 dp corners and 21 dp glyph only while dragging.
  Hidden trash has no target description. Hover fills remain shared.
- `horizontalScrollEdgeShading`: 24 dp background gradients on constructor
  edges with hidden content, independent of LazyRow's native overscroll.
  No offscreen alpha layer, input target or change to scroll/drag handling.
- `HorizontalRowScrollBoundary`: nested-scroll boundary on card rows only.
  Consumes horizontal post-scroll/post-fling remainders before the Panel pager,
  leaving child pre-scroll/fling and all vertical movement untouched.

Columns use one shared `ScrollState` and a common full-grid width, even for
shorter rows. Gauge rows keep independent `LazyListState`s. Both edge-shading
overloads fade their draw opacity in/out over 180 ms. Constructor row slots
expand/shrink and fade over 180 ms, retaining exiting content until completion.
- `BouncingOverflowText` (sensor names and subtitles): clipped, draw-only horizontal back-and-forth text
  motion at 24 dp/s with 900 ms end pauses, only when text overflows. No gesture
  handling; ordinary full-text semantics and reduced-animation handling remain.
- `ColumnResizeHandle`: input-only 12 dp strip centered in the column gap, no
  resting rule, and accessible widen/narrow actions. The constructor region
  draws one continuous active rule across rows, including vertical gaps.
  Column geometry belongs to the model. `ResizeLabels` renames it and its
  actions for other resizable cards (chart lanes).
- Section dividers bleed through the Panel page's 12 dp horizontal inset.
  Add actions use a 14 dp glyph in a compact 36 dp visual area (Compose retains
  its larger minimum touch target). Sliders retain a 16 dp internal side inset.
