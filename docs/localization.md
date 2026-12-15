# Localization

The app ships English (`values/`, default) and Ukrainian (`values-uk/`). It
follows the system language; Android 13+ also offers the per-app language
setting through the generated `locales_config` (`en`, `uk`). There is no in-app
language switch.

## Rules

- **Translated**: every visible text, including source descriptions, detailed
  failure reasons shown in the UI, panel text states (charging status, power
  source, default network), failure briefs, the `tasks` suffix and notifications.
- **Not translated**: unit symbols (`°C`, `V`, `mA`, `MiB`, `KiB/s`, `MHz`,
  `dBm`, `%`), default short labels (`C`, `R`, `B`, …), API and file names inside
  descriptions, command names, font and brand names (CoolTool, Shell Link, Home
  Assistant, Wi-Fi, GNSS, VPN, USB, Bluetooth), logs and test fixtures.
- **Stored data is never retranslated**: profile names, custom sensor titles,
  labels and units, user text states, templates, and text the app generated for
  the user to edit (Home Assistant On/Off words, name suffixes). The default
  custom sensor name is stored as the English marker `Custom sensor N` and
  shown translated.
- **Numbers**: displayed numbers follow `Locale.getDefault()` (decimal comma in
  Ukrainian). Typed input (ranges, recipes, regex, templates, JSON) always uses
  the locale-independent dot.
- **Ukrainian style**: concise, no abbreviations, imperative actions
  (`Зберегти`, `Скасувати`), sentence case, «» quotes. Fixed terms: gauge
  «шкала», label «напис», caption «підпис», custom sensor «власний сенсор»,
  AC «Розетка», Playback Alt «Відтворення 2», data usage Download/Upload
  «Отримано/Надіслано», Home Assistant On/Off type «Перемикач».

## Architecture

Pure JVM modules cannot use Android resources. They expose stable keys and
English canonical text; Android modules map keys to resources.

- `:ui:panel` `ReadingWords` carries the number locale and the words around
  readings: sensor and method titles, text states, `Brief` keys, sample states
  and the task count plural. Formatters take it instead of a `Locale`; JVM tests
  use `EnglishWords`. `ReadingWordsTest` fails when a key has no resource.
- `:core:metrics` `Problem` (`ProblemKind` plus arguments) describes custom
  source, recipe, formula, template, text state, HTTP, Home Assistant and
  profile document failures. It crosses the custom-reader process boundary as
  JSON; `:app` `ProblemText.kt` maps every kind to `R.string.problem_*`.
  Free-form outside text (HTTP messages, regex errors, errno) is an argument and
  is not translated. `HTTP nnn` briefs pass through unchanged.
- Built-in `MetricSample.reason` text never reaches a screen and stays English.
- Settings enums map to resources through exhaustive `when` in `ChoiceTitles.kt`.
- Resources live in the module that renders them: `:ui:designsystem`
  (accessibility labels), `:ui:panel`, `:feature:*` and `:app`. Compose uses
  `stringResource`/`pluralStringResource`; services and workers use
  `Context.getString`. Counts use `<plurals>`.
- The `CoolTool live panel` window title is not translated: ADB checks find the
  window by it.
- Lint `MissingTranslation` and `ExtraTranslation` are errors. Lint does not see
  Compose literals, so hard-coded text is caught in review.

## Known gap: Cyrillic fonts

Chakra Petch, Share Tech Mono, Rajdhani and Oxanium have no Cyrillic; only
Exo 2 and JetBrains Mono cover Ukrainian. Ukrainian text in the other fonts
falls back to the wider system font and can overflow narrow controls.
