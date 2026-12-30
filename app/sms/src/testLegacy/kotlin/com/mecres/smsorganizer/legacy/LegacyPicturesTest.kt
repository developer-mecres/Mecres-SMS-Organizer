package com.mecres.smsorganizer.legacy

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.telephony.LegacyBitmaps
import com.mecres.smsorganizer.telephony.MmsImages
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * docs/legacy-android-8-9.md, L-21: Android 8.0 and 8.1 have no ImageDecoder, and before this build attaching or
 * opening a picture there crashed. Real decoding (native graphics) at SDK 26 and 27, plus 28 where ImageDecoder exists.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [26, 27, 28])
class LegacyPicturesTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun jpeg(width: Int, height: Int, orientation: Int? = null): Uri {
        val file = File.createTempFile("pic", ".jpg", app.cacheDir)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
            for (x in 0 until width step 7) for (y in 0 until height step 5) setPixel(x, y, Color.rgb(x % 256, y % 256, (x + y) % 256)) // not too compressible
        }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        if (orientation != null) ExifInterface(file.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "$orientation"); saveAttributes() }
        return Uri.fromFile(file)
    }

    @Test fun aLargePhotoShrinksToFitTheCarriersLimit() {
        val limit = 300 * 1024
        val out = MmsImages.shrink(app, jpeg(3000, 2000), limit)
        assertThat(out).isNotNull()
        assertThat(out!!.size).isAtMost(limit)
        val decoded = BitmapFactory.decodeByteArray(out, 0, out.size)
        assertThat(maxOf(decoded.width, decoded.height)).isAtMost(1600)
    }

    @Test fun aSmallPhotoKeepsItsSize() {
        val out = MmsImages.shrink(app, jpeg(400, 300), 300 * 1024)!!
        val decoded = BitmapFactory.decodeByteArray(out, 0, out.size)
        assertThat(decoded.width to decoded.height).isEqualTo(400 to 300)
    }

    @Test fun somethingThatIsNotAPictureGivesNothingAndDoesNotCrash() {
        val file = File.createTempFile("not", ".jpg", app.cacheDir).apply { writeText("this is not a picture") }
        assertThat(MmsImages.shrink(app, Uri.fromFile(file), 300 * 1024)).isNull()
        assertThat(LegacyBitmaps.decode(app.contentResolver, Uri.fromFile(file), 800, 50_000_000L)).isNull()
        assertThat(LegacyBitmaps.decode(app.contentResolver, Uri.fromFile(File(app.cacheDir, "missing.jpg")), 800, 50_000_000L)).isNull()
    }

    @Test fun tooManyPixelsAreRefusedBeforeDecoding() {
        assertThat(LegacyBitmaps.decode(app.contentResolver, jpeg(1000, 1000), 800, maxPixels = 999_999L)).isNull()
        assertThat(LegacyBitmaps.decode(app.contentResolver, jpeg(1000, 1000), 800, maxPixels = 1_000_000L)).isNotNull()
    }

    @Test fun decodingRespectsTheLongestSide() {
        val bitmap = LegacyBitmaps.decode(app.contentResolver, jpeg(1200, 800), 600, 50_000_000L)!!
        assertThat(bitmap.width to bitmap.height).isEqualTo(600 to 400)
        assertThat(bitmap.config).isEqualTo(Bitmap.Config.ARGB_8888)
    }

    @Test fun aSidewaysCameraPhotoIsTurnedUpright() {
        val bitmap = LegacyBitmaps.decode(app.contentResolver, jpeg(1200, 800, ExifInterface.ORIENTATION_ROTATE_90), 600, 50_000_000L)!!
        assertThat(bitmap.width to bitmap.height).isEqualTo(400 to 600)
    }
}

/** The arithmetic, shared by every Android version that uses it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class LegacyBitmapMathTest {
    @Test fun sampleSizeIsThePowerOfTwoThatKeepsEnoughPixels() {
        assertThat(LegacyBitmaps.sampleSize(4000, 3000, 1600)).isEqualTo(2)
        assertThat(LegacyBitmaps.sampleSize(6400, 100, 1600)).isEqualTo(4)
        assertThat(LegacyBitmaps.sampleSize(1600, 1200, 1600)).isEqualTo(1)
        assertThat(LegacyBitmaps.sampleSize(100, 100, 1600)).isEqualTo(1)
        assertThat(LegacyBitmaps.sampleSize(Int.MAX_VALUE, 1, 1)).isAtLeast(1)
    }

    @Test fun targetSizeMatchesWhatImageDecoderIsAskedFor() {
        assertThat(LegacyBitmaps.targetSize(1200, 800, 600)).isEqualTo(600 to 400)
        assertThat(LegacyBitmaps.targetSize(800, 1200, 600)).isEqualTo(400 to 600)
        assertThat(LegacyBitmaps.targetSize(500, 300, 600)).isEqualTo(500 to 300)
        assertThat(LegacyBitmaps.targetSize(100_000, 1, 600)).isEqualTo(600 to 1) // never 0 px
    }

    @Test fun everyExifOrientationTurnsTheRightWay() {
        assertThat(LegacyBitmaps.upright(ExifInterface.ORIENTATION_NORMAL)).isEqualTo(0 to false)
        assertThat(LegacyBitmaps.upright(ExifInterface.ORIENTATION_UNDEFINED)).isEqualTo(0 to false)
        assertThat(LegacyBitmaps.upright(ExifInterface.ORIENTATION_FLIP_HORIZONTAL)).isEqualTo(0 to true)
        assertThat(LegacyBitmaps.upright(ExifInterface.ORIENTATION_ROTATE_180)).isEqualTo(180 to false)
        assertThat(LegacyBitmaps.upright(ExifInterface.ORIENTATION_FLIP_VERTICAL)).isEqualTo(180 to true)
        assertThat(LegacyBitmaps.upright(ExifInterface.ORIENTATION_TRANSPOSE)).isEqualTo(90 to true)
        assertThat(LegacyBitmaps.upright(ExifInterface.ORIENTATION_ROTATE_90)).isEqualTo(90 to false)
        assertThat(LegacyBitmaps.upright(ExifInterface.ORIENTATION_TRANSVERSE)).isEqualTo(270 to true)
        assertThat(LegacyBitmaps.upright(ExifInterface.ORIENTATION_ROTATE_270)).isEqualTo(270 to false)
        assertThat(LegacyBitmaps.upright(99)).isEqualTo(0 to false)
    }
}
