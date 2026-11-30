package `in`.samadhansetu.android.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.samadhansetu.android.data.api.ApiErrorParser
import `in`.samadhansetu.android.data.api.RetrofitClient
import `in`.samadhansetu.android.data.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File

sealed class UiResource<out T> {
    object Idle : UiResource<Nothing>()
    object Loading : UiResource<Nothing>()
    data class Success<T>(val data: T) : UiResource<T>()
    data class Error(val message: String) : UiResource<Nothing>()
}

class ComplaintViewModel : ViewModel() {

    private val _lodgeState = MutableStateFlow<UiResource<ComplaintResponse>>(UiResource.Idle)
    val lodgeState: StateFlow<UiResource<ComplaintResponse>> = _lodgeState.asStateFlow()

    private val _aiPreview = MutableStateFlow<ComplaintAIResponse?>(null)
    val aiPreview: StateFlow<ComplaintAIResponse?> = _aiPreview.asStateFlow()

    private val _myComplaintsState = MutableStateFlow<UiResource<List<ComplaintResponse>>>(UiResource.Idle)
    val myComplaintsState: StateFlow<UiResource<List<ComplaintResponse>>> = _myComplaintsState.asStateFlow()

    private val _detailState = MutableStateFlow<UiResource<ComplaintResponse>>(UiResource.Idle)
    val detailState: StateFlow<UiResource<ComplaintResponse>> = _detailState.asStateFlow()

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    private val _feedState = MutableStateFlow<UiResource<List<ComplaintResponse>>>(UiResource.Idle)
    val feedState: StateFlow<UiResource<List<ComplaintResponse>>> = _feedState.asStateFlow()

    private val _commentsMap = MutableStateFlow<Map<String, List<CommentItem>>>(emptyMap())
    val commentsMap: StateFlow<Map<String, List<CommentItem>>> = _commentsMap.asStateFlow()

    private val _commentsLoadingId = MutableStateFlow<String?>(null)
    val commentsLoadingId: StateFlow<String?> = _commentsLoadingId.asStateFlow()

    private val _notificationsState = MutableStateFlow<UiResource<List<NotificationItem>>>(UiResource.Idle)
    val notificationsState: StateFlow<UiResource<List<NotificationItem>>> = _notificationsState.asStateFlow()

    private val _unreadCount = MutableStateFlow(0)
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    fun previewAi(description: String) {
        if (description.trim().length < 15) {
            _aiPreview.value = null
            return
        }
        viewModelScope.launch {
            runCatching {
                val r = RetrofitClient.api.previewAi(description.trim())
                if (r.isSuccessful) _aiPreview.value = r.body()
            }
        }
    }

