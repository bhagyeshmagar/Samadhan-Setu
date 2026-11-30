package `in`.samadhansetu.android.ui.screens.citizen

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import `in`.samadhansetu.android.ui.components.*
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.theme.TabularMonoStyle
import `in`.samadhansetu.android.ui.viewmodels.ComplaintViewModel
import `in`.samadhansetu.android.ui.viewmodels.LocationState
import `in`.samadhansetu.android.ui.viewmodels.LocationViewModel
import `in`.samadhansetu.android.ui.viewmodels.UiResource
import `in`.samadhansetu.android.util.CapturedGeotagPhoto
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun LodgeGrievanceScreen(
    complaintViewModel: ComplaintViewModel,
    locationViewModel: LocationViewModel,
    onSubmitted: (complaintId: String) -> Unit,
) {
    val context = LocalContext.current
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()

    val lodgeState by complaintViewModel.lodgeState.collectAsState()
    val aiPreview by complaintViewModel.aiPreview.collectAsState()
    val locState by locationViewModel.locationState.collectAsState()

    var title          by remember { mutableStateOf("") }
    var description    by remember { mutableStateOf("") }
    var locationText   by remember { mutableStateOf("") }
    var wardText       by remember { mutableStateOf("") }
    var addressEdited  by remember { mutableStateOf(false) }
    var wardEdited     by remember { mutableStateOf(false) }
    var isPublic       by remember { mutableStateOf(true) }
    var photos         by remember { mutableStateOf<List<CapturedGeotagPhoto>>(emptyList()) }
    var acquiringOnSub by remember { mutableStateOf(false) }

    val locPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) locationViewModel.requestLocation(context)
        else locationViewModel.markDenied()
    }

    // Auto-request GPS on screen entry without blocking form edits
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED
        ) {
            if (locState is LocationState.Idle) {
                locationViewModel.requestLocation(context)
            }
        } else {
            locPermLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    // Apply reverse-geocoded street hint only when user hasn't typed a manual address yet
    LaunchedEffect(locState) {
        val locked = locState as? LocationState.Locked ?: return@LaunchedEffect
        if (!addressEdited) {
            locationText = locked.addressHint?.takeIf { it.isNotBlank() }
                ?: "GPS: ${"%.5f".format(locked.lat)}, ${"%.5f".format(locked.lng)}"
        }
        if (!wardEdited && !locked.wardHint.isNullOrBlank()) {
            wardText = locked.wardHint
        }
    }

    // Debounced AI category/priority preview matching web LodgeGrievance
    LaunchedEffect(description) {
        if (description.trim().length >= 15) {
            delay(900)
            complaintViewModel.previewAi(description)
        }
    }

    LaunchedEffect(lodgeState) {
        if (lodgeState is UiResource.Success) {
            val createdId = (lodgeState as UiResource.Success).data.id
            complaintViewModel.resetLodgeState()
            onSubmitted(createdId)
        }
    }

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar              = { SamadhanTopBar(title = s.lodgeTitle) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ─── Issue Summary & Description ──────────────────────────────────
            FlatGovCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value         = title,
                        onValueChange = { title = it },
                        label         = { Text(s.subjectTitle) },
                        singleLine    = true,
                        modifier      = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value         = description,
                        onValueChange = { description = it },
                        label         = { Text(s.description) },
                        minLines      = 3,
                        modifier      = Modifier.fillMaxWidth(),
                    )
                    aiPreview?.let { ai ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = c.bgSection,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text(s.aiPreviewTitle, style = MaterialTheme.typography.labelSmall, color = c.primary)
                                Spacer(Modifier.height(4.dp))
                                val confPct = if (ai.confidence <= 1.0) (ai.confidence * 100).toInt() else ai.confidence.toInt()
                                Text(
                                    "${ai.category}  ·  ${ai.priority.uppercase()}  ·  $confPct%",
                                    style = MaterialTheme.typography.bodySmall.merge(TabularMonoStyle),
                                    color = c.textPrimary,
                                )
                            }
                        }
                    }
                }
            }

            // ─── Auto-Geolocated Address & Independent Clear/Refresh ──────────
            FlatGovCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value         = locationText,
                        onValueChange = { addressEdited = true; locationText = it },
                        label         = { Text(s.streetAddress) },
                        singleLine    = true,
                        modifier      = Modifier.fillMaxWidth(),
                    )
                    GpsStatusStrip(
                        state     = locState,
                        onRefresh = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                                == PackageManager.PERMISSION_GRANTED
                            ) {
                                locationViewModel.requestLocation(context)
                            } else {
                                locPermLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                            }
                        },
                        onClear   = { locationViewModel.clearLocation() },
                    )
                    OutlinedTextField(
                        value         = wardText,
                        onValueChange = { wardEdited = true; wardText = it },
                        label         = { Text(s.wardArea) },
                        singleLine    = true,
                        modifier      = Modifier.fillMaxWidth(),
                    )
                }
            }

            // ─── Live Geotagged Camera Evidence ───────────────────────────────
            FlatGovCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GeotaggedCameraCaptureSection(
                        photos            = photos,
                        onPhotoAdded      = { photo -> photos = (photos + photo).take(3) },
                        onPhotoRemoved    = { idx -> photos = photos.filterIndexed { i, _ -> i != idx } },
                        locationViewModel = locationViewModel,
                        maxPhotos         = 3,
                        enabled           = lodgeState !is UiResource.Loading && !acquiringOnSub,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(s.makePublic, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        Switch(checked = isPublic, onCheckedChange = { isPublic = it })
                    }
                }
            }

            if (lodgeState is UiResource.Error) {
                Text(
                    (lodgeState as UiResource.Error).message,
                    color = c.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            val busy = lodgeState is UiResource.Loading || acquiringOnSub
            val formValid = title.trim().length >= 5 && description.trim().length >= 10 && locationText.trim().length >= 3

            Button(
                onClick = {
                    scope.launch {
                        acquiringOnSub = true
                        val locked = (locState as? LocationState.Locked)
                            ?: locationViewModel.awaitQuickFix(context, timeoutMs = 4500L)
                        acquiringOnSub = false
                        complaintViewModel.submitComplaint(
                            title       = title,
                            description = description,
                            location    = locationText,
                            ward        = wardText,
                            latitude    = locked?.lat,
                            longitude   = locked?.lng,
                            isPublic    = isPublic,
                            imageFiles  = photos.map { it.file },
                        )
                    }
                },
                enabled  = formValid && !busy,
                shape    = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = c.primaryInk)
                } else {
                    Text(s.submitGrievance)
                }
            }
        }
    }
}
