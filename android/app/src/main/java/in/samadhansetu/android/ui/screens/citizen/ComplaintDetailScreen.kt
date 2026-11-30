package `in`.samadhansetu.android.ui.screens.citizen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.*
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
import `in`.samadhansetu.android.ui.theme.TabularMonoStyle
import `in`.samadhansetu.android.ui.viewmodels.ComplaintViewModel
import `in`.samadhansetu.android.ui.viewmodels.UiResource

@Composable
fun ComplaintDetailScreen(
    complaintId: String,
    complaintViewModel: ComplaintViewModel,
    onBack: () -> Unit,
) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val detailState by complaintViewModel.detailState.collectAsState()
    val actionMsg by complaintViewModel.actionMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(complaintId) {
        complaintViewModel.loadComplaintDetail(complaintId)
    }

    LaunchedEffect(actionMsg) {
        val msg = actionMsg ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        complaintViewModel.clearActionMessage()
    }

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost        = { SnackbarHost(snackbarHostState) },
        topBar         = {
            SamadhanTopBar(
                title          = (detailState as? UiResource.Success)?.data?.displayNumber ?: "Detail",
                onRefresh      = { complaintViewModel.loadComplaintDetail(complaintId) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = c.textPrimary)
                    }
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (val res = detailState) {
                is UiResource.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is UiResource.Error   -> ErrorBannerWithRetry(res.message) {
                    complaintViewModel.loadComplaintDetail(complaintId)
                }
                is UiResource.Success -> ComplaintDetailBody(
                    item               = res.data,
                    complaintViewModel = complaintViewModel,
                )
                else -> Unit
            }
        }
    }
}

@Composable
private fun ComplaintDetailBody(
    item: ComplaintResponse,
    complaintViewModel: ComplaintViewModel,
) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    var rating       by remember { mutableIntStateOf(item.citizenRating ?: 5) }
    var feedbackText by remember { mutableStateOf(item.feedbackText.orEmpty()) }
    var appealReason by remember { mutableStateOf("") }
    var showAppeal   by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // ─── Overview Card ────────────────────────────────────────────────────
        FlatGovCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        item.displayNumber,
                        style = MaterialTheme.typography.labelLarge.merge(TabularMonoStyle),
                        color = c.primary,
                    )
                    StatusPill(item.status)
                }
                Text(item.title, style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
                Text(item.description, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                HorizontalDivider(color = c.border)
                ZeroPillMetaLine(
                    listOfNotNull(
                        item.category,
                        item.priority?.uppercase(),
                        item.location ?: item.ward,
                        if (item.latitude != null && item.longitude != null)
                            "GPS %.5f, %.5f".format(item.latitude, item.longitude) else null,
                    )
                )
                item.resolutionRemarks?.takeIf { it.isNotBlank() }?.let { rem ->
                    HorizontalDivider(color = c.border)
                    Text(s.atrNotes, style = MaterialTheme.typography.labelSmall, color = c.indiaGreen)
                    Text(rem, style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
                }
            }
        }

        // ─── Media Galleries ──────────────────────────────────────────────────
        val allPhotos = (item.displayAttachments + item.inspectionImages.orEmpty() + item.resolutionProof.orEmpty())
            .filter { it.isNotBlank() }
            .distinct()
        if (allPhotos.isNotEmpty()) {
            FlatGovCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(s.evidencePhotos, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(allPhotos) { rawUrl ->
                            AsyncImage(
                                model              = RetrofitClient.authenticatedMediaUrl(rawUrl),
                                contentDescription = s.evidencePhotos,
                                contentScale       = ContentScale.Crop,
                                modifier           = Modifier
                                    .size(width = 140.dp, height = 105.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                        }
                    }
                }
            }
        }

        // ─── Feedback & Appeal Controls when Resolved/Closed/Rejected ─────────
        val st = item.status.lowercase()
        if (st in setOf("resolved", "closed") && item.citizenRating == null) {
            FlatGovCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s.rateResolution, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Row {
                        (1..5).forEach { star ->
                            IconButton(onClick = { rating = star }) {
                                Icon(
                                    if (star <= rating) Icons.Default.Star else Icons.Default.StarBorder,
                                    contentDescription = "$star",
                                    tint = c.accentSaffron,
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value         = feedbackText,
                        onValueChange = { feedbackText = it },
                        label         = { Text(s.notesRemarks) },
                        modifier      = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick  = { complaintViewModel.submitFeedback(item.id, rating, feedbackText, satisfied = rating >= 3) },
                        shape    = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(s.submitFeedback)
                    }
                }
            }
        }

        if (st in setOf("resolved", "closed", "rejected") && (item.appealLevel ?: 0) < 2) {
            FlatGovCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(onClick = { showAppeal = !showAppeal }) {
                        Text(s.appealResolution)
                    }
                    if (showAppeal) {
                        OutlinedTextField(
                            value         = appealReason,
                            onValueChange = { appealReason = it },
                            placeholder   = { Text(s.appealReasonPlaceholder) },
                            minLines      = 2,
                            modifier      = Modifier.fillMaxWidth(),
                        )
                        OutlinedButton(
                            onClick  = { complaintViewModel.fileAppeal(item.id, appealReason) },
                            enabled  = appealReason.trim().length >= 10,
                            shape    = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(s.submitAppeal)
                        }
                    }
                }
            }
        }

        // ─── Timeline Stepper ─────────────────────────────────────────────────
        val logs = item.displayLogs
        if (logs.isNotEmpty()) {
            FlatGovCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s.timelineTitle, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    logs.forEach { log ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(c.primary)
                            )
                            Column {
                                Text(
                                    s.statusLabel(log.toStatus),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = c.textPrimary,
                                )
                                (log.remarks ?: log.notes)?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                                }
                                ZeroPillMetaLine(listOfNotNull(log.actorRole, log.createdAt ?: log.timestamp))
                            }
                        }
                    }
                }
            }
        }
    }
}
