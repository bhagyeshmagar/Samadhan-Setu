package `in`.samadhansetu.android.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.theme.TabularMonoStyle
import `in`.samadhansetu.android.ui.viewmodels.LocationState
import `in`.samadhansetu.android.ui.viewmodels.LocationViewModel
import `in`.samadhansetu.android.util.CapturedGeotagPhoto
import `in`.samadhansetu.android.util.ImageGeotagHelper
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/**
 * Vector canvas rendering of the Samadhan Setu Civic Bridge emblem
 * matching frontend/public/icon.svg in both Civic Light and Pitch-Dark Orange modes.
 */
@Composable
fun CivicBridgeEmblem(size: Dp = 36.dp, modifier: Modifier = Modifier) {
    val c = LocalSamadhanColors.current
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val corner = w * 0.22f
        drawRoundRect(
            color        = c.emblemBg,
            cornerRadius = CornerRadius(corner, corner),
        )
        if (c.isDark) {
            drawRoundRect(
                color        = c.accentSaffron.copy(alpha = 0.55f),
                cornerRadius = CornerRadius(corner, corner),
                style        = Stroke(width = w * 0.04f),
            )
        }
        // Bridge Arch
        val archPath = Path().apply {
            moveTo(w * 0.16f, h * 0.69f)
            cubicTo(w * 0.28f, h * 0.44f, w * 0.72f, h * 0.44f, w * 0.84f, h * 0.69f)
        }
        drawPath(
            path  = archPath,
            color = c.emblemArch,
            style = Stroke(width = w * 0.07f, cap = StrokeCap.Round),
        )
        // Deck
        drawLine(
            color       = c.emblemStroke,
            start       = Offset(w * 0.14f, h * 0.67f),
            end         = Offset(w * 0.86f, h * 0.67f),
            strokeWidth = w * 0.055f,
            cap         = StrokeCap.Round,
        )
        // Pillars
        listOf(0.33f, 0.50f, 0.67f).forEach { rx ->
            drawLine(
                color       = c.emblemStroke,
                start       = Offset(w * rx, h * 0.67f),
                end         = Offset(w * rx, h * 0.78f),
                strokeWidth = w * 0.042f,
                cap         = StrokeCap.Round,
            )
        }
        // Sun / Civic Crest
        drawCircle(
            color  = c.emblemDot,
            radius = w * 0.085f,
            center = Offset(w * 0.50f, h * 0.30f),
        )
    }
}

/** 4dp tricolor / dark-saffron top accent bar matching .tricolor-bar in globals.css. */
@Composable
fun TricolorTopAccent() {
    val c = LocalSamadhanColors.current
    val brush = if (c.isDark) {
        Brush.horizontalGradient(
            listOf(Color(0xFFFF7A1A), Color(0xFFFF9442), Color(0xFFFFC078), Color(0xFF34D399))
        )
    } else {
        Brush.horizontalGradient(
            0.0f to c.accentSaffron,
            0.33f to c.accentSaffron,
            0.34f to Color.White,
            0.66f to Color.White,
            0.67f to c.indiaGreen,
            1.0f to c.indiaGreen,
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .background(brush)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SamadhanTopBar(
    title: String,
    subtitle: String? = null,
    onRefresh: (() -> Unit)? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
) {
    val c = LocalSamadhanColors.current
    Column(modifier = Modifier.background(c.bgHeader).statusBarsPadding()) {
        TricolorTopAccent()
        TopAppBar(
            windowInsets = WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor    = c.bgHeader,
                titleContentColor = c.textPrimary,
            ),
            navigationIcon = navigationIcon ?: {
                Box(modifier = Modifier.padding(start = 12.dp, end = 4.dp)) {
                    CivicBridgeEmblem(size = 32.dp)
                }
            },
            title = {
                Column {
                    Text(
                        text     = title,
                        style    = MaterialTheme.typography.titleLarge,
                        color    = if (c.isDark) Color(0xFFFF9E4F) else c.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text     = subtitle,
                            style    = MaterialTheme.typography.bodySmall,
                            color    = c.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            actions = {
                if (onRefresh != null) {
                    IconButton(onClick = onRefresh) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = LocalStrings.current.retry,
                            tint = c.textSecondary,
                        )
                    }
                }
            },
        )
        HorizontalDivider(color = c.border, thickness = 1.dp)
    }
}

@Composable
fun OfflineBanner() {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color    = c.accentSaffronBg,
        border   = BorderStroke(1.dp, c.accentSaffron),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Default.WifiOff, contentDescription = null, tint = c.accentSaffron, modifier = Modifier.size(16.dp))
            Text(s.offlineBanner, style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
        }
    }
}

/** Single-elevation flat governance card with 1px hairline border. */
@Composable
fun FlatGovCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = LocalSamadhanColors.current
    val cardMod = if (onClick != null) modifier.clickable(onClick = onClick) else modifier
    Surface(
        modifier = cardMod.fillMaxWidth(),
        shape    = RoundedCornerShape(10.dp),
        color    = c.bgCard,
        border   = BorderStroke(1.dp, c.border),
    ) {
        Column(modifier = Modifier.padding(14.dp), content = content)
    }
}

