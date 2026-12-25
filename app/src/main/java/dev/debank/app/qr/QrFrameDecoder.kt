package dev.debank.app.qr

import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/**
 * Pure JVM QR decoder for the Y (luminance) plane of CameraX YUV_420_888 frames.
 *
 * Only QR codes are decoded. The raw frame never leaves this object; callers receive only the
 * decoded text (or null when nothing was found / decoding failed).
 */
object QrFrameDecoder {
    private val decodeHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
    )

    /**
     * Decodes a QR code from a Y-plane luminance buffer.
     *
     * @param data luminance bytes, rows start every [rowStride] bytes and contain [width] pixels.
     * @param rotationDegrees clockwise rotation (0/90/180/270) needed to make the frame upright.
     * @return trimmed QR text, or null if nothing decoded or input is invalid.
     */
    fun decodeLuma(
        data: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int,
        rotationDegrees: Int,
    ): String? {
        if (width <= 0 || height <= 0 || rowStride < width) return null
        val required = rowStride.toLong() * (height - 1) + width
        if (data.size.toLong() < required) return null

        val luma = ByteArray(width * height)
        for (row in 0 until height) {
            val srcOffset = row * rowStride
            if (srcOffset < 0 || srcOffset + width > data.size) return null
            System.arraycopy(data, srcOffset, luma, row * width, width)
        }

        return try {
            val rotation = ((rotationDegrees % 360) + 360) % 360
            val plane: ByteArray
            val planeWidth: Int
            val planeHeight: Int
            when (rotation) {
                90 -> {
                    plane = rotateClockwise90(luma, width, height)
                    planeWidth = height
                    planeHeight = width
                }

                180 -> {
                    plane = rotate180(luma, width, height)
                    planeWidth = width
                    planeHeight = height
                }

                270 -> {
                    plane = rotateClockwise270(luma, width, height)
                    planeWidth = height
                    planeHeight = width
                }

                else -> {
                    plane = luma
                    planeWidth = width
                    planeHeight = height
                }
            }
            val source = PlanarYUVLuminanceSource(
                plane,
                planeWidth,
                planeHeight,
                0,
                0,
                planeWidth,
                planeHeight,
                false,
            )
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val result = QRCodeReader().decode(bitmap, decodeHints)
            result.text?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    /**
     * Decodes a QR code from a CameraX [ImageProxy] (Y plane only) and closes the image.
     */
    fun decode(image: ImageProxy): String? {
        try {
            val plane = image.planes[0]
            val width = image.width
            val height = image.height
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val rotation = image.imageInfo.rotationDegrees
            if (width <= 0 || height <= 0 || rowStride < width) return null

            val buffer = plane.buffer.duplicate()
            buffer.rewind()
            val data: ByteArray
            if (pixelStride == 1) {
                data = ByteArray(buffer.remaining())
                buffer.get(data)
            } else {
                val packed = ByteArray(rowStride * height)
                val limit = buffer.limit()
                for (row in 0 until height) {
                    val rowBase = row * rowStride
                    for (col in 0 until width) {
                        val index = rowBase + col * pixelStride
                        if (index >= limit) return null
                        packed[rowBase + col] = buffer.get(index)
                    }
                }
                data = packed
            }
            return decodeLuma(data, width, height, rowStride, rotation)
        } catch (_: Exception) {
            return null
        } catch (_: LinkageError) {
            return null
        } finally {
            image.close()
        }
    }

    // src is width x height; output is height x width.
    private fun rotateClockwise90(src: ByteArray, width: Int, height: Int): ByteArray {
        val dst = ByteArray(width * height)
        for (sy in 0 until height) {
            val srcRow = sy * width
            for (sx in 0 until width) {
                val dx = height - 1 - sy
                val dy = sx
                dst[dy * height + dx] = src[srcRow + sx]
            }
        }
        return dst
    }

    private fun rotate180(src: ByteArray, width: Int, height: Int): ByteArray {
        val dst = ByteArray(width * height)
        for (sy in 0 until height) {
            val srcRow = sy * width
            val dstRow = (height - 1 - sy) * width
            for (sx in 0 until width) {
                dst[dstRow + (width - 1 - sx)] = src[srcRow + sx]
            }
        }
        return dst
    }

    // 270 clockwise == 90 counter-clockwise; src is width x height, output is height x width.
    private fun rotateClockwise270(src: ByteArray, width: Int, height: Int): ByteArray {
        val dst = ByteArray(width * height)
        for (sy in 0 until height) {
            val srcRow = sy * width
            for (sx in 0 until width) {
                val dx = sy
                val dy = width - 1 - sx
                dst[dy * height + dx] = src[srcRow + sx]
            }
        }
        return dst
    }
}
