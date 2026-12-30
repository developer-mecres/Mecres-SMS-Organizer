package com.mecres.smsorganizer.telephony

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.mecres.core.common.ErrorReport

/**
 * Picture decoding for Android 8.0 and 8.1 (API 26, 27), which have no ImageDecoder (docs/legacy-android-8-9.md,
 * L-21). [MmsImages] calls it below Android 9 only. It keeps ImageDecoder's limits there: the size is read before any
 * pixel is decoded, too many pixels are refused, the result is scaled down to the longest side asked for, and the
 * camera's EXIF rotation is applied (ImageDecoder does that itself). Hostile input must never crash the app, so every
 * failure, out of memory included, is reported and gives null.
 */
object LegacyBitmaps {
    fun decode(resolver: ContentResolver, uri: Uri, maxSide: Int, maxPixels: Long): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) null // not a picture
        else {
            require(width.toLong() * height <= maxPixels) { "picture too large" }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(width, height, maxSide)
                inPreferredConfig = Bitmap.Config.ARGB_8888 // software, like ImageDecoder.ALLOCATOR_SOFTWARE
            }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }?.let { raw ->
                val (w, h) = targetSize(raw.width, raw.height, maxSide)
                val scaled = if (w == raw.width && h == raw.height) raw else Bitmap.createScaledBitmap(raw, w, h, true).also { if (it !== raw) raw.recycle() }
                turn(scaled, orientation(resolver, uri))
            }
        }
    } catch (error: Throwable) {
        ErrorReport.report("LegacyBitmaps.1", error)
        null
    }

    /** The largest power of two that still leaves the longest side at or above [maxSide] (BitmapFactory decodes faster). */
    fun sampleSize(width: Int, height: Int, maxSide: Int): Int {
        require(width > 0 && height > 0 && maxSide > 0)
        val longest = maxOf(width, height)
        var sample = 1
        while (sample <= Int.MAX_VALUE / 2 && longest / (sample * 2) >= maxSide) sample *= 2
        return sample
    }

    /** The same size ImageDecoder is asked for in [MmsImages]: the longest side at most [maxSide], never below 1 px. */
    fun targetSize(width: Int, height: Int, maxSide: Int): Pair<Int, Int> {
        val scale = maxSide.toFloat() / maxOf(width, height)
        return if (scale < 1f) (width * scale).toInt().coerceAtLeast(1) to (height * scale).toInt().coerceAtLeast(1) else width to height
    }

    /**
     * How to turn the picture upright from its EXIF orientation: degrees clockwise, then whether to mirror it
     * (the same matrix ImageDecoder and the common image libraries use). (0, false) when there is none.
     */
    fun upright(exifOrientation: Int): Pair<Int, Boolean> = when (exifOrientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0 to true
        ExifInterface.ORIENTATION_ROTATE_180 -> 180 to false
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180 to true
        ExifInterface.ORIENTATION_TRANSPOSE -> 90 to true
        ExifInterface.ORIENTATION_ROTATE_90 -> 90 to false
        ExifInterface.ORIENTATION_TRANSVERSE -> 270 to true
        ExifInterface.ORIENTATION_ROTATE_270 -> 270 to false
        else -> 0 to false
    }

    /** EXIF data only exists in JPEG and a few other formats; anything else reads as no turn. */
    private fun orientation(resolver: ContentResolver, uri: Uri): Pair<Int, Boolean> = try {
        resolver.openInputStream(uri)?.use { upright(ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) } ?: (0 to false)
    } catch (error: Exception) {
        ErrorReport.report("LegacyBitmaps.2", error)
        0 to false
    }

    private fun turn(bitmap: Bitmap, how: Pair<Int, Boolean>): Bitmap {
        val (degrees, mirror) = how
        if (degrees == 0 && !mirror) return bitmap
        val matrix = Matrix().apply { setRotate(degrees.toFloat()); if (mirror) postScale(-1f, 1f) }
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (turned !== bitmap) bitmap.recycle()
        return turned
    }
}
