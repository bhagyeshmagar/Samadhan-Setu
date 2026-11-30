package `in`.samadhansetu.android.ui.screens.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
fun AdminDirectoryScreen(vm: RoleWorkspacesViewModel) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val state by vm.adminDirectoryState.collectAsState()
    var tabIdx by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) { vm.loadAdminDirectory() }

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SamadhanTopBar(
                title     = s.tabDirectory,
                onRefresh = { vm.loadAdminDirectory() },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = tabIdx, containerColor = c.bgHeader) {
                Tab(selected = tabIdx == 0, onClick = { tabIdx = 0 }, text = { Text(s.officers) })
                Tab(selected = tabIdx == 1, onClick = { tabIdx = 1 }, text = { Text(s.departments) })
            }

            PullToRefreshBox(
                isRefreshing = state is UiResource.Loading,
                onRefresh    = { vm.loadAdminDirectory() },
                modifier     = Modifier.fillMaxSize(),
            ) {
                when (val res = state) {
                    is UiResource.Error -> ErrorBannerWithRetry(res.message) { vm.loadAdminDirectory() }
                    is UiResource.Success -> {
                        if (tabIdx == 0) {
                            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(res.data.officers, key = { it.id }) { off ->
                                    FlatGovCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(off.name, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                            StatusPill(if (off.isActive) "active" else "inactive")
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        ZeroPillMetaLine(
                                            listOfNotNull(
                                                off.employeeId,
                                                off.departmentName,
                                                off.designation,
                                                "Resolved ${off.totalResolved}",
                                            )
                                        )
                                    }
                                }
                            }
                        } else {
                            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(res.data.departments, key = { it.id }) { dept ->
                                    FlatGovCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(dept.name, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                            StatusPill(if (dept.isActive) "active" else "inactive")
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        ZeroPillMetaLine(listOfNotNull(dept.code, dept.contactEmail, dept.contactPhone))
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
