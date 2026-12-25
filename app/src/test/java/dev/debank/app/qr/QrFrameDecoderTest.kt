package dev.debank.app.qr

import com.google.common.truth.Truth.assertThat
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Test

class QrFrameDecoderTest {
    private val payload = "ST00012|Name=TEST"
    private val qrSize = 240
    private val paddedWidth = qrSize
    private val paddedHeight = 280
    private val rowStrideSlack = 16

    private fun uprightLuma(text: String = payload): ByteArray {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, qrSize, qrSize)
        val luma = ByteArray(paddedWidth * paddedHeight) { 255.toByte() }
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix[x, y]) {
                    luma[y * paddedWidth + x] = 0
                }
            }
        }
        return luma
    }

    private fun withStride(
        plane: ByteArray,
        width: Int,
        height: Int,
        slack: Int,
    ): Pair<ByteArray, Int> {
        val stride = width + slack
        val packed = ByteArray(stride * (height - 1) + width)
        for (row in 0 until height) {
            System.arraycopy(plane, row * width, packed, row * stride, width)
        }
        return packed to stride
    }

    private fun rotateCw90(src: ByteArray, width: Int, height: Int): ByteArray {
        val dst = ByteArray(width * height)
        for (sy in 0 until height) {
            for (sx in 0 until width) {
                dst[sx * height + (height - 1 - sy)] = src[sy * width + sx]
            }
        }
        return dst
    }

    private fun rotate180(src: ByteArray, width: Int, height: Int): ByteArray {
        val dst = ByteArray(width * height)
        for (sy in 0 until height) {
            for (sx in 0 until width) {
                dst[(height - 1 - sy) * width + (width - 1 - sx)] = src[sy * width + sx]
            }
        }
        return dst
    }

    private fun rotateCw270(src: ByteArray, width: Int, height: Int): ByteArray {
        val dst = ByteArray(width * height)
        for (sy in 0 until height) {
            for (sx in 0 until width) {
                dst[(width - 1 - sx) * height + sy] = src[sy * width + sx]
            }
        }
        return dst
    }

    @Test
    fun `decodes upright QR with padded row stride`() {
        val upright = uprightLuma()
        val (packed, stride) = withStride(upright, paddedWidth, paddedHeight, rowStrideSlack)
        val decoded = QrFrameDecoder.decodeLuma(
            data = packed,
            width = paddedWidth,
            height = paddedHeight,
            rowStride = stride,
            rotationDegrees = 0,
        )
        assertThat(decoded).isEqualTo(payload)
    }

    @Test
    fun `decodes QR after clockwise rotation for 0 90 180 and 270 degrees`() {
        val upright = uprightLuma()
        val cases = listOf(
            Triple(0, upright, paddedWidth to paddedHeight),
            Triple(90, rotateCw270(upright, paddedWidth, paddedHeight), paddedHeight to paddedWidth),
            Triple(180, rotate180(upright, paddedWidth, paddedHeight), paddedWidth to paddedHeight),
            Triple(270, rotateCw90(upright, paddedWidth, paddedHeight), paddedHeight to paddedWidth),
        )
        for ((rotation, plane, dims) in cases) {
            val width = dims.first
            val height = dims.second
            val (packed, stride) = withStride(plane, width, height, rowStrideSlack)
            val decoded = QrFrameDecoder.decodeLuma(
                data = packed,
                width = width,
                height = height,
                rowStride = stride,
                rotationDegrees = rotation,
            )
            assertThat(decoded).isEqualTo(payload)
        }
    }

    @Test
    fun `trims surrounding whitespace from decoded text`() {
        val upright = uprightLuma("  $payload  ")
        val (packed, stride) = withStride(upright, paddedWidth, paddedHeight, rowStrideSlack)
        val decoded = QrFrameDecoder.decodeLuma(
            data = packed,
            width = paddedWidth,
            height = paddedHeight,
            rowStride = stride,
            rotationDegrees = 0,
        )
        assertThat(decoded).isEqualTo(payload)
    }

    @Test
    fun `returns null for blank and invalid input`() {
        val size = 120
        assertThat(
            QrFrameDecoder.decodeLuma(ByteArray(size * size), size, size, size, 0),
        ).isNull()
        assertThat(
            QrFrameDecoder.decodeLuma(
                ByteArray(size * size) { 255.toByte() },
                size,
                size,
                size,
                0,
            ),
        ).isNull()
        assertThat(QrFrameDecoder.decodeLuma(ByteArray(0), 0, 0, 0, 0)).isNull()
        assertThat(QrFrameDecoder.decodeLuma(ByteArray(100), -1, 10, 10, 0)).isNull()
        assertThat(QrFrameDecoder.decodeLuma(ByteArray(100), 10, 0, 10, 0)).isNull()
        assertThat(QrFrameDecoder.decodeLuma(ByteArray(100), 10, 10, 5, 0)).isNull()
        assertThat(QrFrameDecoder.decodeLuma(ByteArray(50), 10, 10, 10, 0)).isNull()
    }

    @Test
    fun `returns null for a non QR pattern`() {
        val size = 120
        val stripes = ByteArray(size * size) { index ->
            if ((index / size) % 4 < 2) 0.toByte() else 255.toByte()
        }
        assertThat(QrFrameDecoder.decodeLuma(stripes, size, size, size, 0)).isNull()
        assertThat(QrFrameDecoder.decodeLuma(stripes, size, size, size, 90)).isNull()
    }
}
