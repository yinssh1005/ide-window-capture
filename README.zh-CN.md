<p align="center"><a href="README.md">English</a> | <b>简体中文</b></p>

# IDE Window Capture - IntelliJ IDEA 插件

[![JetBrains Plugins](https://img.shields.io/jetbrains/plugin/v/y.e.ide-window-capture.svg)](https://plugins.jetbrains.com/plugin/y.e.ide-window-capture)

## 简介

**IDE Window Capture** 是一款专为 IntelliJ Platform 开发的实用插件。它能够帮助开发者快速截取指定 Tool
Window（工具窗口）的屏幕截图，并自动将其保存至当前项目的根目录下。

与普通截屏工具不同，该插件特别优化了对滚动内容的支持：它会把工具窗口内的滚动视图临时布局到完整内容尺寸再渲染，因此能一次拿到超长的
Terminal 输出或完全展开的 Project 树，而不只是当前可见的那一屏。

## 主要功能

- **精准截屏**：通过输入 Tool Window 的 ID（如 `Project`、`Terminal`、`Build`、`Version Control` 等）进行定向截屏。
- **全视图捕获**：自动识别 `JScrollPane` 并截取完整的滚动视图内容，不受当前滚动位置限制。
- **超长截图不爆内存**：图像分块渲染后逐行流式写入 PNG，内存占用只与宽度有关，与总高度无关。几万像素高的长图也不会 OOM。
- **HiDPI 原生分辨率**：按屏幕缩放比例渲染，Retina 屏上输出的是 2 倍物理像素，不会糊。
- **支持 AI Assistant 的两种视图**：Chat 与 Agent 使用完全不同的渲染技术，插件会分别处理（详见下节）。
- **快速保存**：截屏文件以 `screenshot_[WindowID]_[Timestamp].png` 格式自动保存到项目根目录，无需手动选择路径。
- **智能提示**：当找不到指定的 Tool Window 时，会列出当前 IDE 中所有可用的 ID 供参考。

## 关于 AI Assistant 工具窗口

JetBrains AI Assistant 的两种模式底层完全不同：

|           | 渲染技术        | 组件树                                 | 截图方式       |
|-----------|-----------------|----------------------------------------|----------------|
| **Chat**  | Swing           | `JBScrollPane` → `ScrollableChatPanel` | 全内容长截图   |
| **Agent** | Compose / Jewel | `ComposePanel` → `SkiaLayer`           | 仅当前可见区域 |

Agent 模式的界面由 GPU 直接绘制到独立的 Skia surface 上，Swing 的 `printAll()` 拿不到任何像素（截出来是空白）。因此插件对
Agent 视图改用屏幕抓取。

当你输入的 ID 是 `AIAssistant` 时，插件会弹窗让你选择当前是 Chat 还是 Agent。选择 **Agent** 时请注意：

- 只能截到 **当前可见区域**。Agent 的滚动由 Compose 内部管理，Swing 层无法感知或控制。
- 截图期间请 **保证该区域没有被其他窗口遮挡**，否则遮挡物会被一起拍进去。

其余工具窗口（Project、Terminal、Build 等）目前均为 Swing 渲染，走全内容截图路径。

## 安装指南

### 从 JetBrains Marketplace 安装

1. 打开 IntelliJ IDEA。
2. 进入 `File` → `Settings` → `Plugins`（macOS 为 `IntelliJ IDEA` → `Settings` → `Plugins`）。
3. 点击 `Marketplace` 标签页。
4. 搜索 **"Ide-Window-Capture"**。
5. 点击 `Install` 并根据提示重启 IDE。

### 手动安装

1. 从 [Releases](../../releases) 页面下载最新的插件 ZIP 文件。
2. 打开 IntelliJ IDEA 的 `Plugins` 设置页面。
3. 点击齿轮图标 ⚙️，选择 `Install Plugin from Disk...`。
4. 选择下载的 ZIP 文件并确认。
5. 重启 IDE。

## 使用方法

1. 在 IDE 顶部菜单栏中找到 **`Tools`（工具）** 菜单。
2. 点击 **`Capture Tool Window Screenshot`**。
3. 在弹出的对话框中输入要截取的 Tool Window **ID**（注意是 ID，不是界面上的显示名）。
    - 例如：输入 `Project` 截取项目结构树。
    - 例如：输入 `Terminal` 截取终端内容。
    - 输错时对话框会列出当前所有可用 ID。
4. 如果输入的是 `AIAssistant`，再选择 Chat 或 Agent。
5. 截图完成后会弹出提示显示保存路径。文件以 PNG 格式保存在项目根目录下。

### 已知限制

- 单张截图的最大高度为 200,000 逻辑像素，超出部分会被截断。
- 截图宽度跟随工具窗口 **当前**宽度，因此把面板拖宽或拖窄会得到不同宽度、不同换行位置的图。
- Agent 视图仅支持可见区域截图（原因见上文）。

## 运行环境要求

- **IDE**：基于 IntelliJ Platform 2025.2（build 252.25557）或更高版本的 IDE，如 IntelliJ IDEA、PyCharm、WebStorm、Android
  Studio 等。
- **Java**：IDE 自带的 JBR 21+（无需单独安装）。

## 开发者相关

### 从源码构建

需要 JDK 21+：

```bash
./gradlew buildPlugin      # 打包，产物在 build/distributions/
./gradlew runIde           # 启动带插件的沙箱 IDE
./gradlew test             # 运行单元测试
./gradlew verifyPlugin     # 运行 IntelliJ Plugin Verifier
```

### 代码结构

- `CaptureToolWindowAction.kt` —— 全部截图逻辑：Swing 全内容路径与 Compose 屏幕抓取路径。
- `StreamingPngWriter.kt` —— 手写的流式 PNG 编码器。`ImageIO` 自带的 `PNGImageWriter` 不支持任何增量写入模式（
  `canWriteSequence` / `canReplacePixels` / `canWriteEmpty` 全为 `false`），无法边渲染边落盘，因此自行实现。

## 许可证

本项目采用 [MIT 许可证](LICENSE) 进行开源。

---

*由 Ethan 开发，旨在提升开发协作与文档编写效率。*
