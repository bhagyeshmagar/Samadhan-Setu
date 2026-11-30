package `in`.samadhansetu.android.util

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import `in`.samadhansetu.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

data class CapturedGeotagPhoto(
    val file: File,
    val uri: Uri,
    val lat: Double?,
    val lng: Double?,
    val accuracyM: Float?,
    val capturedAtIso: String,
)

/**
 * Helper for live in-app camera capture using [FileProvider] and watermarked
 * JPEG encoding matching the web [GeotaggedCameraCapture] component.
 */
object ImageGeotagHelper {

    private const val MAX_DIMENSION = 1600

    fun createCaptureDestination(context: Context): Pair<File, Uri> {
        val dir = context.externalCacheDir ?: context.cacheDir
        val file = File(dir, "samadhan_raw_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            file,
        )
        return file to uri
    }

    /**
     * Loads the captured JPEG, applies EXIF orientation correction, scales down
     * to <= 1600px, burns the high-contrast Samadhan Setu GPS watermark strip,
     * and writes a clean compressed JPEG file.
     */
    suspend fun processAndStampPhoto(
        context: Context,
        sourceFile: File,
        lat: Double?,
        lng: Double?,
        accuracyM: Float?,
    ): CapturedGeotagPhoto? = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return@withContext null

        val orientation = runCatching {
            ExifInterface(sourceFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, opts)
        val sampleSize = computeSampleSize(opts.outWidth, opts.outHeight, MAX_DIMENSION)

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val rawBitmap = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOpts)
            ?: return@withContext null

        val upright = applyOrientation(rawBitmap, orientation)
        if (upright !== rawBitmap) rawBitmap.recycle()

        val scale = minOf(1f, MAX_DIMENSION.toFloat() / maxOf(upright.width, upright.height))
        val targetW = (upright.width * scale).toInt().coerceAtLeast(1)
        val targetH = (upright.height * scale).toInt().coerceAtLeast(1)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(upright, targetW, targetH, true).also {
                if (it !== upright) upright.recycle()
            }
        } else {
            upright
        }

        val mutable = scaled.copy(Bitmap.Config.ARGB_8888, true)
        scaled.recycle()

        val canvas = Canvas(mutable)
        val barH = maxOf(72, (mutable.height * 0.11f).toInt()).toFloat()

        // Watermark footer matching web GeotaggedCameraCapture.jsx
        val barPaint = Paint().apply {
            color = Color.argb(214, 5, 4, 3)
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, mutable.height - barH, mutable.width.toFloat(), mutable.height.toFloat(), barPaint)

        // Saffron top hairline accent (#FF9442)
        val accentPaint = Paint().apply {
            color = Color.rgb(255, 148, 66)
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, mutable.height - barH, mutable.width.toFloat(), mutable.height - barH + 4f, accentPaint)

        val padX = maxOf(16f, mutable.width * 0.024f)
        val titleSize = maxOf(16f, barH * 0.24f)
        val metaSize = maxOf(14f, barH * 0.21f)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 148, 66)
            textSize = titleSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(
            "SAMADHAN SETU · LIVE GEOTAGGED EVIDENCE",
            padX,
            mutable.height - barH + titleSize + 12f,
            titlePaint,
        )

        val nowFormat = SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.ENGLISH)
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val now = Date()
        val latText = if (lat != null && lng != null) {
            val acc = accuracyM?.let { " (±${it.toInt()}m)" } ?: ""
            String.format(Locale.US, "GPS %.6f, %.6f%s", lat, lng, acc)
        } else {
            "GPS Pending · Manual Address Verified"
        }

        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(245, 239, 230)
            textSize = metaSize
            typeface = Typeface.MONOSPACE
        }
        canvas.drawText(
            "$latText  |  ${nowFormat.format(now)}",
            padX,
            mutable.height - maxOf(14f, barH * 0.22f),
            metaPaint,
        )

        val dir = context.externalCacheDir ?: context.cacheDir
        val outFile = File(dir, "samadhan_geotag_${System.currentTimeMillis()}.jpg")
        FileOutputStream(outFile).use { fos ->
            mutable.compress(Bitmap.CompressFormat.JPEG, 88, fos)
        }
        mutable.recycle()
        sourceFile.delete()

        val outUri = FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            outFile,
        )
        CapturedGeotagPhoto(
            file          = outFile,
            uri           = outUri,
            lat           = lat,
            lng           = lng,
            accuracyM     = accuracyM,
            capturedAtIso = isoFormat.format(now),
        )
    }

    private fun computeSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        while (width / sample > maxDim * 2 || height / sample > maxDim * 2) {
            sample *= 2
        }
        return sample
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90  -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL   -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