    fun submitComplaint(
        title: String,
        description: String,
        location: String,
        ward: String?,
        latitude: Double?,
        longitude: Double?,
        isPublic: Boolean,
        imageFiles: List<File>,
    ) {
        viewModelScope.launch {
            _lodgeState.value = UiResource.Loading
            try {
                val r = RetrofitClient.api.submitComplaint(
                    ComplaintCreate(
                        title       = title.trim(),
                        description = description.trim(),
                        location    = location.trim(),
                        ward        = ward?.trim()?.takeIf { it.isNotBlank() },
                        isPublic    = isPublic,
                        latitude    = latitude,
                        longitude   = longitude,
                    )
                )
                if (r.isSuccessful) {
                    val created = r.body()!!
                    if (imageFiles.isNotEmpty()) {
                        val parts = imageFiles.map { file ->
                            val rb = file.asRequestBody("image/jpeg".toMediaTypeOrNull())
                            MultipartBody.Part.createFormData("files", file.name, rb)
                        }
                        runCatching { RetrofitClient.api.uploadComplaintImages(created.id, parts) }
                    }
                    _lodgeState.value = UiResource.Success(created)
                    loadMyComplaints()
                } else {
                    _lodgeState.value = UiResource.Error(ApiErrorParser.message(r))
                }
            } catch (e: Exception) {
                _lodgeState.value = UiResource.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun resetLodgeState() {
        _lodgeState.value = UiResource.Idle
        _aiPreview.value = null
    }

    fun loadMyComplaints(statusFilter: String? = null) {
        viewModelScope.launch {
            _myComplaintsState.value = UiResource.Loading
            try {
                val r = RetrofitClient.api.myComplaints(statusFilter?.takeIf { it != "all" })
                if (r.isSuccessful) {
                    _myComplaintsState.value = UiResource.Success(r.body().orEmpty())
                } else {
                    _myComplaintsState.value = UiResource.Error(ApiErrorParser.message(r))
                }
            } catch (e: Exception) {
                _myComplaintsState.value = UiResource.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun loadComplaintDetail(id: String) {
        viewModelScope.launch {
            _detailState.value = UiResource.Loading
            try {
                val r = RetrofitClient.api.getComplaint(id)
                if (r.isSuccessful) {
                    _detailState.value = UiResource.Success(r.body()!!)
                } else {
                    _detailState.value = UiResource.Error(ApiErrorParser.message(r))
                }
            } catch (e: Exception) {
                _detailState.value = UiResource.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun submitFeedback(complaintId: String, rating: Int, text: String?, satisfied: Boolean) {
        viewModelScope.launch {
            try {
                val r = RetrofitClient.api.submitFeedback(
                    complaintId,
                    FeedbackRequest(rating = rating, feedbackText = text?.trim()?.ifBlank { null }, satisfied = satisfied),
                )
                if (r.isSuccessful) {
                    _actionMessage.value = r.body()?.message ?: "Submitted"
                    r.body()?.complaint?.let { _detailState.value = UiResource.Success(it) }
                        ?: loadComplaintDetail(complaintId)
                } else {
                    _actionMessage.value = ApiErrorParser.message(r)
                }
            } catch (e: Exception) {
                _actionMessage.value = e.localizedMessage ?: "Error"
            }
        }
    }

    fun fileAppeal(complaintId: String, reason: String) {
        viewModelScope.launch {
            try {
                val r = RetrofitClient.api.fileAppeal(complaintId, AppealRequest(reason.trim()))
                if (r.isSuccessful) {
                    _actionMessage.value = r.body()?.message ?: "Appeal submitted"
                    r.body()?.complaint?.let { _detailState.value = UiResource.Success(it) }
                        ?: loadComplaintDetail(complaintId)
                } else {
                    _actionMessage.value = ApiErrorParser.message(r)
                }
            } catch (e: Exception) {
                _actionMessage.value = e.localizedMessage ?: "Error"
            }
        }
    }

    fun loadPublicFeed(category: String? = null) {
        viewModelScope.launch {
            _feedState.value = UiResource.Loading
            try {
                val r = RetrofitClient.api.publicFeed(category = category?.takeIf { it != "All" })
                if (r.isSuccessful) {
                    _feedState.value = UiResource.Success(r.body().orEmpty())
                } else {
                    _feedState.value = UiResource.Error(ApiErrorParser.message(r))
                }
            } catch (e: Exception) {
                _feedState.value = UiResource.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun upvoteComplaint(complaintId: String) {
        viewModelScope.launch {
            try {
                val r = RetrofitClient.api.upvoteComplaint(complaintId)
                if (r.isSuccessful) {
                    val body = r.body() ?: return@launch
                    val newCount = body.upvotes
                    val liked = body.hasUpvoted
                    (_feedState.value as? UiResource.Success)?.data?.let { cur ->
                        _feedState.value = UiResource.Success(
                            cur.map {
                                if (it.id == complaintId) it.copy(upvotes = newCount, hasUpvoted = liked)
                                else it
                            }
                        )
                    }
                    (_detailState.value as? UiResource.Success)?.data?.let { curDetail ->
                        if (curDetail.id == complaintId) {
                            _detailState.value = UiResource.Success(
                                curDetail.copy(upvotes = newCount, hasUpvoted = liked)
                            )
                        }
                    }
                } else {
                    _actionMessage.value = ApiErrorParser.message(r)
                }
            } catch (e: Exception) {
                _actionMessage.value = e.localizedMessage
            }
        }
    }

    fun loadComments(complaintId: String) {
        viewModelScope.launch {
            _commentsLoadingId.value = complaintId
            try {
                val r = RetrofitClient.api.getComments(complaintId)
                if (r.isSuccessful) {
                    val list = r.body()?.comments.orEmpty()
                    _commentsMap.value = _commentsMap.value + (complaintId to list)
                } else {
                    _actionMessage.value = ApiErrorParser.message(r)
                }
            } catch (e: Exception) {
                _actionMessage.value = e.localizedMessage ?: "Failed to load comments"
            } finally {
                if (_commentsLoadingId.value == complaintId) _commentsLoadingId.value = null
            }
        }
    }

    fun addComment(complaintId: String, text: String, onSuccess: () -> Unit = {}) {
        val cleaned = text.trim()
        if (cleaned.isBlank()) return
        viewModelScope.launch {
            try {
                val r = RetrofitClient.api.addComment(complaintId, CommentCreateRequest(cleaned))
                if (r.isSuccessful) {
                    val created = r.body() ?: return@launch
                    val existing = _commentsMap.value[complaintId].orEmpty()
                    _commentsMap.value = _commentsMap.value + (complaintId to (existing + created))
                    val nextCount = created.commentCount ?: (existing.size + 1)
                    updateComplaintCommentCount(complaintId, nextCount)
                    onSuccess()
                } else {
                    _actionMessage.value = ApiErrorParser.message(r)
                }
            } catch (e: Exception) {
                _actionMessage.value = e.localizedMessage ?: "Failed to post comment"
            }
        }
    }

    fun deleteComment(complaintId: String, commentId: String) {
        viewModelScope.launch {
            try {
                val r = RetrofitClient.api.deleteComment(complaintId, commentId)
                if (r.isSuccessful) {
                    val remaining = _commentsMap.value[complaintId].orEmpty().filterNot { it.id == commentId }
                    _commentsMap.value = _commentsMap.value + (complaintId to remaining)
                    val nextCount = r.body()?.commentCount ?: remaining.size
                    updateComplaintCommentCount(complaintId, nextCount)
                } else {
                    _actionMessage.value = ApiErrorParser.message(r)
                }
            } catch (e: Exception) {
                _actionMessage.value = e.localizedMessage ?: "Failed to delete comment"
            }
        }
    }

    private fun updateComplaintCommentCount(complaintId: String, count: Int) {
        (_feedState.value as? UiResource.Success)?.data?.let { cur ->
            _feedState.value = UiResource.Success(
                cur.map { if (it.id == complaintId) it.copy(commentCount = count) else it }
            )
        }
        (_detailState.value as? UiResource.Success)?.data?.let { curDetail ->
            if (curDetail.id == complaintId) {
                _detailState.value = UiResource.Success(curDetail.copy(commentCount = count))
            }
        }
    }

    fun loadNotifications() {
        viewModelScope.launch {
            _notificationsState.value = UiResource.Loading
            try {
                val r = RetrofitClient.api.listNotifications()
                if (r.isSuccessful) {
                    val items = r.body()?.items.orEmpty()
                    _notificationsState.value = UiResource.Success(items)
                    _unreadCount.value = items.count { !it.isRead }
                } else {
                    _notificationsState.value = UiResource.Error(ApiErrorParser.message(r))
                }
            } catch (e: Exception) {
                _notificationsState.value = UiResource.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun refreshUnreadCount() {
        viewModelScope.launch {
            runCatching {
                val r = RetrofitClient.api.unreadNotificationCount()
                if (r.isSuccessful) _unreadCount.value = r.body()?.unreadCount ?: 0
            }
        }
    }

    fun markNotificationRead(id: String) {
        viewModelScope.launch {
            runCatching {
                if (RetrofitClient.api.markNotificationRead(id).isSuccessful) {
                    loadNotifications()
                }
            }
        }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch {
            runCatching {
                if (RetrofitClient.api.markAllNotificationsRead().isSuccessful) {
                    loadNotifications()
                }
            }
        }
    }

    fun clearActionMessage() { _actionMessage.value = null }
}
