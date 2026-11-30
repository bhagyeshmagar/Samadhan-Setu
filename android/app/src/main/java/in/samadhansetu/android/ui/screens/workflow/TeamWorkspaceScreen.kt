package `in`.samadhansetu.android.ui.screens.workflow

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import `in`.samadhansetu.android.data.model.WorkflowComplaint
import `in`.samadhansetu.android.ui.components.*
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.viewmodels.LocationState
import `in`.samadhansetu.android.ui.viewmodels.LocationViewModel
import `in`.samadhansetu.android.ui.viewmodels.RoleWorkspacesViewModel
import `in`.samadhansetu.android.ui.viewmodels.UiResource
import `in`.samadhansetu.android.util.CapturedGeotagPhoto
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeamWorkspaceScreen(
    vm: RoleWorkspacesViewModel,
    locationViewModel: LocationViewModel,
) {
    val context = LocalContext.current
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val state by vm.teamState.collectAsState()
    val busy by vm.busy.collectAsState()
    val feedback by vm.feedback.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    val locPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) locationViewModel.requestLocation(context, resolveAddress = false)
    }

    LaunchedEffect(Unit) {
        vm.loadTeamDashboard()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED
        ) {
            locationViewModel.requestLocation(context, resolveAddress = false)
        } else {
            locPerm.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    LaunchedEffect(feedback) {
        val msg = feedback ?: return@LaunchedEffect
        snackbar.showSnackbar(msg)
        vm.clearFeedback()
    }

    var resolvingComplaint by remember { mutableStateOf<WorkflowComplaint?>(null) }
    var inspectedComplaint by remember { mutableStateOf<WorkflowComplaint?>(null) }

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost        = { SnackbarHost(snackbar) },
        topBar = {
            SamadhanTopBar(
                title     = s.teamDeskTitle,
                subtitle  = (state as? UiResource.Success)?.data?.team?.name,
                onRefresh = { vm.loadTeamDashboard() },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state is UiResource.Loading || busy,
            onRefresh    = { vm.loadTeamDashboard() },
            modifier     = Modifier.fillMaxSize().padding(padding),
        ) {
            when (val res = state) {
                is UiResource.Error -> ErrorBannerWithRetry(res.message) { vm.loadTeamDashboard() }
                is UiResource.Success -> {
                    val items = res.data.complaints
                    if (items.isEmpty()) {
                        EmptyStateView(s.noGrievances)
                    } else {
                        LazyColumn(
                            contentPadding      = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(items, key = { it.id }) { wc ->
                                val st = wc.status.lowercase()
                                val (actionLabel, handler) = when (st) {
                                    "team_assigned" -> s.startWork to { vm.teamStartWork(wc.id) }
                                    "work_in_progress", "redressal_rework" ->
                                        s.submitResolution to { resolvingComplaint = wc }
                                    else -> null to null
                                }
                                WorkflowComplaintCard(
                                    wc          = wc,
                                    onOpen      = { inspectedComplaint = wc },
                                    actionLabel = actionLabel,
                                    onAction    = handler,
                                )
                            }
                        }
                    }

                    inspectedComplaint?.let { detail ->
                        WorkflowComplaintDetailDialog(wc = detail, onDismiss = { inspectedComplaint = null })
                    }

                    resolvingComplaint?.let { target ->
                        TeamResolutionDialog(
                            wc                = target,
                            vm                = vm,
                            locationViewModel = locationViewModel,
                            onDismiss         = { resolvingComplaint = null },
                        )
                    }
                }
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun TeamResolutionDialog(
    wc: WorkflowComplaint,
    vm: RoleWorkspacesViewModel,
    locationViewModel: LocationViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = LocalStrings.current
    val locState by locationViewModel.locationState.collectAsState()

    var atrNotes  by remember { mutableStateOf("") }
    var materials by remember { mutableStateOf("") }
    var photos    by remember { mutableStateOf<List<CapturedGeotagPhoto>>(emptyList()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.submitResolution) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(wc.displayNumber, style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value         = atrNotes,
                    onValueChange = { atrNotes = it },
                    label         = { Text(s.atrNotes) },
                    minLines      = 2,
                    modifier      = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value         = materials,
                    onValueChange = { materials = it },
                    label         = { Text(s.materialsUsed) },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth(),
                )
                GeotaggedCameraCaptureSection(
                    photos            = photos,
                    onPhotoAdded      = { photos = (photos + it).take(4) },
                    onPhotoRemoved    = { idx -> photos = photos.filterIndexed { i, _ -> i != idx } },
                    locationViewModel = locationViewModel,
                    maxPhotos         = 4,
                )
            }
        },
        confirmButton = {
            Button(
                enabled = atrNotes.isNotBlank() && photos.isNotEmpty(),
                onClick = {
                    scope.launch {
                        val locked = (locState as? LocationState.Locked)
                            ?: locationViewModel.awaitQuickFix(context, timeoutMs = 4500L)
                        vm.teamSubmitResolution(
                            complaintId   = wc.id,
                            files         = photos.map { it.file },
                            atrNotes      = atrNotes,
                            materialsUsed = materials,
                            lat           = locked?.lat ?: photos.firstOrNull()?.lat,
                            lng           = locked?.lng ?: photos.firstOrNull()?.lng,
                            accuracyM     = locked?.accuracyM,
                        )
                        onDismiss()
                    }
                },
            ) { Text(s.submitResolution) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        },
    )
}
