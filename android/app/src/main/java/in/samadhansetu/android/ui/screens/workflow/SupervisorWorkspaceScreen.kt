package `in`.samadhansetu.android.ui.screens.workflow

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import `in`.samadhansetu.android.data.api.RetrofitClient
import `in`.samadhansetu.android.data.model.ComplaintResponse
import `in`.samadhansetu.android.ui.components.*
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.viewmodels.RoleWorkspacesViewModel
import `in`.samadhansetu.android.ui.viewmodels.UiResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupervisorWorkspaceScreen(
    vm: RoleWorkspacesViewModel,
    onComplaintClick: (String) -> Unit,
) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val state by vm.deptComplaintsState.collectAsState()
    val busy by vm.busy.collectAsState()
    val feedback by vm.feedback.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { vm.loadDepartmentComplaints() }

    LaunchedEffect(feedback) {
        val msg = feedback ?: return@LaunchedEffect
        snackbar.showSnackbar(msg)
        vm.clearFeedback()
    }

    var adjudicating by remember { mutableStateOf<ComplaintResponse?>(null) }

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost        = { SnackbarHost(snackbar) },
        topBar = {
            SamadhanTopBar(
                title     = s.supervisorDeskTitle,
                onRefresh = { vm.loadDepartmentComplaints() },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state is UiResource.Loading || busy,
            onRefresh    = { vm.loadDepartmentComplaints() },
            modifier     = Modifier.fillMaxSize().padding(padding),
        ) {
            when (val res = state) {
                is UiResource.Error -> ErrorBannerWithRetry(res.message) { vm.loadDepartmentComplaints() }
                is UiResource.Success -> {
                    val items = res.data
                    if (items.isEmpty()) {
                        EmptyStateView(s.noGrievances)
                    } else {
                        LazyColumn(
                            contentPadding      = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(items, key = { it.id }) { item ->
                                FlatGovCard(onClick = { onComplaintClick(item.id) }) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            ZeroPillMetaLine(listOf(item.displayNumber, item.category), Modifier.weight(1f))
                                            StatusPill(item.status)
                                        }
                                        Text(item.title, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                        ZeroPillMetaLine(listOfNotNull(item.location ?: item.ward, item.priority?.uppercase()))
                                        val thumbs = (
                                            item.displayAttachments +
                                                item.inspectionImages.orEmpty() +
                                                item.resolutionProof.orEmpty() +
                                                item.verificationProof.orEmpty()
                                        ).filter { it.isNotBlank() }.distinct()
                                        if (thumbs.isNotEmpty()) {
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                items(thumbs) { rawUrl ->
                                                    AsyncImage(
                                                        model              = RetrofitClient.authenticatedMediaUrl(rawUrl),
                                                        contentDescription = s.evidencePhotos,
                                                        contentScale       = ContentScale.Crop,
                                                        modifier           = Modifier
                                                            .size(88.dp, 68.dp)
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(c.bgSection),
                                                    )
                                                }
                                            }
                                        }
                                        if (item.status.lowercase().startsWith("appeal")) {
                                            Button(
                                                onClick  = { adjudicating = item },
                                                shape    = RoundedCornerShape(8.dp),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Text(s.adjudicateAppeal)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    adjudicating?.let { target ->
                        AdjudicateDialog(
                            item      = target,
                            vm        = vm,
                            onDismiss = { adjudicating = null },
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
private fun AdjudicateDialog(
    item: ComplaintResponse,
    vm: RoleWorkspacesViewModel,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    var decision by remember { mutableStateOf("reopen_rework") }
    var notes    by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.adjudicateAppeal) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(item.displayNumber, style = MaterialTheme.typography.labelLarge)
                listOf("reopen_rework" to s.rework, "final_close" to s.approve).forEach { (d, lbl) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = decision == d, onClick = { decision = d })
                        Text(lbl)
                    }
                }
                OutlinedTextField(
                    value         = notes,
                    onValueChange = { notes = it },
                    label         = { Text(s.notesRemarks) },
                    minLines      = 2,
                    modifier      = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                enabled = notes.trim().length >= 10,
                onClick = {
                    vm.adjudicateAppeal(item.id, decision, notes)
                    onDismiss()
                },
            ) { Text(s.adjudicateAppeal) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        },
    )
}
