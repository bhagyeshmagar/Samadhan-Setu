package `in`.samadhansetu.android.ui.screens.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.samadhansetu.android.ui.components.ErrorBannerWithRetry
import `in`.samadhansetu.android.ui.components.FlatGovCard
import `in`.samadhansetu.android.ui.components.SamadhanTopBar
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.theme.TabularMonoStyle
import `in`.samadhansetu.android.ui.viewmodels.RoleWorkspacesViewModel
import `in`.samadhansetu.android.ui.viewmodels.UiResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminDashboardScreen(vm: RoleWorkspacesViewModel) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val state by vm.adminDashState.collectAsState()

    LaunchedEffect(Unit) { vm.loadAdminDashboard() }

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SamadhanTopBar(
                title     = s.adminOverviewTitle,
                onRefresh = { vm.loadAdminDashboard() },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state is UiResource.Loading,
            onRefresh    = { vm.loadAdminDashboard() },
            modifier     = Modifier.fillMaxSize().padding(padding),
        ) {
            when (val res = state) {
                is UiResource.Error -> ErrorBannerWithRetry(res.message) { vm.loadAdminDashboard() }
                is UiResource.Success -> {
                    val bundle = res.data
                    val sum = bundle.summary
                    val stats = bundle.stats

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            KpiCard(s.total, sum.totalComplaints.toString(), Modifier.weight(1f))
                            KpiCard(s.active, sum.activeComplaints.toString(), Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            KpiCard(s.resolved, sum.resolvedComplaints.toString(), Modifier.weight(1f))
                            KpiCard(s.resolutionRate, "${sum.resolutionRate}%", Modifier.weight(1f))
                        }

                        if (stats.byCategory.isNotEmpty()) {
                            FlatGovCard {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Category Breakdown", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                    stats.byCategory.entries.sortedByDescending { it.value }.forEach { (cat, count) ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(cat, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                                            Text(
                                                count.toString(),
                                                style = MaterialTheme.typography.bodyMedium.merge(TabularMonoStyle),
                                                color = c.primary,
                                            )
                                        }
                                        HorizontalDivider(color = c.border)
                                    }
                                }
                            }
                        }

                        FlatGovCard {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Lifecycle Distribution", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                listOf(
                                    "Submitted" to stats.submitted,
                                    "Assigned"  to stats.assigned,
                                    "In Progress" to stats.inProgress,
                                    "Appealed"  to stats.appealed,
                                    "Resolved"  to stats.resolved,
                                    "Closed"    to stats.closed,
                                ).forEach { (lbl, cnt) ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(lbl, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                                        Text(
                                            cnt.toString(),
                                            style = MaterialTheme.typography.bodySmall.merge(TabularMonoStyle),
                                            color = c.textPrimary,
                                        )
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

@Composable
private fun KpiCard(label: String, value: String, modifier: Modifier = Modifier) {
    val c = LocalSamadhanColors.current
    FlatGovCard(modifier = modifier) {
        Text(
            text  = value,
            style = MaterialTheme.typography.headlineMedium.merge(TabularMonoStyle),
            color = c.primary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text  = label,
            style = MaterialTheme.typography.labelSmall,
            color = c.textMuted,
        )
    }
}
