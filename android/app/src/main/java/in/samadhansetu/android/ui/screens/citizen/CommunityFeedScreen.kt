package `in`.samadhansetu.android.ui.screens.citizen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.samadhansetu.android.ui.components.*
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.theme.TabularMonoStyle
import `in`.samadhansetu.android.ui.viewmodels.ComplaintViewModel
import `in`.samadhansetu.android.ui.viewmodels.UiResource

private val PUBLIC_CATEGORIES = listOf(
    "All", "Roads & Transport", "Water Supply", "Electricity",
    "Sanitation & Waste", "Health & Safety", "General",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunityFeedScreen(
    complaintViewModel: ComplaintViewModel,
    onComplaintClick: (String) -> Unit,
) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val feedState by complaintViewModel.feedState.collectAsState()
    var selectedCategory by remember { mutableStateOf("All") }
    var searchQuery by remember { mutableStateOf("") }

    LaunchedEffect(selectedCategory) {
        complaintViewModel.loadPublicFeed(selectedCategory)
    }

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SamadhanTopBar(
                title     = s.communityFeed,
                onRefresh = { complaintViewModel.loadPublicFeed(selectedCategory) },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value         = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon   = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder   = { Text(s.searchPlaceholder) },
                singleLine    = true,
                modifier      = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(PUBLIC_CATEGORIES) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick  = { selectedCategory = cat },
                        label    = { Text(if (cat == "All") s.allFilter else cat) },
                    )
                }
            }

            PullToRefreshBox(
                isRefreshing = feedState is UiResource.Loading,
                onRefresh    = { complaintViewModel.loadPublicFeed(selectedCategory) },
                modifier     = Modifier.fillMaxSize(),
            ) {
                when (val res = feedState) {
                    is UiResource.Error -> ErrorBannerWithRetry(res.message) {
                        complaintViewModel.loadPublicFeed(selectedCategory)
                    }
                    is UiResource.Success -> {
                        val q = searchQuery.trim().lowercase()
                        val filtered = if (q.isBlank()) res.data else res.data.filter {
                            it.title.lowercase().contains(q) ||
                                it.description.lowercase().contains(q) ||
                                (it.ward?.lowercase()?.contains(q) == true) ||
                                it.displayNumber.lowercase().contains(q)
                        }
                        if (filtered.isEmpty()) {
                            EmptyStateView(s.noGrievances)
                        } else {
                            LazyColumn(
                                contentPadding      = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(filtered, key = { it.id }) { item ->
                                    FlatGovCard(onClick = { onComplaintClick(item.id) }) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                ZeroPillMetaLine(
                                                    listOf(item.displayNumber, item.category),
                                                    Modifier.weight(1f),
                                                )
                                                StatusPill(item.status)
                                            }
                                            Text(item.title, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                            Text(item.description, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 2)
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                ZeroPillMetaLine(listOfNotNull(item.ward ?: item.location, item.priority?.uppercase()))
                                                FilledTonalButton(
                                                    onClick        = { complaintViewModel.upvoteComplaint(item.id) },
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                ) {
                                                    Icon(Icons.Default.ThumbUp, contentDescription = s.upvote, modifier = Modifier.size(15.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        (item.upvotes ?: 0).toString(),
                                                        style = MaterialTheme.typography.labelLarge.merge(TabularMonoStyle),
                                                    )
                                                }
                                            }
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
