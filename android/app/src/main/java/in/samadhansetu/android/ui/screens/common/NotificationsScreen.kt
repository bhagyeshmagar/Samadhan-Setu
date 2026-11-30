package `in`.samadhansetu.android.ui.screens.common

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.samadhansetu.android.ui.components.*
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.viewmodels.ComplaintViewModel
import `in`.samadhansetu.android.ui.viewmodels.UiResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    complaintViewModel: ComplaintViewModel,
    onComplaintClick: (String) -> Unit,
) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val state by complaintViewModel.notificationsState.collectAsState()

    LaunchedEffect(Unit) { complaintViewModel.loadNotifications() }

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SamadhanTopBar(
                title     = s.notifications,
                onRefresh = { complaintViewModel.loadNotifications() },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick        = { complaintViewModel.markAllNotificationsRead() },
                containerColor = c.primary,
                contentColor   = c.primaryInk,
                icon           = { Icon(Icons.Default.DoneAll, contentDescription = null) },
                text           = { Text(s.markAllRead) },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state is UiResource.Loading,
            onRefresh    = { complaintViewModel.loadNotifications() },
            modifier     = Modifier.fillMaxSize().padding(padding),
        ) {
            when (val res = state) {
                is UiResource.Error -> ErrorBannerWithRetry(res.message) { complaintViewModel.loadNotifications() }
                is UiResource.Success -> {
                    if (res.data.isEmpty()) {
                        EmptyStateView(s.noNotifications)
                    } else {
                        LazyColumn(
                            contentPadding      = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(res.data, key = { it.id }) { notif ->
                                FlatGovCard(
                                    onClick = {
                                        if (!notif.isRead) complaintViewModel.markNotificationRead(notif.id)
                                        notif.complaintId?.let { onComplaintClick(it) }
                                    }
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(
                                            text       = notif.title,
                                            style      = MaterialTheme.typography.titleMedium,
                                            fontWeight = if (notif.isRead) FontWeight.Normal else FontWeight.Bold,
                                            color      = if (notif.isRead) c.textSecondary else c.primary,
                                            modifier   = Modifier.weight(1f),
                                        )
                                        if (!notif.isRead) {
                                            StatusPill("unread")
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(notif.body, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                                    Spacer(Modifier.height(4.dp))
                                    ZeroPillMetaLine(listOf(notif.type, notif.createdAt))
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
