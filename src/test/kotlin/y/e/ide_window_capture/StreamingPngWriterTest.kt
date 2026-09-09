package y.e.ide_window_capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.*
import javax.imageio.ImageIO

class StreamingPngWriterTest {

    @Test
    fun `writes a png that ImageIO can read back pixel-for-pixel`() {
        // 故意用非 2 的幂、非对齐的尺寸
        val width = 137
        val height = 293
        val source = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val random = Random(20260909L)
        for (y in 0 until height) {
            for (x in 0 until width) {
                // 混合随机噪声与大片纯色，覆盖 Up 过滤器的两种极端
                val rgb = if (x < width / 2) random.nextInt(0xFFFFFF + 1) else 0x2B2B2B
                source.setRGB(x, y, rgb)
            }
        }

        val bytes = encodeInRowChunks(source, chunkRows = 64)

        val decoded = ImageIO.read(ByteArrayInputStream(bytes))
            ?: error("ImageIO 无法解析生成的 PNG")

        assertEquals(width, decoded.width)
        assertEquals(height, decoded.height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                assertEquals(
                    "像素不一致 ($x, $y)",
                    source.getRGB(x, y) and 0xFFFFFF,
                    decoded.getRGB(x, y) and 0xFFFFFF,
                )
            }
        }
    }

    @Test
    fun `single row image round-trips`() {
        val source = BufferedImage(3, 1, BufferedImage.TYPE_INT_RGB)
        source.setRGB(0, 0, 0xFF0000)
        source.setRGB(1, 0, 0x00FF00)
        source.setRGB(2, 0, 0x0000FF)

        val decoded = ImageIO.read(ByteArrayInputStream(encodeInRowChunks(source, chunkRows = 8)))
            ?: error("ImageIO 无法解析生成的 PNG")

        assertEquals(0xFF0000, decoded.getRGB(0, 0) and 0xFFFFFF)
        assertEquals(0x00FF00, decoded.getRGB(1, 0) and 0xFFFFFF)
        assertEquals(0x0000FF, decoded.getRGB(2, 0) and 0xFFFFFF)
    }

    @Test
    fun `flat content compresses well with the Up filter`() {
        val width = 800
        val height = 4000
        val source = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = source.createGraphics()
        g.color = java.awt.Color(0x2B, 0x2B, 0x2B)
        g.fillRect(0, 0, width, height)
        g.dispose()

        val size = encodeInRowChunks(source, chunkRows = 512).size
        // 纯色 800x4000 = 9.6MB 原始数据，Up 过滤后应该压到极小
        assertTrue("纯色图压缩后仍有 $size 字节", size < 64 * 1024)
    }

    /** 模拟真实用法：分块渲染，一块一块把行喂给 writer。 */
    private fun encodeInRowChunks(source: BufferedImage, chunkRows: Int): ByteArray {
        val out = ByteArrayOutputStream()
        StreamingPngWriter(out, source.width, source.height).use { writer ->
            val buffer = IntArray(source.width * chunkRows)
            var y = 0
            while (y < source.height) {
                val rows = minOf(chunkRows, source.height - y)
                source.getRGB(0, y, source.width, rows, buffer, 0, source.width)
                for (row in 0 until rows) {
                    writer.writeRow(buffer, row * source.width)
                }
                y += rows
            }
        }
        return out.toByteArray()
    }
}
