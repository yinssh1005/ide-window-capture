package y.e.ide_window_capture

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.scale.JBUIScale
import com.intellij.util.ui.ImageUtil
import java.awt.*
import java.awt.image.BufferedImage
import java.io.File
import java.io.FileOutputStream
import javax.imageio.ImageIO
import javax.swing.JComponent
import javax.swing.JScrollPane
import javax.swing.JViewport
import javax.swing.Scrollable
import kotlin.math.ceil

/** AI Assistant 工具窗口的 ID（见 intellij.ml.llm.chat.jar）。 */
private const val AI_ASSISTANT_TOOL_WINDOW_ID = "AIAssistant"

/** Agent 模式下 AI Assistant 用 Jewel/Compose 渲染，根组件是它。 */
private const val COMPOSE_PANEL_CLASS = "androidx.compose.ui.awt.ComposePanel"

/**
 * 滚动视图的最大截取高度（逻辑像素）。
 *
 * 这里限制的是布局耗时与产物体积，不再是内存 —— 流式写出后内存峰值只与
 * 宽度和分块高度有关，跟总高度无关。
 */
private const val MAX_SCROLL_HEIGHT = 200_000

/** 分块渲染的高度（物理像素）。决定内存峰值：宽 × 该值 × 4 字节 × 2（tile + 行缓冲）。 */
private const val RENDER_CHUNK_HEIGHT = 4000

/**
 * AI Assistant 的两种渲染方式：
 * - [CHAT]  纯 Swing（JBScrollPane + ScrollableChatPanel），可以 printAll 出完整长图。
 * - [AGENT] Compose/Jewel（ComposePanel -> SkiaLayer），SkiaLayer.paint(Graphics) 会忽略传入的
 *           Graphics，只通知 GPU 重绘自己的 surface，所以 printAll 拿不到任何像素，只能屏幕抓取。
 */
private enum class AiAssistantMode { CHAT, AGENT }

/** 截图失败时带上可以直接展示给用户的原因。 */
private class CaptureException(message: String) : RuntimeException(message)

class CaptureToolWindowAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project: Project = e.project ?: return

        // 1. 弹出对话框询问 Tool Window 的名称
        val toolWindowName = Messages.showInputDialog(
            project,
            "请输入要截取的 Tool Window 名称 (例如: Project, Terminal, Build):",
            "截取 Tool Window 截屏",
            Messages.getQuestionIcon()
        ) ?: return

        if (toolWindowName.isBlank()) {
            Messages.showErrorDialog(project, "Tool Window 名称不能为空", "错误")
            return
        }

        // 2. 找到 Tool Window
        val toolWindowManager = ToolWindowManager.getInstance(project)
        val toolWindow = toolWindowManager.getToolWindow(toolWindowName)

        if (toolWindow == null) {
            val availableIds = toolWindowManager.toolWindowIds.joinToString(", ")
            Messages.showErrorDialog(
                project,
                "找不到名为 '$toolWindowName' 的 Tool Window。\n可用 ID 包括: $availableIds",
                "错误"
            )
            return
        }

        // 3. AI Assistant 的 Chat / Agent 用的是两套完全不同的组件树，先问清楚
        val mode = if (toolWindowName.equals(AI_ASSISTANT_TOOL_WINDOW_ID, ignoreCase = true)) {
            askAiAssistantMode(project) ?: return
        } else {
            null
        }

        // 4. 确保 Tool Window 是可见的
        if (!toolWindow.isVisible) {
            toolWindow.show {
                // 在显示后进行截图
                performCapture(project, toolWindowName, toolWindow.component, mode)
            }
        } else {
            performCapture(project, toolWindowName, toolWindow.component, mode)
        }
    }

    private fun askAiAssistantMode(project: Project): AiAssistantMode? {
        val choice = Messages.showDialog(
            project,
            "AI Assistant 的 Chat 与 Agent 使用不同的渲染方式，请选择当前视图：\n\n" +
                    "· Chat：Swing 渲染，可截取完整滚动内容。\n" +
                    "· Agent：Compose 渲染，只能截取当前可见区域（屏幕抓取，需保证窗口未被遮挡）。",
            "选择 AI Assistant 视图",
            arrayOf("Chat", "Agent", "取消"),
            0,
            Messages.getQuestionIcon()
        )
        return when (choice) {
            0 -> AiAssistantMode.CHAT
            1 -> AiAssistantMode.AGENT
            else -> null
        }
    }

    private fun performCapture(
        project: Project,
        toolWindowName: String,
        component: JComponent,
        mode: AiAssistantMode?,
    ) {
        val projectRoot = project.basePath ?: return
        val fileName = "screenshot_${toolWindowName.replace(" ", "_")}_${System.currentTimeMillis()}.png"
        val outputFile = File(projectRoot, fileName)

        try {
            when (mode) {
                AiAssistantMode.AGENT -> writePng(captureComposeView(component), outputFile)
                else -> captureToPng(component, outputFile)
            }
        } catch (ex: CaptureException) {
            outputFile.delete()
            Messages.showErrorDialog(project, ex.message ?: "截屏失败", "错误")
            return
        } catch (ex: Exception) {
            // 流式写出时可能已经产生了半张图，别留在项目根目录里
            outputFile.delete()
            Messages.showErrorDialog(project, "保存截屏失败: ${ex.message}", "错误")
            return
        }

        Messages.showInfoMessage(project, "截屏已保存至: ${outputFile.absolutePath}", "成功")
    }

    // ---------------------------------------------------------------------
    // Chat / 普通 Tool Window：Swing 渲染
    // ---------------------------------------------------------------------

    private fun captureToPng(component: JComponent, outputFile: File) {
        val scrollPane = findMainScrollPane(component)
        val view = scrollPane?.viewport?.view as? JComponent

        // 优先：如果存在滚动视图，直接截取“视图全内容”，而不是截 scrollPane/根组件
        if (scrollPane != null && view != null) {
            captureScrollableViewToPng(view, outputFile)
            return
        }

        // 否则：退回截取当前组件（可见区域）
        val image = captureVisibleComponent(component)
            ?: throw CaptureException("无法截取该 Tool Window，因为它的尺寸无效 (0x0)")
        writePng(image, outputFile)
    }

    /**
     * 把滚动视图的完整内容分块渲染并**逐行流式写入 PNG**。
     *
     * 之前的实现会先分配一整张目标尺寸的 BufferedImage 再落盘，分块渲染只减小了单个 tile，
     * 拦不住最终那次大分配：触顶时（200000 逻辑高 × 2x HiDPI × 800 物理宽）约 1.28 GB，必 OOM。
     * 现在内存峰值只有 `物理宽 × RENDER_CHUNK_HEIGHT × 4 字节 × 2`，与总高度无关。
     */
    private fun captureScrollableViewToPng(view: JComponent, outputFile: File) {
        // 某些组件（如可换行的文本）需要先固定宽度，才能计算出完整高度
        val oldSize = view.size
        val oldPreferred = view.preferredSize

        try {
            val parent = view.parent
            val viewportWidth = (parent as? JViewport)?.extentSize?.width ?: view.width
            val basePreferred = view.preferredSize

            val targetWidth = when {
                viewportWidth > 0 && view is Scrollable && view.scrollableTracksViewportWidth -> viewportWidth
                viewportWidth > 0 -> maxOf(basePreferred.width, viewportWidth)
                else -> basePreferred.width
            }

            if (targetWidth <= 0) throw CaptureException("无法确定截取宽度，该视图尚未完成布局")

            // 先用“合理宽度 + 超大高度”让组件计算出真实 preferredHeight
            view.setSize(Dimension(targetWidth, Int.MAX_VALUE / 4))
            view.doLayout()
            var targetHeight = view.preferredSize.height
            if (targetHeight <= 0) throw CaptureException("无法确定截取高度，该视图内容为空")
            if (targetHeight > MAX_SCROLL_HEIGHT) targetHeight = MAX_SCROLL_HEIGHT

            // 关键：把 view 临时调整到“完整内容尺寸”，再 printAll
            view.setSize(Dimension(targetWidth, targetHeight))
            view.preferredSize = Dimension(targetWidth, targetHeight)
            view.doLayout()

            // HiDPI：按屏幕缩放渲染到物理像素，PNG 尺寸也用物理像素
            val scale = JBUIScale.sysScale(view.graphicsConfiguration).toDouble().takeIf { it > 0 } ?: 1.0
            val pixelWidth = ceil(targetWidth * scale).toInt()
            val pixelHeight = ceil(targetHeight * scale).toInt()

            FileOutputStream(outputFile).use { output ->
                StreamingPngWriter(output, pixelWidth, pixelHeight).use { png ->
                    val rowBuffer = IntArray(pixelWidth * RENDER_CHUNK_HEIGHT)
                    var y = 0
                    while (y < pixelHeight) {
                        val rows = minOf(RENDER_CHUNK_HEIGHT, pixelHeight - y)
                        val tile = BufferedImage(pixelWidth, rows, BufferedImage.TYPE_INT_RGB)
                        val g = tile.createGraphics()
                        try {
                            // clip 在缩放前设置，因此是物理像素坐标
                            g.setClip(0, 0, pixelWidth, rows)
                            g.scale(scale, scale)
                            g.translate(0.0, -y / scale)
                            view.printAll(g)
                        } finally {
                            g.dispose()
                        }
                        tile.getRGB(0, 0, pixelWidth, rows, rowBuffer, 0, pixelWidth)
                        for (row in 0 until rows) {
                            png.writeRow(rowBuffer, row * pixelWidth)
                        }
                        y += rows
                    }
                }
            }
        } finally {
            view.size = oldSize
            view.preferredSize = oldPreferred
            view.doLayout()
        }
    }

    private fun captureVisibleComponent(component: JComponent): BufferedImage? {
        val width = component.width
        val height = component.height
        if (width <= 0 || height <= 0) return null

        val image = ImageUtil.createImage(component.graphicsConfiguration, width, height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        try {
            component.printAll(g)
        } catch (t: Throwable) {
            val fallback = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
            val fg = fallback.createGraphics()
            try {
                component.printAll(fg)
            } finally {
                fg.dispose()
            }
            return fallback
        } finally {
            g.dispose()
        }
        return ImageUtil.toBufferedImage(image)
    }

    private fun findMainScrollPane(c: Component): JScrollPane? {
        if (c is JScrollPane) return c
        if (c is Container) {
            for (child in c.components) {
                val found = findMainScrollPane(child)
                if (found != null) return found
            }
        }
        return null
    }

    // ---------------------------------------------------------------------
    // Agent（Compose）模式：只能走屏幕抓取
    // ---------------------------------------------------------------------

    /**
     * 定位组件树里的 ComposePanel 并用 [Robot] 抓取它在屏幕上的区域。
     *
     * 不能用 printAll：Compose 的 SkiaLayer.paint(Graphics) 只会调用 redrawer.needRender()，
     * 完全忽略传入的 Graphics，画出来是空白。Compose 的内容是合成到窗口上的，所以屏幕抓取有效。
     *
     * 代价：只能拿到可见区域。Agent 视图的滚动由 Compose 的 LazyColumn 管理，Swing 层看不到
     * 也控制不了滚动位置，无法像 Chat 模式那样拼出完整长图。
     */
    private fun captureComposeView(root: JComponent): BufferedImage {
        if (GraphicsEnvironment.isHeadless()) {
            throw CaptureException("当前环境不支持屏幕抓取 (headless)")
        }

        val target = findComposePanel(root)
            ?: throw CaptureException(
                "在该 Tool Window 中没有找到 Compose 组件 (ComposePanel)。\n" +
                        "当前显示的可能并不是 Agent 视图，请重试并选择 \"Chat\"。"
            )

        if (!target.isShowing) {
            throw CaptureException("Agent 视图当前不可见，无法进行屏幕抓取")
        }

        val size = target.size
        if (size.width <= 0 || size.height <= 0) {
            throw CaptureException("Agent 视图尺寸无效 (0x0)")
        }

        // 让 Compose 把最新一帧真正画到 surface 上再抓屏
        renderImmediately(target)
        Toolkit.getDefaultToolkit().sync()

        val origin = target.locationOnScreen
        val bounds = Rectangle(origin.x, origin.y, size.width, size.height)

        val robot = try {
            Robot()
        } catch (ex: Exception) {
            throw CaptureException("无法创建屏幕抓取器: ${ex.message}")
        }

        // HiDPI：createScreenCapture 返回的是逻辑尺寸，取分辨率最高的变体才能拿到原始像素
        val captured = robot.createMultiResolutionScreenCapture(bounds)
        val best = captured.resolutionVariants
            .maxByOrNull { it.getWidth(null).toLong() * it.getHeight(null).toLong() }
            ?: throw CaptureException("屏幕抓取失败：没有可用的图像变体")

        val image = ImageUtil.createImage(best.getWidth(null), best.getHeight(null), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        try {
            g.drawImage(best, 0, 0, null)
        } finally {
            g.dispose()
        }
        return ImageUtil.toBufferedImage(image)
    }

    /** ComposePanel.renderImmediately() 是 public 的，但我们不硬依赖 Compose，用反射调。 */
    private fun renderImmediately(composePanel: Component) {
        try {
            composePanel.javaClass.getMethod("renderImmediately").invoke(composePanel)
        } catch (ignored: Throwable) {
            // 不同 IDE 版本的 Compose 可能没有这个方法，退化为等一帧
            try {
                Thread.sleep(120)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun findComposePanel(c: Component): Component? {
        if (isComposePanel(c)) return c
        if (c is Container) {
            for (child in c.components) {
                val found = findComposePanel(child)
                if (found != null) return found
            }
        }
        return null
    }

    private fun isComposePanel(c: Component): Boolean {
        var klass: Class<*>? = c.javaClass
        while (klass != null) {
            if (klass.name == COMPOSE_PANEL_CLASS) return true
            klass = klass.superclass
        }
        return false
    }

    // ---------------------------------------------------------------------

    private fun writePng(image: BufferedImage, outputFile: File) {
        if (!ImageIO.write(image, "png", outputFile)) {
            throw CaptureException("PNG 编码失败：没有可用的编码器")
        }
    }
}
