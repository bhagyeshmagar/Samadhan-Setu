package `in`.samadhansetu.android.ui.screens.admin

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
import `in`.samadhansetu.android.ui.components.*
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.viewmodels.RoleWorkspacesViewModel
import `in`.samadhansetu.android.ui.viewmodels.UiResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminComplaintsScreen(
    vm: RoleWorkspacesViewModel,
    onComplaintClick: (String) -> Unit,
) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val state by vm.adminComplaintsState.collectAsState()
    var filter by remember { mutableStateOf("all") }

    LaunchedEffect(filter) { vm.loadAdminComplaints(filter) }

    val filters = listOf("all", "submitted", "assigned", "escalated", "appealed_l1", "resolved", "closed")

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SamadhanTopBar(
                title     = s.tabIssues,
                onRefresh = { vm.loadAdminComplaints(filter) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filters) { key ->
                    FilterChip(
                        selected = filter == key,
                        onClick  = { filter = key },
                        label    = { Text(if (key == "all") s.allFilter else s.statusLabel(key)) },
                    )
                }
            }

            PullToRefreshBox(
                isRefreshing = state is UiResource.Loading,
                onRefresh    = { vm.loadAdminComplaints(filter) },
                modifier     = Modifier.fillMaxSize(),
            ) {
                when (val res = state) {
                    is UiResource.Error -> ErrorBannerWithRetry(res.message) { vm.loadAdminComplaints(filter) }
                    is UiResource.Success -> {
                        if (res.data.isEmpty()) {
                            EmptyStateView(s.noGrievances)
                        } else {
                            LazyColumn(
                                contentPadding      = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(res.data, key = { it.id }) { item ->
                                    FlatGovCard(onClick = { onComplaintClick(item.id) }) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                ZeroPillMetaLine(listOf(item.id.take(8).uppercase(), item.category), Modifier.weight(1f))
                                                StatusPill(item.status)
                                            }
                                            Text(item.title, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                            ZeroPillMetaLine(listOfNotNull(item.location ?: item.ward, item.priority.uppercase()))
                                        }
                                    }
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
