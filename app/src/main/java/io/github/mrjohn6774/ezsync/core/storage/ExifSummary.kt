package io.github.mrjohn6774.ezsync.core.storage

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.util.Locale
import kotlin.math.roundToInt

/** Read-only EXIF summary (FR-10). Never writes to the file. */
data class ExifSummary(
    val camera: String? = null,
    val lens: String? = null,
    val dateTime: String? = null,
    val iso: String? = null,
    val aperture: String? = null,
    val shutter: String? = null,
    val focalLength: String? = null,
    val exposureCompensation: String? = null,
    val metering: String? = null,
    val flash: String? = null,
    val dimensions: String? = null,
    val orientation: String? = null,
    val gps: String? = null,
) {
    /** "1/250s  f/8  ISO 400  50mm  +0.3EV" */
    val exposureLine: String
        get() = listOfNotNull(shutter, aperture, iso?.let { "ISO $it" }, focalLength, exposureCompensation).joinToString("   ")

    fun rows(): List<Pair<String, String>> = listOfNotNull(
        camera?.let { "Camera" to it }, lens?.let { "Lens" to it }, dateTime?.let { "Captured" to it },
        iso?.let { "ISO" to it }, aperture?.let { "Aperture" to it }, shutter?.let { "Shutter" to it },
        focalLength?.let { "Focal length" to it }, exposureCompensation?.let { "Exposure comp." to it },
        metering?.let { "Metering" to it }, flash?.let { "Flash" to it }, dimensions?.let { "Dimensions" to it },
        orientation?.let { "Orientation" to it }, gps?.let { "GPS" to it },
    )

    companion object {
        fun read(context: Context, uri: Uri): ExifSummary? = runCatching {
            context.contentResolver.openInputStream(uri)?.use { from(ExifInterface(it)) }
        }.getOrNull()

        fun from(e: ExifInterface): ExifSummary {
            val make = e.getAttribute(ExifInterface.TAG_MAKE)?.trim()
            val model = e.getAttribute(ExifInterface.TAG_MODEL)?.trim()
            val camera = when {
                make == null -> model
                model == null -> make
                model.startsWith(make, ignoreCase = true) -> model
                else -> "$make $model"
            }
            val exposure = e.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 }?.let {
                if (it >= 1) String.format(Locale.US, "%.1fs", it).replace(".0s", "s") else "1/${(1 / it).roundToInt()}s"
            }
            val fNumber = e.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }?.let {
                "f/" + String.format(Locale.US, "%.1f", it).removeSuffix(".0")
            }
            val focal = e.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0).takeIf { it > 0 }?.let { "${it.roundToInt()}mm" }
            val ev = e.getAttributeDouble(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, Double.NaN).takeUnless { it.isNaN() }?.let {
                if (it == 0.0) "±0EV" else String.format(Locale.US, "%+.1fEV", it)
            }
            val iso = (e.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY) ?: e.getAttribute(ExifInterface.TAG_ISO_SPEED))
            val metering = when (e.getAttributeInt(ExifInterface.TAG_METERING_MODE, -1)) {
                1 -> "Average"; 2 -> "Center-weighted"; 3 -> "Spot"; 4 -> "Multi-spot"; 5 -> "Matrix"; 6 -> "Partial"
                -1 -> null; else -> "Other"
            }
            val flash = e.getAttributeInt(ExifInterface.TAG_FLASH, -1).takeIf { it >= 0 }?.let { if (it and 1 == 1) "Fired" else "Did not fire" }
            val w = e.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, 0).takeIf { it > 0 } ?: e.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
            val h = e.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, 0).takeIf { it > 0 } ?: e.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
            val orientation = when (e.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)) {
                1 -> "Normal"; 3 -> "Rotated 180°"; 6 -> "Rotated 90° CW"; 8 -> "Rotated 90° CCW"
                2, 4, 5, 7 -> "Mirrored"; else -> null
            }
            val gps = e.latLong?.let { String.format(Locale.US, "%.5f, %.5f", it[0], it[1]) }
            return ExifSummary(
                camera = camera, lens = e.getAttribute(ExifInterface.TAG_LENS_MODEL)?.trim()?.takeIf { it.isNotEmpty() },
                dateTime = e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL), iso = iso, aperture = fNumber,
                shutter = exposure, focalLength = focal, exposureCompensation = ev, metering = metering, flash = flash,
                dimensions = if (w > 0 && h > 0) "$w × $h" else null, orientation = orientation, gps = gps,
            )
        }
    }
}

/** RGB + luminance histogram from a heavily downsampled decode (no full-size bitmap). */
class Histogram(val red: IntArray, val green: IntArray, val blue: IntArray, val luma: IntArray) {
    companion object {
        fun compute(context: Context, uri: Uri, targetPx: Int = 512): Histogram? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= targetPx) sample *= 2
            val bmp = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return null
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            bmp.recycle()
            val r = IntArray(256); val g = IntArray(256); val b = IntArray(256); val l = IntArray(256)
            for (p in px) {
                val rr = (p shr 16) and 0xFF; val gg = (p shr 8) and 0xFF; val bb = p and 0xFF
                r[rr]++; g[gg]++; b[bb]++
                l[((rr * 299 + gg * 587 + bb * 114) / 1000).coerceIn(0, 255)]++
            }
            Histogram(r, g, b, l)
        }.getOrNull()
    }
}
