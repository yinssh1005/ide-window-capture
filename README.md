<p align="center"><b>English</b> | <a href="README.zh-CN.md">简体中文</a></p>

# IDE Window Capture - IntelliJ IDEA Plugin

[![JetBrains Plugins](https://img.shields.io/jetbrains/plugin/v/y.e.ide-window-capture.svg)](https://plugins.jetbrains.com/plugin/y.e.ide-window-capture)

## Description

**IDE Window Capture** is a practical plugin built for the IntelliJ Platform. It captures a screenshot of a specified
Tool Window and automatically saves it to the root directory of the current project.

Unlike ordinary screen capture tools, this plugin is optimized for *scrollable* content: it temporarily lays out the
scrollable view inside the tool window to its full content size before rendering, so you can grab an entire long
Terminal output or a fully expanded Project tree in a single shot — not just the part currently visible on screen.

## Features

- **Targeted capture**: enter a Tool Window **ID** (e.g. `Project`, `Terminal`, `Build`, `Version Control`) to capture
  that specific window.
- **Full-view capture**: automatically detects the `JScrollPane` and captures the entire scrollable view, regardless of
  the current scroll position.
- **Very long screenshots without OOM**: the image is rendered in chunks and streamed row-by-row to a PNG file, so
  memory usage depends only on the width, not the total height. Even a screenshot tens of thousands of pixels tall
  won't run out of memory.
- **Native HiDPI resolution**: rendering honors the screen scale factor, so on Retina displays the output is at 2×
  physical pixels — no blur.
- **Supports both AI Assistant views**: Chat and Agent are rendered with completely different technologies, and the
  plugin handles each one accordingly (see below).
- **Fast saving**: screenshot files are saved automatically to the project root as
  `screenshot_[WindowID]_[Timestamp].png` — no need to pick a path manually.
- **Smart feedback**: if the requested Tool Window is not found, the dialog lists all available IDs in the current IDE.

## About the AI Assistant Tool Window

The two modes of JetBrains AI Assistant use completely different underlying technologies:

|           | Rendering       | Component tree                         | Capture method               |
|-----------|-----------------|----------------------------------------|------------------------------|
| **Chat**  | Swing           | `JBScrollPane` → `ScrollableChatPanel` | Full-content long screenshot |
| **Agent** | Compose / Jewel | `ComposePanel` → `SkiaLayer`           | Visible area only            |

The Agent UI is drawn by the GPU onto its own Skia surface, so Swing's `printAll()` cannot obtain any pixels (the output
would be blank). The plugin therefore falls back to a screen grab for the Agent view.

When you enter the ID `AIAssistant`, the plugin asks whether you are in **Chat** or **Agent** mode. If you pick
**Agent**, please note:

- Only the **currently visible area** can be captured. Agent scrolling is managed internally by Compose and is
  invisible/untouchable from the Swing layer.
- Make sure the target area is **not obstructed by other windows** during the capture, or the obstructing window will
  be captured along with it.

All other tool windows (Project, Terminal, Build, etc.) are rendered with Swing and go through the full-content capture
path.

## Installation

### From JetBrains Marketplace

1. Open IntelliJ IDEA.
2. Go to `File` → `Settings` → `Plugins` (on macOS: `IntelliJ IDEA` → `Settings` → `Plugins`).
3. Open the `Marketplace` tab.
4. Search for **"Ide-Window-Capture"**.
5. Click `Install` and restart the IDE when prompted.

### Manual installation

1. Download the latest plugin ZIP from the [Releases](../../releases) page.
2. Open the `Plugins` settings page in IntelliJ IDEA.
3. Click the gear icon ⚙️ and choose `Install Plugin from Disk...`.
4. Select the downloaded ZIP file and confirm.
5. Restart the IDE.

## Usage

1. Open the **`Tools`** menu in the IDE menu bar.
2. Click **`Capture Tool Window Screenshot`**.
3. In the dialog, enter the Tool Window **ID** you want to capture (note: the ID, not the display name).
    - For example, enter `Project` to capture the project tree.
    - For example, enter `Terminal` to capture the terminal.
    - If you mistype it, the dialog will list all IDs currently available.
4. If you entered `AIAssistant`, choose between Chat and Agent.
5. When the capture finishes, a notification shows the save path. The file is saved as PNG in the project root.

### Known limitations

- A single screenshot is capped at 200,000 logical pixels in height; anything beyond that is truncated.
- The width follows the tool window's **current** width, so widening or narrowing the panel produces different widths
  and different line-wrapping.
- The Agent view supports visible-area capture only (reasons above).

## Requirements

- **IDE**: IntelliJ Platform 2025.2 (build 252.25557) or newer — e.g. IntelliJ IDEA, PyCharm, WebStorm, Android Studio.
- **Java**: the JBR 21+ bundled with the IDE (no separate installation needed).

## Development

### Building from source

Requires JDK 21+:

```bash
./gradlew buildPlugin      # package; output in build/distributions/
./gradlew runIde           # launch a sandbox IDE with the plugin
./gradlew test             # run unit tests
./gradlew verifyPlugin     # run the IntelliJ Plugin Verifier
```

### Code structure

- `CaptureToolWindowAction.kt` — all the capture logic: the Swing full-content path and the Compose screen-grab path.
- `StreamingPngWriter.kt` — a hand-written streaming PNG encoder. `ImageIO`'s built-in `PNGImageWriter` supports no
  incremental writing mode (`canWriteSequence` / `canReplacePixels` / `canWriteEmpty` are all `false`), so pixels
  cannot be rendered and flushed to disk incrementally — hence the custom implementation.

## License

This project is open-sourced under the [MIT License](LICENSE).

---

*Developed by Ethan with the goal of boosting development collaboration and documentation productivity.*
