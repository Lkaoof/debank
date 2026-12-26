package dev.debank.app.qr

import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer

/**
 * Pure JVM QR decoder for the Y (luminance) plane of CameraX YUV_420_888 frames.
 *
 * Only QR codes are decoded. The raw frame never leaves this object; callers receive only the
 * decoded text (or null when nothing was found / decoding failed).
 */
object QrFrameDecoder {
    // The object API is stateless; keep one reusable decoder per calling thread so scratch
    // buffers are not allocated per frame while preserving the old TRY_HARDER fallback.
    private val decoders = ThreadLocal.withInitial { QrLumaDecoder() }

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
    ): String? = requireNotNull(decoders.get()).decodeLuma(
        data,
        width,
        height,
        rowStride,
        rotationDegrees,
    )

    /**
     * Decodes a QR code from a CameraX [ImageProxy] (Y plane only) and closes the image.
     */
    fun decode(image: ImageProxy): String? = requireNotNull(decoders.get()).decode(image)
}

/**
 * Reusable, single-threaded decoder with scratch buffers for a CameraX analyzer thread.
 *
 * Each analyzed frame is copied (and rotated if needed) directly from the Y plane into one
 * reusable luminance buffer. A normal decode is attempted first; the slower TRY_HARDER pass is
 * only used on every [harderEveryMisses]-th consecutive miss so an empty viewfinder stays cheap.
 */
