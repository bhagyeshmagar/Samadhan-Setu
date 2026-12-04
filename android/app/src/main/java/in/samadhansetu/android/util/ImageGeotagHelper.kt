package `in`.samadhansetu.android.util

import android.content.Context
import android.graphics.*
import android.location.Address
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import `in`.samadhansetu.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import kotlin.coroutines.resume
import kotlin.math.*

data class CapturedGeotagPhoto(
    val file: File,
    val uri: Uri,
    val lat: Double?,
    val lng: Double?,
    val accuracyM: Float?,
    val capturedAtIso: String,
)

private data class ResolvedPlace(
    val cityLine: String,
    val fullAddress: String,
)

/**
 * Helper for live in-app camera capture using [FileProvider] and GPS Map Camera
 * style watermarked JPEG encoding matching the web [GeotaggedCameraCapture] component.
 */
object ImageGeotagHelper {

    private const val MAX_DIMENSION = 1280
    private const val STALE_CACHE_MS = 30L * 60L * 1000L

    fun createCaptureDestination(context: Context): Pair<File, Uri> {
        val dir = context.externalCacheDir ?: context.cacheDir
        pruneStaleCacheFiles(dir)
        val file = File(dir, "samadhan_raw_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            file,
        )
        return file to uri
    }

    private fun pruneStaleCacheFiles(dir: File) {
        val cutoff = System.currentTimeMillis() - STALE_CACHE_MS
        dir.listFiles()?.forEach { f ->
            if ((f.name.startsWith("samadhan_raw_") || f.name.startsWith("samadhan_geotag_")) &&
                f.lastModified() < cutoff
            ) {
                runCatching { f.delete() }
            }
        }
    }

