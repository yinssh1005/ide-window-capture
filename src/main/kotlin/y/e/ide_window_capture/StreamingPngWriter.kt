package y.e.ide_window_capture

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * 逐行流式写出 PNG。
 *
 * 用途：截取超长滚动内容时，不必先在内存里凑出一整张完整尺寸的 BufferedImage。
 * ImageIO 自带的 PNGImageWriter 三种增量写入能力（writeSequence / replacePixels /
 * writeEmpty）全部为 false，所以这里直接按 PNG 规范手写。
 *
 * 内存占用与图像高度无关：只保留当前行与上一行的字节，加上一个固定大小的压缩缓冲区。
 *
 * 输出格式固定为 8bit truecolor RGB（colorType = 2），逐行使用 Up 过滤器
 * （filter type 2，减去上一行同位置的字节）——对 UI 截图这种大片纯色背景压缩率明显好于不过滤。
 */
internal class StreamingPngWriter(
    output: OutputStream,
    private val width: Int,
    private val height: Int,
) : Closeable {

    init {
        require(width > 0 && height > 0) { "PNG 尺寸必须为正数: ${width}x$height" }
    }

    private val out = DataOutputStream(BufferedOutputStream(output, BUFFER_SIZE))
    private val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
    private val deflateBuffer = ByteArray(BUFFER_SIZE)
    private val crc = CRC32()

    /** 当前行：1 字节过滤器类型 + width * 3 字节像素。 */
    private val currentRow = ByteArray(1 + width * 3)

    /** 上一行的原始（未过滤）像素字节，供 Up 过滤器使用；首行按全 0 处理。 */
    private var previousPixels = ByteArray(width * 3)
    private var currentPixels = ByteArray(width * 3)

    private var rowsWritten = 0
    private var closed = false

    init {
        out.write(SIGNATURE)
        writeChunk(IHDR, buildIhdr())
    }

    /**
     * 写入一行像素。[argb] 从 [offset] 开始，至少要有 [width] 个元素，
     * 每个元素是 TYPE_INT_RGB / TYPE_INT_ARGB 布局（高位 alpha 被忽略）。
     */
    fun writeRow(argb: IntArray, offset: Int) {
        check(!closed) { "StreamingPngWriter 已关闭" }
        check(rowsWritten < height) { "写入的行数超过了声明的高度 $height" }

        var p = 0
        for (x in 0 until width) {
            val color = argb[offset + x]
            currentPixels[p++] = (color ushr 16).toByte()
            currentPixels[p++] = (color ushr 8).toByte()
            currentPixels[p++] = color.toByte()
        }

        currentRow[0] = FILTER_UP
        for (i in currentPixels.indices) {
            currentRow[i + 1] = (currentPixels[i] - previousPixels[i]).toByte()
        }

        deflater.setInput(currentRow)
        drainDeflater()

        // 交换缓冲区，避免每行都新建数组
        val swap = previousPixels
        previousPixels = currentPixels
        currentPixels = swap

        rowsWritten++
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            check(rowsWritten == height) { "只写入了 $rowsWritten 行，但声明的高度是 $height" }
            deflater.finish()
            while (!deflater.finished()) {
                val n = deflater.deflate(deflateBuffer)
                if (n > 0) writeChunk(IDAT, deflateBuffer, n) else break
            }
            writeChunk(IEND, ByteArray(0))
            out.flush()
        } finally {
            deflater.end()
            out.close()
        }
    }

    private fun drainDeflater() {
        while (!deflater.needsInput()) {
            val n = deflater.deflate(deflateBuffer)
            if (n <= 0) break
            writeChunk(IDAT, deflateBuffer, n)
        }
    }

    private fun buildIhdr(): ByteArray = ByteArray(13).also {
        writeIntTo(it, 0, width)
        writeIntTo(it, 4, height)
        it[8] = 8            // bit depth
        it[9] = 2            // color type: truecolor RGB
        it[10] = 0           // compression: deflate
        it[11] = 0           // filter method: adaptive
        it[12] = 0           // interlace: none
    }

    private fun writeChunk(type: ByteArray, data: ByteArray, length: Int = data.size) {
        out.writeInt(length)
        crc.reset()
        crc.update(type)
        crc.update(data, 0, length)
        out.write(type)
        out.write(data, 0, length)
        out.writeInt(crc.value.toInt())
    }

    private fun writeIntTo(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value ushr 24).toByte()
        target[offset + 1] = (value ushr 16).toByte()
        target[offset + 2] = (value ushr 8).toByte()
        target[offset + 3] = value.toByte()
    }

    private companion object {
        const val BUFFER_SIZE = 1 shl 16
        const val FILTER_UP: Byte = 2

        val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val IHDR = "IHDR".toByteArray(Charsets.US_ASCII)
        val IDAT = "IDAT".toByteArray(Charsets.US_ASCII)
        val IEND = "IEND".toByteArray(Charsets.US_ASCII)
    }
}