class QrLumaDecoder(
    harderEveryMisses: Int = 4,
) {
    private val reader = QRCodeReader()
    private val normalHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
    )
    private val harderHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
    )
    private val missInterval = harderEveryMisses.coerceAtLeast(1)

    private var plane = ByteArray(0)
    private var rowScratch = ByteArray(0)
    private var cachedSource: PlanarYUVLuminanceSource? = null
    private var sourceWidth = 0
    private var sourceHeight = 0
    private var consecutiveMisses = 0

    /** Number of TRY_HARDER passes attempted by this decoder (diagnostics/tests). */
    var harderAttempts: Int = 0
        private set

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

        val rotation = normalizeRotation(rotationDegrees)
        val dstWidth: Int
        val dstHeight: Int
        if (rotation == 90 || rotation == 270) {
            dstWidth = height
            dstHeight = width
        } else {
            dstWidth = width
            dstHeight = height
        }
        if (!ensurePlane(dstWidth, dstHeight)) return null
        copyRotatedArray(data, width, height, rowStride, rotation)
        return decodePlane(dstWidth, dstHeight)
    }

    /**
     * Decodes a QR code from a CameraX [ImageProxy] (Y plane only) and closes the image.
     */
    fun decode(image: ImageProxy): String? {
        try {
            return decodeImage(image)
        } catch (_: Exception) {
            return null
        } catch (_: LinkageError) {
            return null
        } finally {
            image.close()
        }
    }

    private fun decodeImage(image: ImageProxy): String? {
        val yPlane = image.planes[0]
        val width = image.width
        val height = image.height
        val rowStride = yPlane.rowStride
        val pixelStride = yPlane.pixelStride
        if (width <= 0 || height <= 0 || rowStride < width) return null

        val rotation = normalizeRotation(image.imageInfo.rotationDegrees)
        val dstWidth: Int
        val dstHeight: Int
        if (rotation == 90 || rotation == 270) {
            dstWidth = height
            dstHeight = width
        } else {
            dstWidth = width
            dstHeight = height
        }
        if (!ensurePlane(dstWidth, dstHeight)) return null

        val buffer = yPlane.buffer.duplicate()
        buffer.rewind()
        val limit = buffer.limit()
        if (pixelStride == 1) {
            val required = rowStride.toLong() * (height - 1) + width
            if (limit.toLong() < required) return null
            if (rotation != 0) ensureRowScratch(width)
            copyRotatedBuffer(buffer, width, height, rowStride, rotation)
        } else if (
            !copyRotatedBufferInterleaved(
                buffer = buffer,
                limit = limit,
                width = width,
                height = height,
                rowStride = rowStride,
                pixelStride = pixelStride,
                rotation = rotation,
            )
        ) {
            return null
        }
        return decodePlane(dstWidth, dstHeight)
    }

    private fun ensurePlane(width: Int, height: Int): Boolean {
        val pixels = width.toLong() * height
        if (pixels <= 0 || pixels > Int.MAX_VALUE) return false
        val count = pixels.toInt()
        if (plane.size < count) {
            plane = ByteArray(count)
            cachedSource = null
        }
        return true
    }

    private fun ensureRowScratch(width: Int) {
        if (rowScratch.size < width) rowScratch = ByteArray(width)
    }

    private fun decodePlane(width: Int, height: Int): String? {
        return try {
            val source = luminanceSource(width, height)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val normal = decodeBitmap(bitmap, normalHints)
            if (normal != null) {
                consecutiveMisses = 0
                return normal
            }
            consecutiveMisses += 1
            if (consecutiveMisses >= missInterval) {
                consecutiveMisses = 0
                harderAttempts += 1
                val harder = decodeBitmap(bitmap, harderHints)
                if (harder != null) return harder
            }
            null
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    private fun luminanceSource(width: Int, height: Int): PlanarYUVLuminanceSource {
        val cached = cachedSource
        if (cached != null && sourceWidth == width && sourceHeight == height) return cached
        val created = PlanarYUVLuminanceSource(
            plane,
            width,
            height,
            0,
            0,
            width,
            height,
            false,
        )
        cachedSource = created
        sourceWidth = width
        sourceHeight = height
        return created
    }

    private fun decodeBitmap(
        bitmap: BinaryBitmap,
        hints: Map<DecodeHintType, Any>,
    ): String? {
        return try {
            reader.decode(bitmap, hints).text?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    private fun copyRotatedArray(
        data: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int,
        rotation: Int,
    ) {
        val dst = plane
        when (rotation) {
            90 -> {
                for (sy in 0 until height) {
                    val srcRow = sy * rowStride
                    val dx = height - 1 - sy
                    for (sx in 0 until width) {
                        dst[sx * height + dx] = data[srcRow + sx]
                    }
                }
            }

            180 -> {
                for (sy in 0 until height) {
                    val srcRow = sy * rowStride
                    val dstRow = (height - 1 - sy) * width
                    for (sx in 0 until width) {
                        dst[dstRow + (width - 1 - sx)] = data[srcRow + sx]
                    }
                }
            }

            270 -> {
                for (sy in 0 until height) {
                    val srcRow = sy * rowStride
                    for (sx in 0 until width) {
                        dst[(width - 1 - sx) * height + sy] = data[srcRow + sx]
                    }
                }
            }

            else -> {
                for (sy in 0 until height) {
                    System.arraycopy(data, sy * rowStride, dst, sy * width, width)
                }
            }
        }
    }

    private fun copyRotatedBuffer(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        rotation: Int,
    ) {
        val dst = plane
        if (rotation == 0) {
            for (sy in 0 until height) {
                buffer.position(sy * rowStride)
                buffer.get(dst, sy * width, width)
            }
            return
        }
        val row = rowScratch
        for (sy in 0 until height) {
            buffer.position(sy * rowStride)
            buffer.get(row, 0, width)
            when (rotation) {
                90 -> {
                    val dx = height - 1 - sy
                    for (sx in 0 until width) {
                        dst[sx * height + dx] = row[sx]
                    }
                }

                180 -> {
                    val dstRow = (height - 1 - sy) * width
                    for (sx in 0 until width) {
                        dst[dstRow + (width - 1 - sx)] = row[sx]
                    }
                }

                else -> {
                    for (sx in 0 until width) {
                        dst[(width - 1 - sx) * height + sy] = row[sx]
                    }
                }
            }
        }
    }

    private fun copyRotatedBufferInterleaved(
        buffer: ByteBuffer,
        limit: Int,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
        rotation: Int,
    ): Boolean {
        val dst = plane
        for (sy in 0 until height) {
            val srcRow = sy * rowStride
            for (sx in 0 until width) {
                val index = srcRow + sx * pixelStride
                if (index < 0 || index >= limit) return false
                val value = buffer.get(index)
                when (rotation) {
                    90 -> dst[sx * height + (height - 1 - sy)] = value
                    180 -> dst[(height - 1 - sy) * width + (width - 1 - sx)] = value
                    270 -> dst[(width - 1 - sx) * height + sy] = value
                    else -> dst[sy * width + sx] = value
                }
            }
        }
        return true
    }

    private fun normalizeRotation(degrees: Int): Int = ((degrees % 360) + 360) % 360
}
