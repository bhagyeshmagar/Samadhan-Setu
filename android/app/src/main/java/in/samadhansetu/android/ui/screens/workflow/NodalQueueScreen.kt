package `in`.samadhansetu.android.ui.screens.workflow

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import `in`.samadhansetu.android.data.api.RetrofitClient
import `in`.samadhansetu.android.data.model.*
import `in`.samadhansetu.android.ui.components.*
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.screens.citizen.ComplaintSummaryCard
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.viewmodels.RoleWorkspacesViewModel
import `in`.samadhansetu.android.ui.viewmodels.UiResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NodalQueueScreen(
    role: String,
    vm: RoleWorkspacesViewModel,
    onComplaintClick: (String) -> Unit,
) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val isNodal = AppRoles.normalize(role) == AppRoles.NODAL_OFFICER
    val nodalState by vm.nodalState.collectAsState()
    val deptState by vm.deptComplaintsState.collectAsState()
    val busy by vm.busy.collectAsState()
    val feedback by vm.feedback.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(isNodal) {
        if (isNodal) vm.loadNodalDashboard() else vm.loadDepartmentComplaints()
    }

    LaunchedEffect(feedback) {
        val msg = feedback ?: return@LaunchedEffect
        snackbar.showSnackbar(msg)
        vm.clearFeedback()
    }

    var activeActionComplaint by remember { mutableStateOf<WorkflowComplaint?>(null) }
    var inspectedComplaint    by remember { mutableStateOf<WorkflowComplaint?>(null) }
    var officerStatusTarget   by remember { mutableStateOf<ComplaintResponse?>(null) }

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost        = { SnackbarHost(snackbar) },
        topBar = {
            SamadhanTopBar(
                title     = s.nodalQueueTitle,
                onRefresh = { if (isNodal) vm.loadNodalDashboard() else vm.loadDepartmentComplaints() },
            )
        },
    ) { padding ->
        if (!isNodal) {
            PullToRefreshBox(
                isRefreshing = deptState is UiResource.Loading || busy,
                onRefresh    = { vm.loadDepartmentComplaints() },
                modifier     = Modifier.fillMaxSize().padding(padding),
            ) {
                when (val res = deptState) {
                    is UiResource.Error -> ErrorBannerWithRetry(res.message) { vm.loadDepartmentComplaints() }
                    is UiResource.Success -> {
                        if (res.data.isEmpty()) EmptyStateView(s.noGrievances)
                        else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(res.data, key = { it.id }) { item ->
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ComplaintSummaryCard(item, onClick = { onComplaintClick(item.id) })
                                    OutlinedButton(
                                        onClick  = { officerStatusTarget = item },
                                        shape    = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text("Update Status · ${s.statusLabel(item.status)}")
                                    }
                                }
                            }
                        }

                        officerStatusTarget?.let { target ->
                            OfficerStatusUpdateDialog(
                                item      = target,
                                vm        = vm,
                                onDismiss = { officerStatusTarget = null },
                            )
                        }
                    }
                    else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
            }
            return@Scaffold
        }

        PullToRefreshBox(
            isRefreshing = nodalState is UiResource.Loading || busy,
            onRefresh    = { vm.loadNodalDashboard() },
            modifier     = Modifier.fillMaxSize().padding(padding),
        ) {
            when (val res = nodalState) {
                is UiResource.Error -> ErrorBannerWithRetry(res.message) { vm.loadNodalDashboard() }
                is UiResource.Success -> {
                    val dash = res.data
                    if (dash.complaints.isEmpty()) {
                        EmptyStateView(s.noGrievances)
                    } else {
                        LazyColumn(
                            contentPadding      = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(dash.complaints, key = { it.id }) { wc ->
                                WorkflowComplaintCard(
                                    wc          = wc,
                                    onOpen      = { inspectedComplaint = wc },
                                    actionLabel = nodalActionLabel(wc.status, s),
                                    onAction    = { activeActionComplaint = wc },
                                )
                            }
                        }
                    }

                    inspectedComplaint?.let { detail ->
                        WorkflowComplaintDetailDialog(wc = detail, onDismiss = { inspectedComplaint = null })
                    }

                    activeActionComplaint?.let { target ->
                        NodalActionDialog(
                            wc         = target,
                            inspectors = dash.inspectors,
                            teams      = dash.teams,
                            vm         = vm,
                            onDismiss  = { activeActionComplaint = null },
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

private fun nodalActionLabel(status: String, s: `in`.samadhansetu.android.ui.i18n.AppStrings): String? =
    when (status.lowercase()) {
        "submitted", "verified", "assigned" -> s.assignInspector
        "inspection_submitted"              -> s.reviewInspection
        "inspection_verified"               -> s.assignTeam
        "resolution_submitted"              -> s.assignVerifier
        "verification_submitted"            -> s.finalDecision
        else                                -> null
    }

@Composable
fun WorkflowComplaintCard(
    wc: WorkflowComplaint,
    onOpen: () -> Unit,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = LocalSamadhanColors.current
    FlatGovCard(onClick = onOpen) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ZeroPillMetaLine(listOf(wc.displayNumber, wc.category), Modifier.weight(1f))
                StatusPill(wc.status)
            }
            Text(wc.title, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            ZeroPillMetaLine(
                listOfNotNull(
                    wc.address ?: wc.ward,
                    wc.priority.uppercase(),
                    if (wc.latitude != null && wc.longitude != null)
                        "GPS %.4f, %.4f".format(wc.latitude, wc.longitude) else null,
                )
            )
            wc.reworkReason?.takeIf { it.isNotBlank() }?.let { reason ->
                Text(reason, style = MaterialTheme.typography.bodySmall, color = c.error)
            }
            val cardProofs = buildList {
                wc.proofs.citizen.forEach { add("Citizen" to it) }
                wc.proofs.inspection.forEach { add("Inspection" to it) }
                wc.proofs.resolution.forEach { add("Resolution" to it) }
                wc.proofs.verification.forEach { add("Verify" to it) }
            }
            if (cardProofs.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    items(cardProofs) { (stageLabel, p) ->
                        Box(
                            modifier = Modifier
                                .size(width = 92.dp, height = 74.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.bgSection)
                                .clickable(onClick = onOpen),
                        ) {
                            AsyncImage(
                                model              = RetrofitClient.authenticatedMediaUrl(p.url ?: "/api/media/${p.id}"),
                                contentDescription = p.fileName ?: stageLabel,
                                contentScale       = ContentScale.Crop,
                                modifier           = Modifier.fillMaxSize(),
                            )
                            Surface(
                                color    = Color.Black.copy(alpha = 0.72f),
                                shape    = RoundedCornerShape(bottomEnd = 6.dp),
                                modifier = Modifier.align(Alignment.TopStart),
                            ) {
                                Text(
                                    text       = stageLabel,
                                    color      = Color.White,
                                    fontSize   = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier   = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
            if (actionLabel != null && onAction != null) {
                Button(
                    onClick  = onAction,
                    shape    = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun NodalActionDialog(
    wc: WorkflowComplaint,
    inspectors: List<NodalInspectorSummary>,
    teams: List<NodalTeamSummary>,
    vm: RoleWorkspacesViewModel,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    var selectedId by remember { mutableStateOf("") }
    var notes      by remember { mutableStateOf("") }
    var priority   by remember { mutableStateOf<String?>(null) }
    val st = wc.status.lowercase()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(nodalActionLabel(st, s) ?: wc.displayNumber) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(wc.title, style = MaterialTheme.typography.bodyMedium)
                when (st) {
                    "submitted", "verified", "assigned", "resolution_submitted" -> {
                        if (selectedId.isBlank() && inspectors.isNotEmpty()) selectedId = inspectors.first().id
                        inspectors.forEach { insp ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = selectedId == insp.id, onClick = { selectedId = insp.id })
                                Text("${insp.name} (${insp.activeTasks})")
                            }
                        }
                        PriorityPicker(priority) { priority = it }
                    }
                    "inspection_verified" -> {
                        if (selectedId.isBlank() && teams.isNotEmpty()) selectedId = teams.first().id
                        teams.forEach { tm ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = selectedId == tm.id, onClick = { selectedId = tm.id })
                                Text("${tm.name} (${tm.activeTasks}/${tm.dailyCapacity})")
                            }
                        }
                        PriorityPicker(priority) { priority = it }
                    }
                    else -> {
                        if (selectedId.isBlank()) selectedId = "approve"
                        listOf("approve" to s.approve, "rework" to s.rework).forEach { (k, label) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = selectedId == k, onClick = { selectedId = k })
                                Text(label)
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value         = notes,
                    onValueChange = { notes = it },
                    label         = { Text(s.notesRemarks) },
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (st) {
                        "submitted", "verified", "assigned" ->
                            if (selectedId.isNotBlank()) vm.assignInspector(wc.id, selectedId, notes, priority)
                        "inspection_submitted" ->
                            vm.reviewInspection(wc.id, if (selectedId == "rework") "rework" else "approve", notes)
                        "inspection_verified" ->
                            if (selectedId.isNotBlank()) vm.assignTeam(wc.id, selectedId, notes, priority)
                        "resolution_submitted" ->
                            if (selectedId.isNotBlank()) vm.assignVerifier(wc.id, selectedId, notes, priority)
                        "verification_submitted" ->
                            vm.finalDecision(wc.id, if (selectedId == "rework") "rework_team" else "approve", notes)
                    }
                    onDismiss()
                }
            ) { Text(s.approve) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        },
    )
}

@Composable
private fun PriorityPicker(selected: String?, onSelect: (String?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("low", "medium", "high", "critical").forEach { p ->
            FilterChip(
                selected = selected == p,
                onClick  = { onSelect(if (selected == p) null else p) },
                label    = { Text(p.uppercase(), style = MaterialTheme.typography.labelSmall) },
            )
        }
    }
}

@Composable
fun WorkflowComplaintDetailDialog(
    wc: WorkflowComplaint,
    onDismiss: () -> Unit,
) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val allProofs = wc.proofs.citizen + wc.proofs.inspection + wc.proofs.resolution + wc.proofs.verification
    var zoomedUrl by remember { mutableStateOf<String?>(null) }

    zoomedUrl?.let { targetUrl ->
        Dialog(onDismissRequest = { zoomedUrl = null }) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.Black,
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    AsyncImage(
                        model              = targetUrl,
                        contentDescription = s.evidencePhotos,
                        contentScale       = ContentScale.Fit,
                        modifier           = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 240.dp, max = 460.dp),
                    )
                    TextButton(
                        onClick  = { zoomedUrl = null },
                        modifier = Modifier.align(Alignment.End),
                    ) { Text("Close", color = Color.White) }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(wc.displayNumber, style = MaterialTheme.typography.titleMedium)
                StatusPill(wc.status)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(wc.title, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Text(wc.description, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                ZeroPillMetaLine(
                    listOfNotNull(
                        wc.category,
                        wc.priority.uppercase(),
                        wc.address ?: wc.ward,
                        if (wc.latitude != null && wc.longitude != null)
                            "GPS %.5f, %.5f".format(wc.latitude, wc.longitude) else null,
                    )
                )
                wc.resolutionRemarks?.takeIf { it.isNotBlank() }?.let { rem ->
                    HorizontalDivider(color = c.border)
                    Text(s.atrNotes, style = MaterialTheme.typography.labelSmall, color = c.indiaGreen)
                    Text(rem, style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
                }
                if (allProofs.isNotEmpty()) {
                    HorizontalDivider(color = c.border)
                    Text(s.evidencePhotos, style = MaterialTheme.typography.labelSmall, color = c.textPrimary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(allProofs) { p ->
                            val mediaUrl = RetrofitClient.authenticatedMediaUrl(p.url ?: "/api/media/${p.id}")
                            AsyncImage(
                                model              = mediaUrl,
                                contentDescription = p.fileName,
                                contentScale       = ContentScale.Crop,
                                modifier           = Modifier
                                    .size(104.dp, 82.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { zoomedUrl = mediaUrl },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("OK") }
        },
    )
}

@Composable
private fun OfficerStatusUpdateDialog(
    item: ComplaintResponse,
    vm: RoleWorkspacesViewModel,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    val statuses = listOf("verified", "in_progress", "resolved", "pending_info")
    var selectedStatus by remember {
        mutableStateOf(
            if (item.status.lowercase() == "in_progress") "resolved" else "in_progress"
        )
    }
    var remarks by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update Status · ${item.displayNumber}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(item.title, style = MaterialTheme.typography.bodyMedium)
                statuses.forEach { st ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = selectedStatus == st,
                            onClick  = { selectedStatus = st },
                        )
                        Text(s.statusLabel(st))
                    }
                }
                OutlinedTextField(
                    value         = remarks,
                    onValueChange = { remarks = it },
                    label         = { Text(s.notesRemarks) },
                    minLines      = 2,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    vm.updateComplaintStatus(item.id, selectedStatus, remarks)
                    onDismiss()
                },
            ) { Text(s.approve) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        },
    )
}