@Composable
fun StatusPill(status: String) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val norm = status.trim().lowercase()
    val (fg, bg) = when {
        norm in setOf("resolved", "closed", "inspection_verified") ->
            c.statusResolved to c.statusResolvedBg
        norm in setOf("in_progress", "work_in_progress", "assigned", "inspection_assigned", "team_assigned", "verification_assigned", "inspection_submitted", "resolution_submitted", "verification_submitted") ->
            c.statusProgress to c.statusProgressBg
        norm in setOf("rejected", "escalated", "reopened", "inspection_rework", "redressal_rework") ->
            c.statusCritical to c.statusCriticalBg
        norm.startsWith("appeal") ->
            c.statusAppealed to c.statusAppealedBg
        else ->
            c.statusSubmitted to c.statusSubmittedBg
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(fg))
            Text(
                text  = s.statusLabel(status),
                color = fg,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

/** Unboxed middot-separated metadata strip (Zero-Pill Metadata Discipline). */
@Composable
fun ZeroPillMetaLine(parts: List<String>, modifier: Modifier = Modifier) {
    val c = LocalSamadhanColors.current
    val clean = parts.filter { it.isNotBlank() }
    if (clean.isEmpty()) return
    Text(
        text     = clean.joinToString("  ·  "),
        style    = MaterialTheme.typography.bodySmall.merge(TabularMonoStyle),
        color    = c.textMuted,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
fun GpsStatusStrip(
    state: LocationState,
    onRefresh: () -> Unit,
    onClear: () -> Unit,
) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current

    val (icon, text, color) = when (state) {
        is LocationState.Idle, is LocationState.Requesting ->
            Triple(Icons.Default.LocationSearching, s.gpsDetecting, c.primary)
        is LocationState.Locked -> {
            val acc = state.accuracyM?.let { " · ±${it.toInt()}m" } ?: ""
            val coord = String.format(Locale.US, "%.5f, %.5f", state.lat, state.lng)
            Triple(Icons.Default.LocationOn, "${s.gpsLocked} · $coord$acc", c.indiaGreen)
        }
        is LocationState.Denied ->
            Triple(Icons.Default.LocationOff, s.gpsDeniedFallback, c.warning)
        is LocationState.Cleared ->
            Triple(Icons.Default.LocationOff, s.gpsCleared, c.textMuted)
        is LocationState.Unavailable ->
            Triple(Icons.Default.LocationOff, s.gpsUnavailableFallback, c.textMuted)
    }

    Surface(
        shape  = RoundedCornerShape(8.dp),
        color  = c.bgSection,
        border = BorderStroke(1.dp, c.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text     = text,
                style    = MaterialTheme.typography.bodySmall.merge(TabularMonoStyle),
                color    = color,
                modifier = Modifier.weight(1f),
            )
            if (state is LocationState.Locked) {
                TextButton(onClick = onClear, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(s.clearGps, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                }
                TextButton(onClick = onRefresh, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(s.refreshGps, style = MaterialTheme.typography.labelSmall, color = c.primary)
                }
            } else if (state !is LocationState.Requesting) {
                TextButton(onClick = onRefresh, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(s.allowRetryGps, style = MaterialTheme.typography.labelSmall, color = c.primary)
                }
            }
        }
    }
}

/**
 * Reusable live geotagged camera evidence section matching web GeotaggedCameraCapture.
 * Launches rear camera via FileProvider, fetches live GPS coordinates, burns coordinates
 * + timestamp watermark into JPEG, and displays captured photo strip.
 */
@Composable
fun GeotaggedCameraCaptureSection(
    photos: List<CapturedGeotagPhoto>,
    onPhotoAdded: (CapturedGeotagPhoto) -> Unit,
    onPhotoRemoved: (Int) -> Unit,
    locationViewModel: LocationViewModel,
    maxPhotos: Int = 3,
    enabled: Boolean = true,
) {
    val context = LocalContext.current
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val locState by locationViewModel.locationState.collectAsState()

    var pendingFile by remember { mutableStateOf<File?>(null) }
    var processing by remember { mutableStateOf(false) }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val raw = pendingFile
        pendingFile = null
        if (success && raw != null) {
            scope.launch {
                processing = true
                val locked = (locState as? LocationState.Locked)
                    ?: locationViewModel.awaitQuickFix(context, timeoutMs = 4500L)
                val stamped = ImageGeotagHelper.processAndStampPhoto(
                    context     = context,
                    sourceFile  = raw,
                    lat         = locked?.lat,
                    lng         = locked?.lng,
                    accuracyM   = locked?.accuracyM,
                    addressHint = locked?.addressHint,
                )
                if (stamped != null) onPhotoAdded(stamped)
                processing = false
            }
        }
    }

    fun startCamera() {
        val (file, uri) = ImageGeotagHelper.createCaptureDestination(context)
        pendingFile = file
        cameraLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startCamera()
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (photos.size < maxPhotos) {
            OutlinedButton(
                onClick = {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                        == PackageManager.PERMISSION_GRANTED
                    ) {
                        startCamera()
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                enabled  = enabled && !processing,
                shape    = RoundedCornerShape(10.dp),
                border   = BorderStroke(1.5.dp, c.borderMid),
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp),
            ) {
                if (processing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, tint = c.primary)
                    Spacer(Modifier.width(8.dp))
                }
                Column(horizontalAlignment = Alignment.Start) {
                    Text(
                        "${s.captureGeotaggedPhoto} (${photos.size}/$maxPhotos)",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.textPrimary,
                    )
                    Text(
                        s.cameraPolicyHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                }
            }
        }

        if (photos.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(photos) { idx, photo ->
                    Box(
                        modifier = Modifier
                            .size(width = 112.dp, height = 96.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.bgSection)
                    ) {
                        AsyncImage(
                            model              = photo.uri,
                            contentDescription = s.liveGeotagPhotos,
                            contentScale       = ContentScale.Crop,
                            modifier           = Modifier.fillMaxSize(),
                        )
                        if (photo.lat != null && photo.lng != null) {
                            Surface(
                                color    = Color.Black.copy(alpha = 0.78f),
                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                            ) {
                                Text(
                                    text     = String.format(Locale.US, "%.4f, %.4f", photo.lat, photo.lng),
                                    style    = TabularMonoStyle.copy(fontSize = 9.sp),
                                    color    = Color(0xFFFF9442),
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick  = { onPhotoRemoved(idx) },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(c.error),
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ErrorBannerWithRetry(message: String, onRetry: () -> Unit) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Default.Error, contentDescription = null, tint = c.error, modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(10.dp))
        Text(message, color = c.error, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(14.dp))
        Button(onClick = onRetry) { Text(s.retry) }
    }
}

@Composable
fun EmptyStateView(message: String) {
    val c = LocalSamadhanColors.current
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(message, style = MaterialTheme.typography.bodyLarge, color = c.textMuted)
    }
}
