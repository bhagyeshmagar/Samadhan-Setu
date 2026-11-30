package `in`.samadhansetu.android.ui.screens.citizen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Search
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
    val commentsMap by complaintViewModel.commentsMap.collectAsState()
    val commentsLoadingId by complaintViewModel.commentsLoadingId.collectAsState()
    val actionMsg by complaintViewModel.actionMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedCategory by remember { mutableStateOf("All") }
    var searchQuery by remember { mutableStateOf("") }
    var expandedCommentsId by remember { mutableStateOf<String?>(null) }
    var commentDrafts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var zoomedImageUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedCategory) {
        complaintViewModel.loadPublicFeed(selectedCategory)
    }

    LaunchedEffect(actionMsg) {
        val msg = actionMsg ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        complaintViewModel.clearActionMessage()
    }

    zoomedImageUrl?.let { targetUrl ->
        Dialog(onDismissRequest = { zoomedImageUrl = null }) {
            Surface(shape = RoundedCornerShape(12.dp), color = Color.Black) {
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
                        onClick  = { zoomedImageUrl = null },
                        modifier = Modifier.align(Alignment.End),
                    ) { Text("Close", color = Color.White) }
                }
            }
        }
    }

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost        = { SnackbarHost(snackbarHostState) },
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
                                    val isLiked = item.hasUpvoted == true
                                    val isCommentsOpen = expandedCommentsId == item.id
                                    val postComments = commentsMap[item.id].orEmpty()

                                    val proofPairs = buildList {
                                        item.displayAttachments.forEach { if (it.isNotBlank()) add("Reported" to it) }
                                        item.inspectionImages.orEmpty().forEach { if (it.isNotBlank()) add("Inspection" to it) }
                                        item.resolutionProof.orEmpty().forEach { if (it.isNotBlank()) add("Resolved" to it) }
                                        item.verificationProof.orEmpty().forEach { if (it.isNotBlank()) add("Verified" to it) }
                                    }

                                    FlatGovCard(onClick = { onComplaintClick(item.id) }) {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                            Text(item.description, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 3)

                                            if (proofPairs.isNotEmpty()) {
                                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    items(proofPairs) { (stageLabel, rawUrl) ->
                                                        val mediaUrl = RetrofitClient.authenticatedMediaUrl(rawUrl)
                                                        Box(
                                                            modifier = Modifier
                                                                .size(width = 104.dp, height = 84.dp)
                                                                .clip(RoundedCornerShape(8.dp))
                                                                .background(c.bgSection)
                                                                .clickable { zoomedImageUrl = mediaUrl },
                                                        ) {
                                                            AsyncImage(
                                                                model              = mediaUrl,
                                                                contentDescription = "$stageLabel proof",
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

                                            ZeroPillMetaLine(listOfNotNull(item.ward ?: item.location, item.priority?.uppercase()))

                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                FilledTonalButton(
                                                    onClick = { complaintViewModel.upvoteComplaint(item.id) },
                                                    colors  = ButtonDefaults.filledTonalButtonColors(
                                                        containerColor = if (isLiked) Color(0xFFFEE2E2) else c.bgSection,
                                                        contentColor   = if (isLiked) Color(0xFFDC2626) else c.textPrimary,
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                ) {
                                                    Icon(
                                                        if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                                        contentDescription = s.upvote,
                                                        modifier = Modifier.size(15.dp),
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        "${item.upvotes ?: 0}",
                                                        style = MaterialTheme.typography.labelLarge.merge(TabularMonoStyle),
                                                    )
                                                }

                                                OutlinedButton(
                                                    onClick = {
                                                        if (isCommentsOpen) {
                                                            expandedCommentsId = null
                                                        } else {
                                                            expandedCommentsId = item.id
                                                            if (!commentsMap.containsKey(item.id)) {
                                                                complaintViewModel.loadComments(item.id)
                                                            }
                                                        }
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                ) {
                                                    Icon(Icons.Default.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        "${item.commentCount ?: 0} Comments",
                                                        style = MaterialTheme.typography.labelLarge,
                                                    )
                                                }
                                            }

                                            if (isCommentsOpen) {
                                                HorizontalDivider(color = c.border)
                                                if (commentsLoadingId == item.id) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        modifier = Modifier.padding(vertical = 4.dp),
                                                    ) {
                                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                                        Text("Loading comments…", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                                                    }
                                                } else {
                                                    if (postComments.isEmpty()) {
                                                        Text(
                                                            "No comments yet. Start the discussion.",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = c.textMuted,
                                                        )
                                                    } else {
                                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                            postComments.forEach { cm ->
                                                                Surface(
                                                                    shape = RoundedCornerShape(8.dp),
                                                                    color = c.bgSection,
                                                                    modifier = Modifier.fillMaxWidth(),
                                                                ) {
                                                                    Row(
                                                                        modifier = Modifier.padding(8.dp),
                                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                                        verticalAlignment = Alignment.Top,
                                                                    ) {
                                                                        Box(
                                                                            modifier = Modifier
                                                                                .size(26.dp)
                                                                                .clip(CircleShape)
                                                                                .background(c.primary),
                                                                            contentAlignment = Alignment.Center,
                                                                        ) {
                                                                            Text(
                                                                                cm.userName.take(1).uppercase(),
                                                                                color = Color.White,
                                                                                fontSize = 11.sp,
                                                                                fontWeight = FontWeight.Bold,
                                                                            )
                                                                        }
                                                                        Column(modifier = Modifier.weight(1f)) {
                                                                            Text(
                                                                                cm.userName,
                                                                                style = MaterialTheme.typography.labelMedium,
                                                                                color = c.textPrimary,
                                                                            )
                                                                            Text(
                                                                                cm.body,
                                                                                style = MaterialTheme.typography.bodySmall,
                                                                                color = c.textSecondary,
                                                                            )
                                                                        }
                                                                        if (cm.canDelete) {
                                                                            IconButton(
                                                                                onClick  = { complaintViewModel.deleteComment(item.id, cm.id) },
                                                                                modifier = Modifier.size(24.dp),
                                                                            ) {
                                                                                Icon(
                                                                                    Icons.Default.Delete,
                                                                                    contentDescription = "Delete",
                                                                                    tint = c.textMuted,
                                                                                    modifier = Modifier.size(14.dp),
                                                                                )
                                                                            }
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }

                                                    val draft = commentDrafts[item.id].orEmpty()
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    ) {
                                                        OutlinedTextField(
                                                            value         = draft,
                                                            onValueChange = { commentDrafts = commentDrafts + (item.id to it) },
                                                            placeholder   = { Text("Add a comment…") },
                                                            singleLine    = true,
                                                            modifier      = Modifier.weight(1f),
                                                        )
                                                        IconButton(
                                                            enabled = draft.isNotBlank(),
                                                            onClick = {
                                                                complaintViewModel.addComment(item.id, draft) {
                                                                    commentDrafts = commentDrafts + (item.id to "")
                                                                }
                                                            },
                                                        ) {
                                                            Icon(
                                                                Icons.AutoMirrored.Filled.Send,
                                                                contentDescription = "Post comment",
                                                                tint = if (draft.isNotBlank()) c.primary else c.textMuted,
                                                            )
                                                        }
                                                    }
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
