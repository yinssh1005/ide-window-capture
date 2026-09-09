# AGENTS.md

本文件向 AI 编程助手提供本仓库的工作规则、技术栈与目录约定。修改代码前请先阅读本文与 `.zhente/memory.md`。

## 项目概述

`ide-window-capture` 是一个 IntelliJ Platform 插件（Kotlin）。它按 Tool Window **ID**（如 `Project`、`Terminal`、`Build`、
`AIAssistant`）截图，并把 PNG 保存到当前项目根目录。
与普通截屏的区别在于 **全内容截图**：会把滚动视图临时布局到完整内容尺寸再渲染，一次拿到完整长图（如超长 Terminal 输出、完全展开的
Project 树）。

## 常用命令

```bash
./gradlew buildPlugin      # 打包可分发 ZIP → build/distributions/
./gradlew runIde           # 启动带插件的沙箱 IDE（也可用 .run/ 里的 Run Configuration）
./gradlew test             # 跑全部单元测试；单跑 ./gradlew test --tests "<FQN>"
./gradlew verifyPlugin     # IntelliJ Plugin Verifier（recommended() IDEs）
./gradlew build            # 编译 + 校验 plugin.xml
```

## 技术栈与工具链约束

- 语言：Kotlin（编译目标 JVM 21，Java 也锁定 21）；构建 JDK 需 21+。
- Gradle 插件：`org.jetbrains.kotlin.jvm` 2.1.20、`org.jetbrains.intellij.platform` 2.10.2、
  `org.jetbrains.kotlin.plugin.compose` 2.1.20。
- 目标平台：`intellijIdea("2025.3.3")`，`sinceBuild = "252.25557"`（构建配置是权威，别信文档里的旧说法）。
- `gradle.properties` 已开启 **configuration cache** 与 **build cache**；不兼容的写法会直接构建失败。
- 测试：JUnit 4（`testImplementation("junit:junit:4.13.2")`，需显式引入，Platform 测试框架不会自动带）。
- 声明了 `<depends>com.intellij.modules.compose</depends>` 且引入 `composeUI()`，但当前源码并未用 Compose（Agent
  路径靠反射）。若要扩大兼容性，`plugin.xml` 依赖与 Gradle 依赖必须 **成对移除**。

## 目录约定

- 源码：`src/main/kotlin/y/e/ide_window_capture/`，目前只有两个文件：
    - `CaptureToolWindowAction.kt` —— 全部截图逻辑（Swing 全内容路径 + Compose 屏幕抓取路径）。
    - `StreamingPngWriter.kt` —— 手写的流式 PNG 编码器。
- 插件声明：`src/main/resources/META-INF/plugin.xml`（action 注册在 `ToolsMenu`，anchor="last"）。
- 图标：`src/main/resources/META-INF/pluginIcon.svg`。
- 测试：`src/test/kotlin/y/e/ide_window_capture/StreamingPngWriterTest.kt`。
- 输出文件：`screenshot_<WindowID空格转下划线>_<epochMillis>.png`，位于 `project.basePath`。
- `.run/` 提供 `runIde` 的 Gradle Run Configuration；`temp_jar/` 目前为空目录。

## 架构要点与改动红线

截图流程（`CaptureToolWindowAction`）：

1. `actionPerformed` 用 `Messages.showInputDialog` 索取 Tool Window **ID**（不是显示名），经 `ToolWindowManager`
   解析；找不到时在错误框列出全部可用 ID。
2. 输入 `AIAssistant` 时二次询问 Chat / Agent（二者渲染栈完全不同）。
3. 若 Tool Window 隐藏，`toolWindow.show { … }` 回调里才截图（组件在显示前没有有效尺寸）。
4. `performCapture` 先算输出路径再分发； **任何失败路径都必须删除输出文件**（Swing 路径是流式写盘，可能残留半张 PNG）。

### Swing 路径（Chat 及所有普通 Tool Window）

- `findMainScrollPane` 深度优先找第一个 `JScrollPane`；找到则对 viewport view 全内容截图，否则回退到根组件可见区域。
- `captureScrollableViewToPng` 的 **mutate → 渲染 → restore** 三段结构不可破坏：
    - 先把 view 调到 `(targetWidth, Int.MAX_VALUE / 4)` 并 `doLayout()`，逼出真实 preferredHeight；高度上限
      `MAX_SCROLL_HEIGHT = 200_000` 逻辑像素。
    - 再把 view 调到完整内容尺寸后 `printAll`； **`finally` 中必须恢复原 size/preferredSize 并重新 layout**，否则用户工具窗口视觉损坏。
- HiDPI：用 `JBUIScale.sysScale(gc)` 取缩放，tile 是物理像素的普通 `BufferedImage`，`Graphics2D` 先 `setClip`（设备坐标）再
  `scale`/`translate`；PNG 输出为物理像素。
- 内存红线：分块渲染 `RENDER_CHUNK_HEIGHT = 4000` 物理行后 **逐行流式写盘**，峰值内存 ≈ 物理宽 × 4000 × 4B × 2，与总高无关。
  **严禁**改回先凑整张 `BufferedImage` 再落盘（触顶高度 × 2x 屏时 >1 GB 必 OOM）。
- `StreamingPngWriter`：8bit truecolor RGB、Up 过滤器、每个 deflate flush 一个 IDAT chunk；因为 `ImageIO` 的
  `PNGImageWriter` 三种增量写入能力全为 `false`。测试用 `ImageIO.read` 做逐像素 round-trip。

### Compose 路径（AI Assistant Agent 视图）

- Agent 是 Jewel/Compose：`SkiaLayer.paint(Graphics)` 忽略传入 Graphics，只触发 `redrawer.needRender()`，所以 `printAll`
  全空白，无 Swing 侧修复方案。
- `captureComposeView` 按类名（反射，无硬依赖）定位 `androidx.compose.ui.awt.ComposePanel`，反射调 `renderImmediately()`，再用
  `Robot.createMultiResolutionScreenCapture` 做屏幕抓取，取面积最大的 resolution variant 保证 Retina 全分辨率。
- 局限：只能截 **当前可见区域**；截图期间目标区域不能被遮挡。Chat 模式仍是 Swing，走普通路径。
- 所有 Swing 改动必须保持在 EDT 上（action 回调本来就在 EDT）。

## 协作规范

- 用户可见对话框文案用简体中文；代码注释用中文。编辑时保持一致。
- 改动前先用工具确认文件内容，不臆测。
- 涉及架构、重要决策或未完成事项时，同步更新 `.zhente/memory.md`。
