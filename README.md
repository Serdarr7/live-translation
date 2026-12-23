# Live Translator

A client-side Fabric mod for translating Minecraft into **any language** directly in-game, with instant live preview, click-to-translate UI picking, side-by-side reference languages, glossary auto-suggestions, and standalone vanilla-compatible resource pack output.

## Features

- **In-Context Translation (`J`)** — Point at a block or mob in the world, or hover over any item, button, label, or tooltip in a menu and press `J` to translate it on the spot.
- **UI Click-to-Translate Picker (`P`)** — Toggle picker mode on any screen to highlight and click any rendered text element to translate it (`P` or `ESC` to exit).
- **Searchable Translation Browser (`K`)** — Browse Minecraft and installed mod language keys by namespace (`Vanilla`, `All Mods`, `All Namespaces`, or any specific mod) and category (Blocks, Items, Entities, GUI, Advancements, etc.), filter by `All / Untranslated / Translated / Flagged / Issues`, narrow search by language scope (`In: All`, target, any reference language, or `Keys`) with optional accent/diacritic matching, track progress, and auto-save seamlessly as you edit.
- **Mod Translation Support** — Automatically discovers language files from other installed mods so you can browse, live-preview, click-to-translate (`J` / `P`), and save each mod's translations into its own `assets/<modid>/lang/<code>.json` file.
- **Instant Live Preview (`L`)** — Toggle your translations ON/OFF immediately without reloading resource packs for fast A/B comparison.
- **Configurable Multi-Language References** — Defaults to your current Minecraft language and lets you add any of Minecraft's built-in languages side-by-side in **Settings** (remembered per project), click any reference row to copy it, or drop custom `ref_<code>.json` files into your pack folder (or `config/livetranslator/refs/`).
- **Smart Glossary & Pinned Terms** — Automatically learns vocabulary, inflected stems, and target-language word-order templates from your translations (preserving punctuation), and lets you pin canonical terms in **Glossary** (`glossary.json`) that take priority over automatic suggestions (`Tab` to accept).
- **QA Issues Filter & Validation** — Automatically detects placeholder mismatches (`%s`, `%1$s`, `%d`), formatting code (`§`) mismatches (including trailing dangling `§`), leading/trailing whitespace mismatches, excessively wide GUI/button labels, and entries left identical to English (with built-in exemptions for universal terms like `FPS`, `FOV`, `TNT`, `Minecraft`, `OK` plus a per-key **Ignore EN** toggle saved in `qa_ignores.json`), along with color-coded clickable placeholder chips and reason pills.
- **Batch Find & Replace** — Search across translated entries (with **Case** and **Accents** toggles), preview highlighted `before → after` diffs with per-row and **Select All / None** controls, and apply all changes with one-step **Undo (`Ctrl+Z`) / Redo (`Ctrl+Y`)**.
- **Clean Release ZIP Export & Icon Cropper** — Open **Export** from the Browser or Settings to customize the pack name, `pack.mcmeta` description, and `pack.png` icon (via file picker or drag-and-drop with an interactive square cropper that respects photo EXIF orientation and strips private EXIF/GPS metadata), then export a publish-ready `.zip` excluding working files (`flags.json`, `glossary.json`, `qa_ignores.json`, `ref_*.json`).
- **Standalone Vanilla Resource Pack Output** — Safely debounces and flushes saves into `resourcepacks/<Your-Pack>/`, automatically keeping `pack.mcmeta` in sync with your language name, region, RTL setting, and current Minecraft pack format.

## Keybinds

*(Rebindable under **Options → Controls → Key Binds → Live Translator**. While a game text box or sign editor is focused, hold **`Ctrl`** with any keybind to trigger it.)*

- **`K`** — Open the **Translation Browser**
- **`J`** — Translate target / item / button / label under cursor (or block/mob in crosshair)
- **`P`** — Toggle **UI Click-to-Translate Picker Mode**
- **`L`** — Toggle live **Translation Preview** ON/OFF

Inside the editor: **`Enter`** saves (and advances to the next key in the Browser), **`Shift+Enter`** inserts a new line, **`Ctrl+M`** toggles multi-line mode, **`Ctrl+Z` / `Ctrl+Y`** undo/redo edits, and **`Tab`** accepts the glossary suggestion.

## Output Structure

Your project is saved automatically inside `.minecraft/resourcepacks/<Pack-Folder>/`:

- `pack.mcmeta` — Registers your custom language in Minecraft's Language menu
- `pack.png` — Optional square pack icon created via the Export screen cropper
- `assets/<namespace>/lang/<code>.json` — Sorted UTF-8 language files (`minecraft` plus any translated mods)
- `exports/<Pack-Name>.zip` — Clean, publish-ready release ZIP archives (created via **Export**)
- `flags.json` — Bookmarked/flagged keys for review (excluded from release ZIPs)
- `glossary.json` — User-pinned canonical glossary terms (excluded from release ZIPs)
- `qa_ignores.json` — Per-key "Same as EN" QA ignore list (excluded from release ZIPs)

Mod configuration is stored in `.minecraft/config/livetranslator.json`.

## Building & Testing from Source

Requires **JDK 25**.

```bash
./gradlew build
```

This compiles the mod, runs the JUnit 5 unit test suite (`./gradlew test`), and places the built JAR in `build/libs/`.

## License

Licensed under the **GNU Lesser General Public License v3.0 or later (`LGPL-3.0-or-later`)**. See [LICENSE](LICENSE) for details.
