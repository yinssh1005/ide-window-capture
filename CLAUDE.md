# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

IntelliJ Platform plugin (Kotlin) that screenshots a named Tool Window and writes the PNG to the project root. Its
distinguishing feature over a normal screen capture is *full-content* capture: it renders the entire scrollable view,
not just the visible viewport.

## Commands

```bash
./gradlew buildPlugin      # distributable ZIP -> build/distributions/
./gradlew runIde           # sandbox IDE with the plugin (also: .run/Run IDE with Plugin.run.xml)
./gradlew verifyPlugin     # IntelliJ Plugin Verifier against recommended() IDEs
./gradlew build            # compile + verify plugin.xml
```

Tests live in `src/test/kotlin` and run with `./gradlew test --tests "<FQN>"`. JUnit 4 is pulled in explicitly
(`testImplementation("junit:junit:4.13.2")`) because the Platform test framework dependency alone does not put it on the
test compile classpath.

## Toolchain constraints

- JVM target 21 (both Java and Kotlin) — building requires JDK 21+.
- Target platform is `intellijIdea("2025.3.3")` with `sinceBuild = "252.25557"`. Note the README claims 2021.1/Java 11
  support; that is stale — the build config is authoritative.
- Gradle configuration cache and build cache are both enabled in `gradle.properties`. Configuration-cache-incompatible
  Gradle code will fail the build rather than warn.
- The plugin declares `<depends>com.intellij.modules.compose</depends>` and pulls `composeUI()`. Nothing in the current
  source uses Compose; removing both would broaden IDE compatibility, but they must be removed together (plugin.xml
  dependency + Gradle dependency).

## Architecture

Two files in `src/main/kotlin/y/e/ide_window_capture/`:

- `CaptureToolWindowAction.kt` — the whole action, registered in `src/main/resources/META-INF/plugin.xml` as a
  `ToolsMenu` action.
- `StreamingPngWriter.kt` — a hand-written PNG encoder (see below).

Capture flow:

1. `actionPerformed` prompts for a Tool Window **ID** (not display name) via `Messages.showInputDialog`, resolves it
   through `ToolWindowManager`, and lists all valid IDs in the error if unresolved.
2. If the ID is `AIAssistant`, a second dialog asks Chat vs Agent — those two are rendered by completely different
   stacks (see below).
3. If hidden, `toolWindow.show { ... }` defers capture into the callback — the component has no valid size until shown.
4. `performCapture` computes the output path first, then dispatches; every failure path deletes the file, since the
   Swing path streams and can leave a partial PNG.

### Swing path (everything except AI Assistant's Agent view)

`captureToPng` → `findMainScrollPane` does a depth-first search for the *first* `JScrollPane`; if found, the scroll
pane's **viewport view** is captured in full via `captureScrollableViewToPng`, otherwise `captureVisibleComponent` grabs
the root's visible bounds.

`captureScrollableViewToPng` is the non-obvious part:

- To make Swing report the true content height it temporarily resizes the live view to
  `(targetWidth, Int.MAX_VALUE / 4)` and calls `doLayout()` to force a `preferredSize` recompute, then resizes to the
  real content size. The `finally` block restores the view's original `size` and `preferredSize` and re-lays it out —
  **this restoration is mandatory**; skipping it leaves the user's tool window visually broken. Any change here must
  keep the mutate/render/restore structure intact.
- Width tracks the tool window's current viewport width (or content preferred width, whichever the `Scrollable` contract
  calls for); height is content-driven and capped at `MAX_SCROLL_HEIGHT` (200,000 logical px).
- HiDPI is handled explicitly: `JBUIScale.sysScale(gc)` gives the factor, tiles are plain `BufferedImage`s at physical
  pixel size, and the `Graphics2D` gets `setClip` (device coords, before scaling) → `scale` → `translate`. Output PNG
  dimensions are physical pixels.
- Rendering is tiled at `RENDER_CHUNK_HEIGHT` (4000 physical rows) and **streamed row-by-row to disk** through
  `StreamingPngWriter`. Peak memory is `pixelWidth × 4000 × 4 bytes × 2`, independent of total height. Do not
  reintroduce a full-size `BufferedImage` here — at the height cap on a 2x display that is >1 GB.

`StreamingPngWriter` exists because `ImageIO`'s `PNGImageWriter` reports `false` for all three incremental modes
(`canWriteSequence`, `canReplacePixels`, `canWriteEmpty`). It emits 8-bit truecolor RGB with the Up filter, one IDAT
chunk per deflate flush. `StreamingPngWriterTest` round-trips it against `ImageIO.read` pixel-for-pixel.

### Compose path (AI Assistant Agent view)

Agent mode is Jewel/Compose: `Wrapper > JewelComposePanelWrapper > androidx.compose.ui.awt.ComposePanel > SkiaLayer`.
`SkiaLayer.paint(Graphics)` **ignores the Graphics it is given** — it only calls `redrawer.needRender()` — so `printAll`
yields a blank image. There is no Swing-side fix.

`captureComposeView` therefore locates the `ComposePanel` by class name (reflection, no hard Compose dependency), calls
`renderImmediately()` reflectively to force a frame, and screen-grabs its on-screen bounds with
`Robot.createMultiResolutionScreenCapture`, picking the largest resolution variant so Retina output is full-res. Limits:
visible area only (Compose's `LazyColumn` scroll state is invisible to Swing), and the window must be unobstructed.

Chat mode is plain Swing (`JBScrollPane > ScrollableChatPanel`) and goes through the Swing path unchanged. No bundled
IDE tool window uses Compose as of 2026.2 — Project, Terminal, Build and friends are all Swing.

All Swing mutation happens on the EDT (action callbacks already run there) — keep it that way.

## Conventions

- User-facing dialog strings are in Simplified Chinese; code comments are Chinese. Match this when editing.
- Output filename format: `screenshot_<ToolWindowId with spaces as underscores>_<epochMillis>.png` in
  `project.basePath`.
