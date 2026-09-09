# IDE Window Capture - IntelliJ IDEA Plugin

[![JetBrains Plugins](https://img.shields.io/jetbrains/plugin/v/y.e.ide-window-capture.svg)](https://plugins.jetbrains.com/plugin/y.e.ide-window-capture)

## 简介 (Description)

**IDE Window Capture** 是一款专为 IntelliJ Platform 开发的实用插件。它能够帮助开发者快速截取指定 Tool Window（工具窗口）的屏幕截图，并自动将其保存至当前项目的根目录下。

与其他普通截屏工具不同，该插件特别优化了对滚动内容的支持，能够尝试捕获完整的视图内容（如超长的 Terminal 输出或完整的 Project 树），而不仅仅是当前可见的部分。

## 主要功能 (Features)

- **精准截屏**：通过输入 Tool Window 的 ID（如 `Project`, `Terminal`, `Build`, `Version Control` 等）进行定向截屏。
- **全视图捕获**：支持自动识别 `JScrollPane` 并尝试截取完整的滚动视图内容。
- **快速保存**：截屏文件以 `screenshot_[WindowName]_[Timestamp].png` 格式自动保存到项目根目录，无需手动选择路径。
- **智能提示**：当找不到指定的 Tool Window 时，会列出当前 IDE 中所有可用的 ID 供参考。

## 安装指南 (Installation)

### 从 JetBrains Marketplace 安装

1. 打开 IntelliJ IDEA。
2. 进入 `File` → `Settings` → `Plugins` (macOS 系统为 `IntelliJ IDEA` → `Settings` → `Plugins`)。
3. 点击 `Marketplace` 标签页。
4. 搜索 **"Ide-Window-Capture"**。
5. 点击 `Install` 并根据提示重启 IDE。

### 手动安装

1. 从 [Releases](../../releases) 页面下载最新的插件 ZIP 文件。
2. 打开 IntelliJ IDEA 的 `Plugins` 设置页面。
3. 点击齿轮图标 ⚙️，选择 `Install Plugin from Disk...`。
4. 选择下载的 ZIP 文件并确认。
5. 重启 IDE。

## 使用方法 (Usage)

1. 在 IDE 顶部菜单栏中找到 **`Tools` (工具)** 菜单。
2. 点击菜单底部的 **`Capture Tool Window Screenshot`**。
3. 在弹出的对话框中输入你想要截取的 Tool Window 名称。
   - 例如：输入 `Project` 截取项目结构树。
   - 例如：输入 `Terminal` 截取终端内容。
4. 截图完成后，IDE 会弹出提示显示保存的文件路径。截图将以 PNG 格式保存在项目根目录下。

## 运行环境要求 (Requirements)

- **IDE**: IntelliJ IDEA 2021.1 或更高版本（或其它基于 IntelliJ Platform 的 IDE，如 PyCharm, WebStorm, Android Studio 等）。
- **Java**: Java 11 或更高版本。

## 开发者相关 (Development)

### 从源码构建 (Building from Source)

如果你想自行编译此项目，请确保已安装 JDK 17+，然后在项目根目录下运行：

```bash
./gradlew buildPlugin
```

编译生成的安装包位于 `build/distributions/` 目录下。

## 许可证 (License)

本项目采用 [MIT 许可证](LICENSE) 进行开源。

---

*由 Ethan 开发，旨在提升开发协作与文档编写效率。*
