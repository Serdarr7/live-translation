# Live Translation

A client-side Fabric mod available on [Modrinth](https://modrinth.com/mod/live-translation).

This mod allows you to translate Minecraft and your installed mods into any language directly in-game. It saves your work as a standard resource pack, meaning that players using your finished translation don't need to have this mod installed.

Simply point at a block or mob, hover over an item, button, or tooltip, then press **`J`** to translate it instantly. In any menu, press **`P`** to highlight text, then click directly on the text you want to edit. Press **`L`** at any time to toggle your translations on or off without reloading resource packs. Language files from other installed mods are detected automatically alongside vanilla Minecraft.

Press **`K`** to open the browser, where you can track progress and manage your keys. You can filter by mod, category, or status (`Untranslated`, `Flagged`, or `Issues`) and search for specific languages or key names, with the option of matching accents. Reference languages are displayed alongside the editor, allowing you to compare translations and copy any line by clicking on it. The mod uses your current Minecraft language by default, and you can add more built-in languages per project in **Settings**, or load custom reference files.

Your project is automatically saved in your `resourcepacks` folder and the `pack.mcmeta` file is updated with your language name, region, and right-to-left setting. On the **Export** screen, you can edit the pack name and description, and crop a `pack.png` icon using the file picker or drag-and-drop. You can also create a clean `.zip` file without working files such as flags, glossary data, or custom references.

## Keybinds

*(Rebindable under **Options → Controls → Key Binds → Live Translator**. Hold **`Ctrl`** while a text field or sign editor is focused.)*

- **`K`** — Open the Translation Browser
- **`J`** — Translate the block/mob you're looking at, or the item/button/tooltip under your cursor
- **`P`** — Toggle UI Click-to-Translate Picker mode (`P` or `ESC` to exit)
- **`L`** — Toggle live translation preview ON/OFF

Inside the editor: **`Enter`** saves (and advances in the Browser), **`Shift+Enter`** inserts a new line, **`Ctrl+M`** toggles multi-line mode, **`Ctrl+Z` / `Ctrl+Y`** undo/redo edits, and **`Tab`** accepts a glossary suggestion.

## Output Structure

Your project is saved automatically inside `.minecraft/resourcepacks/<Pack-Folder>/`:

- `pack.mcmeta` — Registers your custom language in Minecraft's Language menu
- `pack.png` — Optional square pack icon created via the Export screen cropper
- `assets/<namespace>/lang/<code>.json` — Sorted UTF-8 language files (`minecraft` plus any translated mods)
- `exports/<Pack-Name>.zip` — Clean, publish-ready release ZIP archives (created via **Export**)
- `flags.json`, `glossary.json`, `qa_ignores.json` — Working files excluded from exported release ZIPs

Mod configuration is stored in `.minecraft/config/livetranslator.json`.

## Building & Testing from Source

Requires **JDK 25**.

```bash
./gradlew build
```

This compiles the mod, runs the JUnit 5 test suite (`./gradlew test`), and outputs the built JAR in `build/libs/`.

## License

Licensed under the **GNU Lesser General Public License v3.0 or later (`LGPL-3.0-or-later`)**. See [LICENSE](LICENSE) for details.
