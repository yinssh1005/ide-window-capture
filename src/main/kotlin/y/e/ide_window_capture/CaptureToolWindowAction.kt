package y.e.ide_window_capture

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.util.ui.ImageUtil
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JComponent
import javax.swing.JScrollPane
import javax.swing.SwingUtilities
import java.awt.Dimension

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

        // 3. 确保 Tool Window 是可见的
        if (!toolWindow.isVisible) {
            toolWindow.show {
                // 在显示后进行截图
                performCapture(project, toolWindowName, toolWindow.component)
            }
        } else {
            performCapture(project, toolWindowName, toolWindow.component)
        }
    }

    private fun performCapture(project: Project, toolWindowName: String, component: JComponent) {
        val image = captureComponent(component)
        if (image == null) {
            Messages.showErrorDialog(project, "无法截取 Tool Window '$toolWindowName'，因为它的尺寸无效 (0x0)", "错误")
            return
        }

        // 保存到项目根目录
        val projectRoot = project.basePath ?: return
        val fileName = "screenshot_${toolWindowName.replace(" ", "_")}_${System.currentTimeMillis()}.png"
        val outputFile = File(projectRoot, fileName)

        try {
            ImageIO.write(image, "png", outputFile)
            Messages.showInfoMessage(project, "截屏已保存至: ${outputFile.absolutePath}", "成功")
        } catch (ex: Exception) {
            Messages.showErrorDialog(project, "保存截屏失败: ${ex.message}", "错误")
        }
    }

    private fun captureComponent(component: JComponent): BufferedImage? {
        // 尝试寻找 JScrollPane 以支持滚动内容的完整截取
        val scrollPane = findScrollPane(component)
        if (scrollPane != null) {
            val view = scrollPane.viewport.view as? JComponent
            if (view != null) {
                return captureFullView(view)
            }
        }

        val width = component.width
        val height = component.height
        if (width <= 0 || height <= 0) {
            return null
        }
        val image = ImageUtil.createImage(width, height, BufferedImage.TYPE_INT_RGB)
        val graphics = image.createGraphics()
        component.paint(graphics)
        graphics.dispose()
        return image
    }

    private fun findScrollPane(component: JComponent): JScrollPane? {
        if (component is JScrollPane) return component
        for (i in 0 until component.componentCount) {
            val child = component.getComponent(i)
            if (child is JComponent) {
                val found = findScrollPane(child)
                if (found != null) return found
            }
        }
        return null
    }

    private fun captureFullView(view: JComponent): BufferedImage? {
        val originalSize = view.size
        val preferredSize = view.preferredSize
        
        // 确保宽度至少是当前可见宽度，高度取 preferredSize 以包含滚动内容
        val width = maxOf(originalSize.width, preferredSize.width)
        val height = maxOf(originalSize.height, preferredSize.height)

        if (width <= 0 || height <= 0) return null

        val image = ImageUtil.createImage(width, height, BufferedImage.TYPE_INT_RGB)
        val graphics = image.createGraphics()

        // 临时调整大小以进行完整绘制
        val wasShowing = view.isShowing
        view.setSize(width, height)
        view.doLayout()
        
        view.paint(graphics)
        
        // 恢复原始大小
        view.setSize(originalSize)
        view.doLayout()
        
        graphics.dispose()
        return image
    }
}
