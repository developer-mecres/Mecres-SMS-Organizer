package com.mecres.smsorganizer.telephony

import com.mecres.core.common.ErrorReport
import com.mecres.core.common.reporting
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.ByteArrayOutputStream

object MmsImages {
    private const val MAX_PIXELS = 50_000_000L
    private const val DEFAULT_LIMIT = 300 * 1024

    /** The carrier's size limit for a whole message, or a cautious default. */
    fun maxMessageBytes(context: Context, subId: Int?): Int = reporting("MmsImages.1") {
        @Suppress("DEPRECATION")
        val manager = if (subId != null) android.telephony.SmsManager.getSmsManagerForSubscriptionId(subId) else android.telephony.SmsManager.getDefault()
        manager.carrierConfigValues.getInt("maxMessageSize").takeIf { it > 20_000 }
    }.getOrNull()?.coerceAtMost(2 shl 20) ?: DEFAULT_LIMIT

    /** Re-encodes as JPEG (which drops location and other metadata) until it fits. Null if it is not a picture. */
    fun shrink(context: Context, source: Uri, maxBytes: Int): ByteArray? {
        var side = 1600
        var quality = 85
        while (side >= 320) {
            val bitmap = decodeUri(context, source, side) ?: return null
            val flat = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            Canvas(flat).apply { drawColor(Color.WHITE); drawBitmap(bitmap, 0f, 0f, null) }
            val out = ByteArrayOutputStream()
            flat.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (out.size() <= maxBytes) return out.toByteArray()
            side = side * 3 / 4
            quality = maxOf(60, quality - 10)
        }
        return null
    }

    /** For a received picture part: size checked before decoding, scaled down to [maxSide]. */
    fun decodePart(context: Context, partId: Long, maxSide: Int): Bitmap? =
        decodeUri(context, ContentUris.withAppendedId(Uri.parse("content://mms/part"), partId), maxSide)

    /** ImageDecoder is Android 9+; Android 8.0 and 8.1 decode with BitmapFactory, same limits (docs/legacy-android-8-9.md, L-21). */
    private fun decodeUri(context: Context, uri: Uri, maxSide: Int): Bitmap? =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) LegacyBitmaps.decode(context.contentResolver, uri, maxSide, MAX_PIXELS)
        else decode(ImageDecoder.createSource(context.contentResolver, uri), maxSide)

    @RequiresApi(Build.VERSION_CODES.P) // only called from decodeUri's Android 9+ branch
    private fun decode(source: ImageDecoder.Source, maxSide: Int): Bitmap? = try {
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            require(width.toLong() * height <= MAX_PIXELS)
            val scale = maxSide.toFloat() / maxOf(width, height)
            if (scale < 1f) decoder.setTargetSize((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } catch (error: Throwable) { ErrorReport.report("MmsImages.2", error); // hostile input: out of memory and decoder errors must not crash the app
        null
    }
}
