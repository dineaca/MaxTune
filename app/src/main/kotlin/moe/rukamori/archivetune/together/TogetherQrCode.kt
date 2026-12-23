/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.together

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import kotlin.math.max

/** The dark squares of a QR code, [size] by [size], without the quiet border around it. */
class QrModules(
    val size: Int,
    private val dark: BooleanArray,
) {
    fun isDark(
        x: Int,
        y: Int,
    ): Boolean = dark[y * size + x]
}

/** Draws and reads the QR codes that carry a Music Together invitation. */
object TogetherQrCode {
    private const val MAX_PHOTO_SIDE_PX = 2_000

    fun encode(text: String): QrModules {
        val matrix =
            QRCodeWriter().encode(
                text,
                BarcodeFormat.QR_CODE,
                0,
                0,
                mapOf(
                    EncodeHintType.MARGIN to 0,
                    EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                ),
            )
        val size = matrix.width
        return QrModules(size, BooleanArray(size * size) { matrix.get(it % size, it / size) })
    }

    /** Text of the QR code in the photo, or null when none can be read. */
    fun decode(photo: File): String? {
        val bitmap = loadScaled(photo) ?: return null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        bitmap.recycle()
        return read(source)
    }

    private fun loadScaled(photo: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(photo.path, bounds)
        val longestSide = max(bounds.outWidth, bounds.outHeight)
        if (longestSide <= 0) return null
        var sampleSize = 1
        while (longestSide / sampleSize > MAX_PHOTO_SIDE_PX) sampleSize *= 2
        return BitmapFactory.decodeFile(photo.path, BitmapFactory.Options().apply { inSampleSize = sampleSize })
    }

    private fun read(source: LuminanceSource): String? {
        val hints = mapOf(DecodeHintType.TRY_HARDER to true)
        return sequenceOf(HybridBinarizer(source), GlobalHistogramBinarizer(source)).firstNotNullOfOrNull { binarizer ->
            try {
                QRCodeReader().decode(BinaryBitmap(binarizer), hints).text
            } catch (_: ReaderException) {
                null
            }
        }
    }
}