    /**
     * Loads the captured JPEG, applies EXIF orientation correction, scales down
     * to <= 1600px, burns the GPS Map Camera style satellite thumbnail, address,
     * Lat/Long, timestamp, and badge onto the photo, and writes a clean JPEG file.
     */
    suspend fun processAndStampPhoto(
        context: Context,
        sourceFile: File,
        lat: Double?,
        lng: Double?,
        accuracyM: Float?,
        addressHint: String? = null,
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

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inMutable = true
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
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

        // Reuse scaled bitmap in-place when already mutable ARGB_8888 to cut peak heap in half
        val mutable = if (scaled.isMutable && scaled.config == Bitmap.Config.ARGB_8888) {
            scaled
        } else {
            scaled.copy(Bitmap.Config.ARGB_8888, true).also { scaled.recycle() }
        }

        val hasCoords = lat != null && lng != null
        val place = if (hasCoords) {
            resolveAddress(context.applicationContext, lat!!, lng!!, addressHint)
        } else {
            ResolvedPlace(
                cityLine = "Location Pending",
                fullAddress = addressHint?.takeIf { it.isNotBlank() } ?: "GPS coordinates unavailable",
            )
        }
        val mapTile = if (hasCoords) fetchSatelliteTile(lat!!, lng!!) else null

        drawGpsMapCameraOverlay(
            canvas = Canvas(mutable),
            width = mutable.width.toFloat(),
            height = mutable.height.toFloat(),
            lat = lat,
            lng = lng,
            accuracyM = accuracyM,
            place = place,
            satelliteTile = mapTile,
        )
        mapTile?.recycle()

        val now = Date()
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        val dir = context.externalCacheDir ?: context.cacheDir
        val outFile = File(dir, "samadhan_geotag_${System.currentTimeMillis()}.jpg")
        FileOutputStream(outFile).use { fos ->
            mutable.compress(Bitmap.CompressFormat.JPEG, 84, fos)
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

    private fun drawGpsMapCameraOverlay(
        canvas: Canvas,
        width: Float,
        height: Float,
        lat: Double?,
        lng: Double?,
        accuracyM: Float?,
        place: ResolvedPlace,
        satelliteTile: Bitmap?,
    ) {
        val shortSide = minOf(width, height)
        val margin = maxOf(10f, shortSide * 0.016f)
        val gap = maxOf(8f, shortSide * 0.012f)
        val cardRadius = maxOf(8f, shortSide * 0.015f)

        // Typography scaled cleanly to image resolution
        val citySize = (shortSide * 0.036f).coerceIn(18f, 44f)
        val addrSize = (shortSide * 0.024f).coerceIn(13f, 29f)
        val metaSize = (shortSide * 0.025f).coerceIn(14f, 30f)
        val badgeSize = (shortSide * 0.026f).coerceIn(14f, 30f)

        val mapW = (width * 0.21f).coerceIn(110f, 310f)
        val cardX = margin + mapW + gap
        val cardW = (width - cardX - margin).coerceAtLeast(160f)
        val cardPadX = maxOf(12f, cardW * 0.026f)
        val cardPadY = maxOf(10f, shortSide * 0.016f)
        val innerTextW = (cardW - cardPadX * 2f).toInt().coerceAtLeast(80)

        val cityPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = citySize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val addrPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(242, 244, 248)
            textSize = addrSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = metaSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }

        val cityLayout = buildStaticLayout(place.cityLine, cityPaint, innerTextW, maxLines = 1)
        val addrLayout = buildStaticLayout(place.fullAddress, addrPaint, innerTextW, maxLines = 2)

        val accNote = accuracyM?.let { " (±${it.toInt()}m)" } ?: ""
        val latText = if (lat != null) String.format(Locale.US, "Lat %.6f°", lat) else "Lat Unavailable"
        val lngText = if (lng != null) String.format(Locale.US, "Long %.6f°%s", lng, accNote) else "Long Unavailable"
        val timeText = formatDisplayTimestamp()

        val lineGap = maxOf(4f, shortSide * 0.006f)
        val metaLineH = metaPaint.fontMetrics.let { it.descent - it.ascent }
        val cardH = cardPadY * 2f +
            cityLayout.height + lineGap +
            addrLayout.height + lineGap * 1.4f +
            metaLineH * 3f + lineGap * 2.4f

        val barTop = height - margin - cardH
        val barBottom = height - margin

        // 1. Mini satellite map thumbnail at bottom-left
        val mapRect = RectF(margin, barTop, margin + mapW, barBottom)
        drawMiniMapThumbnail(canvas, mapRect, satelliteTile, maxOf(4f, cardRadius * 0.5f))

        // 2. Dark translucent info card to the right of the mini-map
        val cardRect = RectF(cardX, barTop, width - margin, barBottom)
        val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(182, 16, 18, 22)
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(cardRect, cardRadius, cardRadius, cardBgPaint)

        // Subtle hairline border around dark card for readability
        val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(60, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        canvas.drawRoundRect(cardRect, cardRadius, cardRadius, cardBorderPaint)

        // Draw card text lines
        var curY = barTop + cardPadY
        canvas.save()
        canvas.translate(cardX + cardPadX, curY)
        cityLayout.draw(canvas)
        canvas.restore()
        curY += cityLayout.height + lineGap

        canvas.save()
        canvas.translate(cardX + cardPadX, curY)
        addrLayout.draw(canvas)
        canvas.restore()
        curY += addrLayout.height + lineGap * 1.4f

        val ascentOffset = -metaPaint.fontMetrics.ascent
        canvas.drawText(latText, cardX + cardPadX, curY + ascentOffset, metaPaint)
        curY += metaLineH + lineGap
        canvas.drawText(lngText, cardX + cardPadX, curY + ascentOffset, metaPaint)
        curY += metaLineH + lineGap
        canvas.drawText(timeText, cardX + cardPadX, curY + ascentOffset, metaPaint)

        // 3. Top-right "GPS Map Camera" pill badge right above the dark card
        val badgeText = "GPS Map Camera"
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = badgeSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val iconSize = badgeSize * 1.15f
        val pillPadX = badgeSize * 0.65f
        val pillPadY = badgeSize * 0.35f
        val iconGap = badgeSize * 0.45f
        val textW = badgeTextPaint.measureText(badgeText)
        val pillW = pillPadX * 2f + iconSize + iconGap + textW
        val pillH = pillPadY * 2f + badgeSize * 1.15f
        val pillGap = maxOf(6f, shortSide * 0.01f)
        val pillRect = RectF(
            width - margin - pillW,
            barTop - pillGap - pillH,
            width - margin,
            barTop - pillGap,
        )

        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(185, 16, 18, 24)
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(pillRect, maxOf(6f, cardRadius * 0.7f), maxOf(6f, cardRadius * 0.7f), pillPaint)

        // Camera / globe badge icon inside pill
        val iconLeft = pillRect.left + pillPadX
        val iconTop = pillRect.centerY() - iconSize / 2f
        val iconRect = RectF(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
        val iconBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(37, 99, 235)
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(iconRect, iconSize * 0.22f, iconSize * 0.22f, iconBgPaint)
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(250, 204, 21)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(iconRect.centerX(), iconRect.centerY(), iconSize * 0.30f, ringPaint)
        val lensPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(iconRect.centerX(), iconRect.centerY(), iconSize * 0.16f, lensPaint)

        val fm = badgeTextPaint.fontMetrics
        val badgeTextY = pillRect.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(badgeText, iconLeft + iconSize + iconGap, badgeTextY, badgeTextPaint)
    }

    private fun drawMiniMapThumbnail(
        canvas: Canvas,
        rect: RectF,
        satelliteTile: Bitmap?,
        radius: Float,
    ) {
        canvas.save()
        val clipPath = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        canvas.clipPath(clipPath)

        if (satelliteTile != null) {
            val srcSize = minOf(satelliteTile.width, satelliteTile.height)
            // Center crop the 256x256 tile cleanly into rect proportions
            val aspect = rect.width() / rect.height().coerceAtLeast(1f)
            val cropW: Int
            val cropH: Int
            if (aspect >= 1f) {
                cropW = srcSize
                cropH = (srcSize / aspect).toInt().coerceAtLeast(1)
            } else {
                cropH = srcSize
                cropW = (srcSize * aspect).toInt().coerceAtLeast(1)
            }
            val left = ((satelliteTile.width - cropW) / 2).coerceAtLeast(0)
            val top = ((satelliteTile.height - cropH) / 2).coerceAtLeast(0)
            val srcRect = Rect(left, top, left + cropW, top + cropH)
            canvas.drawBitmap(satelliteTile, srcRect, rect, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            // Procedural aerial terrain / street map fallback when offline
            val landPaint = Paint().apply { color = Color.rgb(42, 54, 48) }
            canvas.drawRect(rect, landPaint)

            val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(66, 75, 68) }
            val pad = rect.width() * 0.08f
            canvas.drawRect(rect.left + pad, rect.top + pad, rect.left + rect.width() * 0.44f, rect.top + rect.height() * 0.42f, blockPaint)
            canvas.drawRect(rect.left + rect.width() * 0.56f, rect.top + pad * 1.4f, rect.right - pad, rect.top + rect.height() * 0.48f, blockPaint)
            canvas.drawRect(rect.left + pad * 1.3f, rect.top + rect.height() * 0.56f, rect.left + rect.width() * 0.46f, rect.bottom - pad * 1.5f, blockPaint)

            val parkPaint = Paint().apply { color = Color.rgb(34, 72, 48) }
            canvas.drawRect(rect.left + rect.width() * 0.54f, rect.top + rect.height() * 0.58f, rect.right - pad, rect.bottom - pad, parkPaint)

            val roadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(112, 118, 126)
                strokeWidth = maxOf(3f, rect.width() * 0.045f)
            }
            canvas.drawLine(rect.left, rect.top + rect.height() * 0.49f, rect.right, rect.top + rect.height() * 0.53f, roadPaint)
            canvas.drawLine(rect.left + rect.width() * 0.50f, rect.top, rect.left + rect.width() * 0.49f, rect.bottom, roadPaint)
        }

        // Red Google Maps style teardrop location pin centered on the thumbnail
        val cx = rect.centerX()
        val cy = rect.centerY()
        val pinR = (minOf(rect.width(), rect.height()) * 0.13f).coerceIn(7f, 18f)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 0, 0, 0)
            style = Paint.Style.FILL
        }
        canvas.drawOval(RectF(cx - pinR * 0.7f, cy + pinR * 1.15f, cx + pinR * 0.7f, cy + pinR * 1.65f), shadowPaint)

        val pinPath = Path().apply {
            val circleCenterY = cy - pinR * 0.35f
            addCircle(cx, circleCenterY, pinR, Path.Direction.CW)
            moveTo(cx - pinR * 0.85f, circleCenterY + pinR * 0.45f)
            lineTo(cx, cy + pinR * 1.35f)
            lineTo(cx + pinR * 0.85f, circleCenterY + pinR * 0.45f)
            close()
        }
        val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(229, 57, 53)
            style = Paint.Style.FILL
        }
        canvas.drawPath(pinPath, pinPaint)

