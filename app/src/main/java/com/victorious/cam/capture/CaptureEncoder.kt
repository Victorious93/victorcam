package com.victorious.cam.capture

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.OutputStream

/** Decodes user-picked stills safely and writes JPEGs, which is what camera-intent callers expect. */
object CaptureEncoder {

    /** Decode [uri] sampled to <= [CaptureMath.MAX_STILL_EDGE], upright per EXIF. Null if not an image. */
    fun decodeUpright(resolver: ContentResolver, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = CaptureMath.sampleSize(bounds.outWidth, bounds.outHeight, CaptureMath.MAX_STILL_EDGE)
        }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val orientation = try {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        return rotate(decoded, CaptureMath.rotationForExif(orientation))
    }

    fun rotate(src: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return src
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out !== src) src.recycle()
        return out
    }

    /** Writes [bitmap] as JPEG (EXIF/location metadata from the source is not carried over). */
    fun writeJpeg(bitmap: Bitmap, out: OutputStream): Boolean =
        bitmap.compress(Bitmap.CompressFormat.JPEG, CaptureMath.JPEG_QUALITY, out)

    /** Aspect-correct small thumbnail for the result Intent's "data" extra. */
    fun thumbnail(bitmap: Bitmap): Bitmap {
        val size = CaptureMath.fitWithin(bitmap.width, bitmap.height, CaptureMath.THUMBNAIL_EDGE)
        return Bitmap.createScaledBitmap(bitmap, size.width, size.height, true)
    }
}
