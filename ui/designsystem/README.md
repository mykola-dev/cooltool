# `:ui:designsystem` — Cockpit HUD components

Compose design system for the CoolTool settings app, ported from the Cockpit
HUD mockup. Package `ds.cooltool.cockpit`. Fonts come from `:ui:fonts` (bundled OFL files, no
downloadable-font providers, no network).

The design system is frozen. Do not restyle existing components; add a new
component only when a screen needs one, and record it in the index below.

## Rules for screens

- Wrap UI in `CockpitTheme`; read tokens through `Cockpit.colors`, `Cockpit.type`,
  `Cockpit.motion`, `CockpitSpacing`, `CockpitSizes`, `CockpitShapes`.
  `CockpitTheme` also bridges a Material 3 color scheme (`background`/`surface` =
  `bg`, `onSurface` = `fg`) for any remaining Material internals; new code
  should use the Cockpit tokens directly.
- Use `Ct*` components instead of Material buttons, switches, checkboxes, text
  fields, dropdowns, sliders, dialogs, menus and snackbars.
- Compact add/delete/edit/reset actions are `CtIconButton` with a meaningful
  `contentDescription`; transaction actions (Apply/Cancel/Save/Test) keep text
  (`CtButton`).
- Keep 48 dp touch targets and honor reduced motion (`systemAnimationsRemoved`,
  `CockpitMotion`).

## Index

### `theme/`
| API | Purpose |
|---|---|
| `CockpitTheme`, `Cockpit` | Theme provider and token accessor; Material 3 bridge. |
| `CockpitColors` | `bg` `#0E1013`, `surface*`, `well`, `line*`, `fg`/`fg2`/`fg3`, `accent` (yellow `#FFBF1F`), `critical`, `positive`, `info`, bar/nav/card/field gradients. |
| `CockpitTypography`, `CtTextStyle` | Mockup type scale (display, label, mono, …). |
| `CockpitSpacing`, `CockpitSizes`, `CockpitShapes` | Spacing, control sizes, corner shapes. |
| `CockpitMotion` | Durations/easings, reduced-motion aware. |

### `text/`, `icon/`
| API | Purpose |
|---|---|
| `CtText` | Text with Cockpit styles (letter spacing, caps). |
| `CockpitIcon`, `CtIcon` | Stroke icons on a 24-unit grid (`path` is public for custom drawing, e.g. panel label icons). |

### `effect/`
| API | Purpose |
|---|---|
| `Modifier.raised`, `well`, `cardSurface`, `elevationShadow`, `topHighlight`, `cornerBrackets`, `checkerboard` | Surfaces and elevation (`Elevation.E1–E3`). |
| `drawLens`, `drawGlossCap`, `drawSheen` | Convex glass lens recipe (currently unused by the FAB). |
| `spunDisc`, `SpunDiscColors` | "Spun Disc · Fine" machined metal (Power FAB, joystick handle); vector rings at final pixel size. |
| `Modifier.screenEnter` | Fade + 8 dp rise between destinations. |

### `component/`
| File | Components |
|---|---|
| `Buttons.kt` | `CtButton` (`CtButtonStyle` Borderless/Outline/Surface/Accent/Critical, `CtButtonShape` Rect/Pill, optional icon and height), `CtIconButton`. |
| `Toggles.kt` | `CtSwitch`, `CtSwitchRow`, `CtCheckbox`, `CtCheckboxRow`, `CtRadioDot`. |
| `Sections.kt` | `CtSectionHeader` (count + action slot), `CtSubheader`, `CtHelp`, `CtDivider` (`Groove`/`Plain`, bleed), `CtLabeledDivider`. |
| `Fields.kt` | `CtTextField` (label, help/error caption, mono, unit). |
| `Dropdown.kt` | `CtDropdown` + `CtOption` (attached drop-in menu, keyboard support). |
| `Selection.kt` | `CtSegmented` + `CtSegment` (liquid sliding ink; `selected = null` drains it; optional label style and spoken name for glyph labels), `CtMultiSegmented` (same track, independent per-option ink for several choices at once; optional disabled options and help), `CtTabs` (pager-linked ink). |
| `vernier/` | `Vernier` + `VernierRange`, `VernierPhysics` (ruler slider replacing all Material sliders; formatter, steps, commit on settle). |
| `Lists.kt` | `CtListRow`, `CtTileIcon` (40 dp default, `size` for heroes). |
| `SettingsColumn.kt` | `CtSettingsColumn`, `Modifier.ctFullWidthContent`, `Modifier.ctSectionBreak` (a divider drawn only between visible rows), `LocalRowContentPadding`: page insets inside full-width list-row interactions. |
| `Chip.kt` | `CtChip` (`CtChipTone` Neutral/Accent/Positive/Critical; display-only status tag). |
| `StateBox.kt` | `CtStateBox` (`CtStateTone`, optional click + chevron), `CtErrorBox` (retry), `CtLoading`. |
| `Swatches.kt` | `CtSwatch` (48 dp slot, 4 dp inset circle), `CtPaletteSwatch` (same inset and raised surface, optional content and selection ring), `CtColorRow`. Shared rim and highlight follow the visible sample brightness, including transparency over the checkerboard. |
| `Dialogs.kt` | `CtDialog` (optional custom header), `CtDialogSpacer`, `CtMenu`, `CtMenuItem`. |
| `Toast.kt` | `CtToastHost`, `CtToastState`/`rememberCtToastState`, `CtToast` (optional action, e.g. Undo). |
| `Joystick.kt` | `CtJoystick`, `CtJoystickReadout` (Position screen). |
| `PowerButton.kt` | `CtPowerButton` (bottom-nav spun-metal disc with incandescent state glow). |

## Kept in `:app`

`app/src/main/kotlin/ds/cooltool/designsystem/` holds app-specific pieces built
on these components: the panel card editor (constructor surfaces, column
resize, edge shading), `ColorChooser` (HSV wheel, palette, HEX; its layout is
final — do not re-port the mockup `.cc` sheet), `SettingsEditorWindow`,
`SettingsGeometry` and the section helpers.

All settings screens use Cockpit components; no Material controls remain in `:app`.
