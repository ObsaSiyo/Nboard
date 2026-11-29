# Nboard native design system

Editable [OpenPencil library](design-system.fig) · [foundations](foundations.png) · [components](components.png) · [keyboard patterns](patterns.png) · [feature modules](feature-modules.png)

## Use

Import `map.css`, which imports `aliases.css` and `tokens.css`; use `[data-theme="light"|"dark"|"amoled"]` (light defaults). The native library uses linked **Tokens → Aliases → Map** variable collections with Light, Dark, and AMOLED modes. Open `design-system.fig` to edit components and linked instances. To regenerate with `@open-pencil/cli@0.17.0` installed outside the Android project, set `OPENPENCIL_CLI=/absolute/path/to/openpencil` and run `node design-system/generate.mjs` followed by `node design-system/validate.mjs`. Generation is file-backed and never connects to an editor session.

## Visual contract

| Theme | Keyboard | Key | Special | Text | Muted |
| --- | --- | --- | --- | --- | --- |
| Light | `#F3F3F3` | `#FFFFFF` | `#E2E2E2` | `#171717` | `#666666` |
| Dark | `#141414` | `#242424` | `#343434` | `#F5F5F5` | `#B0B0B0` |
| AMOLED | `#000000` | `#111111` | `#242424` | `#F5F5F5` | `#B0B0B0` |

Primary accent `#C52228`, white accent text, pressed accent `#A91D23`. Keys have 10dp corners, controls 12dp, icon utilities a circular 48dp hit region. No decorative elevation. Body/action 14sp, headings 18sp, captions 12sp; Geist is used for UI, forms, predictions and keys. Only the three short **NBOARD** board headings use the openly licensed DotGothic16 dot-matrix face; no proprietary Nothing font or artwork. CSS `@font-face` references the repository's OFL font files at `app/src/main/res/font/geist_variable.ttf` and `dotgothic16_regular.ttf`; license and provenance records live in `app/src/main/assets/font_licenses/`. Installed fonts may be needed to regenerate native text/render on another machine.

Wallpaper colours are an opt-in Android 12+ runtime theme. It uses system neutral roles for surfaces/ink and system accent roles for actions; Android 11 and earlier fall back to the System palette. The saved OpenPencil boards deliberately represent the three fixed palettes, not a fabricated wallpaper-derived screenshot. The native key press/release transitions use 55/70ms, panels enter/exit in 120/90ms, and system-disabled animations settle immediately; the design-system CSS reduced-motion contract remains 0ms. Android system keyboard haptics remain the default.

## Editable coverage

**41 families, 25 `COMPONENT_SET` variant families, 78 `COMPONENT` definitions, 71 linked `INSTANCE` nodes, 74 variables, 54 aliased variables, and four pages.** The 76 filled main components bind to Map roles; the inactive Icon Button variants have transparent backgrounds. Focus/invalid outlines bind to `focus-ring`; Map aliases Aliases, which aliases Tokens. Boards set modes in all three collections.

- Actions, fields, navigation, overlays, feedback and data retain their component families and variants. Keyboard-specific components include Keycap, ToolChip, Prediction, CredentialSuggestion, InkCanvas, StickerTile and the labeled Tool grid item. Icon Button has transparent inactive and red/white selected variants.
- The **360dp Light pending-scan** and **760dp Dark** expanded-menu compositions distribute the four 48dp toolbar controls (Tools, Edit, Translate, Dictate) evenly across their full widths. The selected Tools control is circular red with a white symbol; the other icon backgrounds are transparent. A pinned **Tools / Close** header sits above the scrollable 3-column grid. Open tools replace the letter rows, rather than appearing beside them. The pending-scan specimen has a full-width neutral **Insert scanned text** action below the toolbar.
- All **15** tools appear in row order: Edit / Handwrite / Scan; Stickers / Create sticker / GIFs; Translate / Languages / Codes; Size & position / Layout / Sync dictionary; Dictate / Voice model / Settings. Clipboard remains a keyboard key, not a menu tile. The AMOLED sticker and settings specimens remain.
- Eight feature families retain 24 editable variant states: Inline Completion, Language Model + CJK, Translation Panel, GIF Search, Sticker Creator, Floating Controls, Encrypted WebDAV Sync and Verification Picker. One linked specimen per family appears in each theme. Headings use shorter labels such as Translate, Languages, GIFs, Stickers, Layout, Sync dictionary and Codes. Their 72 action regions have role-bound fills and text, with dimensions of at least 48dp.

These are **static editable design states**, not Android screenshots or evidence that runtime commands, syncing, scanning, translation, typing, focus order, accessibility names, RTL, layout reflow, or error handling work. GIFs, stickers, model output and credentials are textual silhouettes, not live content. Text/glyph specimens do not use proprietary assets. The pattern board shows an expanded panel, not an interactive expansion animation. CSS reduced-motion tokens resolve to 0ms when requested.

`validate.mjs` parses/resolves every CSS custom property in three themes, checks representative WCAG AA text and accent pairs (≥4.5:1) and focus outlines (≥3:1), then reopens the saved `.fig` to inspect native families, modes, bindings, links, typography, toolbar, labeled three-column grid, scan confirmation, feature actions and generated PNGs. Visual inspection of PNGs is separate from programmatic validation.
