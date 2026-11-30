package `in`.samadhansetu.android.ui.screens.citizen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.samadhansetu.android.data.model.ComplaintResponse
import `in`.samadhansetu.android.ui.components.*
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.viewmodels.ComplaintViewModel
import `in`.samadhansetu.android.ui.viewmodels.UiResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyComplaintsScreen(
    complaintViewModel: ComplaintViewModel,
    onComplaintClick: (String) -> Unit,
) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val listState by complaintViewModel.myComplaintsState.collectAsState()
    var selectedStatus by remember { mutableStateOf("all") }

    LaunchedEffect(selectedStatus) {
        complaintViewModel.loadMyComplaints(selectedStatus)
    }

    val statusFilters = listOf("all", "submitted", "assigned", "in_progress", "resolved", "closed")

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SamadhanTopBar(
                title     = s.myGrievances,
                onRefresh = { complaintViewModel.loadMyComplaints(selectedStatus) },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(statusFilters) { key ->
                    FilterChip(
                        selected = selectedStatus == key,
                        onClick  = { selectedStatus = key },
                        label    = { Text(if (key == "all") s.allFilter else s.statusLabel(key)) },
                    )
                }
            }

            PullToRefreshBox(
                isRefreshing = listState is UiResource.Loading,
                onRefresh    = { complaintViewModel.loadMyComplaints(selectedStatus) },
                modifier     = Modifier.fillMaxSize(),
            ) {
                when (val res = listState) {
                    is UiResource.Error -> ErrorBannerWithRetry(res.message) {
                        complaintViewModel.loadMyComplaints(selectedStatus)
                    }
                    is UiResource.Success -> {
                        val list = res.data
                        if (list.isEmpty()) {
                            EmptyStateView(s.noGrievances)
                        } else {
                            LazyColumn(
                                contentPadding      = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(list, key = { it.id }) { item ->
                                    ComplaintSummaryCard(item, onClick = { onComplaintClick(item.id) })
                                }
                            }
                        }
                    }
                    else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}

@Composable
fun ComplaintSummaryCard(item: ComplaintResponse, onClick: () -> Unit) {
    val c = LocalSamadhanColors.current
    FlatGovCard(onClick = onClick) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ZeroPillMetaLine(
                    parts    = listOf(item.displayNumber, item.category),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                StatusPill(item.status)
            }
            Text(
                text  = item.title,
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary,
            )
            val coordsText = if (item.latitude != null && item.longitude != null) {
                "GPS %.4f, %.4f".format(item.latitude, item.longitude)
            } else ""
            ZeroPillMetaLine(
                parts = listOfNotNull(
                    item.location ?: item.ward,
                    item.priority?.uppercase(),
                    coordsText.ifBlank { null },
                )
            )
        }
    }
}