        val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(120, 20, 20)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy - pinR * 0.35f, pinR * 0.36f, holePaint)

        // Subtle "Maps" / attribution badge at bottom-left of thumbnail
        val mapLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 255, 255, 255)
            textSize = (rect.height() * 0.12f).coerceIn(10f, 18f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(2f, 1f, 1f, Color.BLACK)
        }
        canvas.drawText(
            if (satelliteTile != null) "Satellite" else "GPS Map",
            rect.left + maxOf(6f, rect.width() * 0.05f),
            rect.bottom - maxOf(6f, rect.height() * 0.06f),
            mapLabelPaint,
        )

        canvas.restore()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        canvas.drawRoundRect(rect, radius, radius, borderPaint)
    }

    private fun buildStaticLayout(
        text: String,
        paint: TextPaint,
        maxWidth: Int,
        maxLines: Int,
    ): StaticLayout {
        return StaticLayout.Builder
            .obtain(text, 0, text.length, paint, maxWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.08f)
            .setMaxLines(maxLines)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()
    }

    private fun formatDisplayTimestamp(): String {
        val now = Date()
        val dtFmt = SimpleDateFormat("dd/MM/yy hh:mm a", Locale.ENGLISH)
        val tzMin = TimeZone.getDefault().getOffset(now.time) / 60000
        val sign = if (tzMin >= 0) "+" else "-"
        val absMin = abs(tzMin)
        val tzText = String.format(Locale.US, "GMT %s%02d:%02d", sign, absMin / 60, absMin % 60)
        return "${dtFmt.format(now)} $tzText"
    }

    private suspend fun resolveAddress(
        context: Context,
        lat: Double,
        lng: Double,
        addressHint: String?,
    ): ResolvedPlace {
        val address: Address? = withTimeoutOrNull(2500L) {
            if (!Geocoder.isPresent()) return@withTimeoutOrNull null
            val geocoder = Geocoder(context, Locale.getDefault())
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocation(lat, lng, 1) { list ->
                            if (cont.isActive) cont.resume(list.firstOrNull())
                        }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(lat, lng, 1)?.firstOrNull()
                }
            } catch (_: Exception) {
                null
            }
        }

        if (address != null) {
            val city = address.locality ?: address.subAdminArea ?: address.subLocality
            val state = address.adminArea
            val country = address.countryName
            val cityLine = listOfNotNull(city, state, country)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(", ")
                .ifBlank { "Location Verified" }

            val fullAddr = address.getAddressLine(0)?.takeIf { it.isNotBlank() }
                ?: listOfNotNull(
                    address.thoroughfare ?: address.featureName,
                    address.subLocality,
                    address.locality,
                    address.adminArea,
                    address.postalCode,
                    address.countryName,
                ).distinct().joinToString(", ").ifBlank {
                    String.format(Locale.US, "%.6f, %.6f", lat, lng)
                }

            return ResolvedPlace(cityLine = cityLine, fullAddress = fullAddr)
        }

        val hintParts = addressHint?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val fallbackCity = if (hintParts.size >= 2) {
            hintParts.takeLast(minOf(3, hintParts.size)).joinToString(", ")
        } else {
            "GPS Location Verified"
        }
        val fallbackAddr = addressHint?.takeIf { it.isNotBlank() }
            ?: String.format(Locale.US, "%.6f, %.6f", lat, lng)
        return ResolvedPlace(cityLine = fallbackCity, fullAddress = fallbackAddr)
    }

    /**
     * Fetches a 256x256 public satellite tile centered around (lat, lng) at zoom 17
     * so the red location pin sits at the site's actual aerial footprint.
     * Falls back to null quickly on timeout/offline so capture never stalls.
     */
    private suspend fun fetchSatelliteTile(lat: Double, lng: Double): Bitmap? = withTimeoutOrNull(2500L) {
        runCatching {
            val zoom = 17
            val n = 1 shl zoom
            val latRad = Math.toRadians(lat.coerceIn(-85.0, 85.0))
            val exactX = (lng + 180.0) / 360.0 * n
            val exactY = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
            val tileX = exactX.toInt().coerceIn(0, n - 1)
            val tileY = exactY.toInt().coerceIn(0, n - 1)

            val tileUrl = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$zoom/$tileY/$tileX"
            val conn = (URL(tileUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 2000
                readTimeout = 2200
                requestMethod = "GET"
                setRequestProperty("User-Agent", "SamadhanSetuAndroid/1.0")
            }
            try {
                if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                    conn.inputStream.use { stream -> BitmapFactory.decodeStream(stream) }
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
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
