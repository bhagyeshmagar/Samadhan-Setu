package `in`.samadhansetu.android.data.model

import com.google.gson.annotations.SerializedName

// ─── Role Constants & Helpers (matches backend app/models/orm/enums.py) ─────

object AppRoles {
    const val CITIZEN            = "citizen"
    const val OFFICER            = "officer"
    const val NODAL_OFFICER      = "nodal_officer"
    const val INSPECTION_OFFICER = "inspection_officer"
    const val TEAM_LEAD          = "team_lead"
    const val SUPERVISOR         = "supervisor"
    const val ADMIN              = "admin"
    const val SUPER_ADMIN        = "super_admin"

    fun normalize(role: String?): String = role?.trim()?.lowercase().orEmpty()
}

// ─── Auth (matches app/schemas/user.py & app/routers/auth.py) ───────────────

data class UserLogin(
    val email: String,
    val password: String,
)

data class GoogleLoginRequest(
    @SerializedName("id_token") val idToken: String,
)

data class UserCreate(
    val email: String,
    val name: String,
    val password: String,
    val phone: String? = null,
)

data class UserResponse(
    val id: String,
    val email: String,
    val name: String,
    val phone: String? = null,
    val role: String,
    @SerializedName("department_id") val departmentId: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
)

data class UserWithToken(
    val user: UserResponse,
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("token_type") val tokenType: String = "bearer",
)

// ─── Citizen / Staff Complaints (matches complaint.py & complaint_access.py) ─

data class ComplaintCreate(
    val title: String,
    val description: String,
    val location: String,
    val ward: String? = null,
    @SerializedName("is_public") val isPublic: Boolean = true,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val category: String? = null,
)

data class StatusLogResponse(
    val id: String? = null,
    @SerializedName("complaint_id") val complaintId: String? = null,
    @SerializedName("from_status") val fromStatus: String? = null,
    @SerializedName("to_status") val toStatus: String,
    val remarks: String? = null,
    val notes: String? = null,
    @SerializedName("actor_role") val actorRole: String? = null,
    @SerializedName("updated_by") val updatedBy: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    val timestamp: String? = null,
)

data class ComplaintUserSnippet(
    val id: String? = null,
    val name: String? = null,
    val email: String? = null,
    val phone: String? = null,
    @SerializedName("is_anonymous") val isAnonymous: Boolean? = null,
)

data class ComplaintResponse(
    val id: String,
    @SerializedName("complaint_number") val complaintNumber: String? = null,
    @SerializedName("user_id") val userId: String? = null,
    val title: String,
    val category: String,
    val subcategory: String? = null,
    val description: String,
    val location: String? = null,
    val address: String? = null,
    val ward: String? = null,
    val city: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerializedName("is_public") val isPublic: Boolean? = true,
    val priority: String? = "low",
    @SerializedName("priority_score") val priorityScore: Double? = 0.0,
    @SerializedName("urgency_score") val urgencyScore: Int? = 0,
    @SerializedName("ai_confidence") val aiConfidence: Double? = null,
    val status: String = "submitted",
    @SerializedName("department_id") val departmentId: String? = null,
    @SerializedName("department_name") val departmentName: String? = null,
    @SerializedName("assigned_officer_id") val assignedOfficerId: String? = null,
    @SerializedName("assigned_officer_name") val assignedOfficerName: String? = null,
    @SerializedName("sla_breached") val slaBreached: Boolean? = null,
    @SerializedName("appeal_level") val appealLevel: Int? = 0,
    @SerializedName("action_taken_report") val actionTakenReport: String? = null,
    val upvotes: Int? = 0,
    @SerializedName("has_upvoted") val hasUpvoted: Boolean? = false,
    @SerializedName("comment_count") val commentCount: Int? = 0,
    val attachments: List<String>? = emptyList(),
    @SerializedName("citizen_evidence") val citizenEvidence: List<String>? = emptyList(),
    @SerializedName("inspection_images") val inspectionImages: List<String>? = emptyList(),
    @SerializedName("resolution_proof") val resolutionProof: List<String>? = emptyList(),
    @SerializedName("verification_proof") val verificationProof: List<String>? = emptyList(),
    @SerializedName("resolution_remarks") val resolutionRemarks: String? = null,
    @SerializedName("citizen_rating") val citizenRating: Int? = null,
    @SerializedName("feedback_text") val feedbackText: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("updated_at") val updatedAt: String? = null,
    @SerializedName("resolved_at") val resolvedAt: String? = null,
    val deadline: String? = null,
    val user: ComplaintUserSnippet? = null,
    @SerializedName("status_logs") val statusLogs: List<StatusLogResponse>? = emptyList(),
    @SerializedName("status_history") val statusHistory: List<StatusLogResponse>? = emptyList(),
) {
    val displayNumber: String get() = complaintNumber ?: id.take(8).uppercase()
    val displayLogs: List<StatusLogResponse> get() =
        (statusLogs?.takeIf { it.isNotEmpty() } ?: statusHistory).orEmpty()
    val displayAttachments: List<String> get() =
        (citizenEvidence?.takeIf { it.isNotEmpty() } ?: attachments).orEmpty()
}

data class ComplaintAIResponse(
    val category: String,
    val priority: String,
    @SerializedName("priority_score") val priorityScore: Double,
    @SerializedName("urgency_score") val urgencyScore: Int,
    val confidence: Double,
    @SerializedName("department_id") val departmentId: String? = null,
)

data class FeedbackRequest(
    val rating: Int,
    @SerializedName("feedback_text") val feedbackText: String? = null,
    val satisfied: Boolean? = null,
)

data class AppealRequest(
    val reason: String,
)

data class ComplaintActionResponse(
    val message: String,
    val complaint: ComplaintResponse? = null,
    @SerializedName("appeal_level") val appealLevel: Int? = null,
    val authority: String? = null,
)

data class UpvoteResponse(
    val message: String,
    val upvotes: Int = 0,
    @SerializedName("has_upvoted") val hasUpvoted: Boolean = true,
)

data class CommentItem(
    val id: String,
    @SerializedName("complaint_id") val complaintId: String? = null,
    @SerializedName("user_name") val userName: String = "Citizen",
    @SerializedName("user_role") val userRole: String? = null,
    val body: String,
    @SerializedName("is_owner") val isOwner: Boolean = false,
    @SerializedName("can_delete") val canDelete: Boolean = false,
    @SerializedName("comment_count") val commentCount: Int? = null,
    @SerializedName("created_at") val createdAt: String? = null,
)

data class CommentListResponse(
    val comments: List<CommentItem> = emptyList(),
    val total: Int = 0,
    val page: Int = 1,
    @SerializedName("page_size") val pageSize: Int = 50,
)

data class CommentCreateRequest(
    val body: String,
)

data class DeleteCommentResponse(
    val deleted: Boolean = true,
    @SerializedName("comment_count") val commentCount: Int = 0,
)

data class UploadImagesResponse(
    val message: String? = null,
    val uploaded: List<String> = emptyList(),
    val rejected: List<Map<String, String>> = emptyList(),
)

// ─── Multi-Role Workflow (matches app/routers/workflow.py) ───────────────────

data class WorkflowProofItem(
    val id: String,
    val stage: String? = null,
    val url: String? = null,
    @SerializedName("media_type") val mediaType: String,
    @SerializedName("file_name") val fileName: String? = null,
    @SerializedName("s3_key") val s3Key: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerializedName("distance_from_citizen_m") val distanceFromCitizenM: Int? = null,
    @SerializedName("uploaded_by_name") val uploadedByName: String? = null,
    val notes: String? = null,
    @SerializedName("captured_at") val capturedAt: String? = null,
)

data class WorkflowProofGroups(
    val citizen: List<WorkflowProofItem> = emptyList(),
    val inspection: List<WorkflowProofItem> = emptyList(),
    val resolution: List<WorkflowProofItem> = emptyList(),
    val verification: List<WorkflowProofItem> = emptyList(),
)

data class WorkflowComplaint(
    val id: String,
    @SerializedName("complaint_number") val complaintNumber: String? = null,
    val title: String,
    val description: String,
    val category: String,
    val priority: String = "medium",
    val status: String = "submitted",
    val address: String? = null,
    val ward: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerializedName("department_id") val departmentId: String? = null,
    @SerializedName("nodal_officer_id") val nodalOfficerId: String? = null,
    @SerializedName("assigned_inspector_id") val assignedInspectorId: String? = null,
    @SerializedName("verification_inspector_id") val verificationInspectorId: String? = null,
    @SerializedName("assigned_team_id") val assignedTeamId: String? = null,
    @SerializedName("rework_reason") val reworkReason: String? = null,
    @SerializedName("resolution_remarks") val resolutionRemarks: String? = null,
    @SerializedName("sla_deadline") val slaDeadline: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    val proofs: WorkflowProofGroups = WorkflowProofGroups(),
) {
    val displayNumber: String get() = complaintNumber ?: id.take(8).uppercase()
}

data class NodalInspectorSummary(
    val id: String,
    val name: String,
    val email: String? = null,
    val designation: String? = null,
    @SerializedName("active_tasks") val activeTasks: Int = 0,
)

data class NodalTeamSummary(
    val id: String,
    val name: String,
    val code: String? = null,
    @SerializedName("active_tasks") val activeTasks: Int = 0,
    @SerializedName("daily_capacity") val dailyCapacity: Int = 0,
    @SerializedName("ward_coverage") val wardCoverage: List<String> = emptyList(),
)

data class NodalDashboardResponse(
    @SerializedName("department_id") val departmentId: String? = null,
    val complaints: List<WorkflowComplaint> = emptyList(),
    val inspectors: List<NodalInspectorSummary> = emptyList(),
    val teams: List<NodalTeamSummary> = emptyList(),
)

data class InspectorDashboardResponse(
    @SerializedName("inspector_id") val inspectorId: String? = null,
    val complaints: List<WorkflowComplaint> = emptyList(),
)

data class TeamInfoSummary(
    val id: String,
    val name: String,
    val code: String? = null,
    @SerializedName("ward_coverage") val wardCoverage: List<String> = emptyList(),
)

data class TeamDashboardResponse(
    val team: TeamInfoSummary? = null,
    val complaints: List<WorkflowComplaint> = emptyList(),
)

data class AssignInspectorRequest(
    @SerializedName("inspector_id") val inspectorId: String,
    val notes: String? = null,
    val priority: String? = null,
)

data class ReviewInspectionRequest(
    val decision: String, // "approve" | "rework" | "reassign"
    val reason: String? = null,
    @SerializedName("new_inspector_id") val newInspectorId: String? = null,
)

data class AssignTeamRequest(
    @SerializedName("team_id") val teamId: String,
    val notes: String? = null,
    val priority: String? = null,
)

data class FinalDecisionRequest(
    val decision: String, // "approve" | "rework_team" | "reassign_team" | "reverify"
    val reason: String? = null,
    @SerializedName("new_team_id") val newTeamId: String? = null,
    @SerializedName("new_inspector_id") val newInspectorId: String? = null,
)

// ─── Department / Supervisor Actions (matches departments.py) ────────────────

data class ComplaintUpdateRequest(
    val status: String? = null,
    val remarks: String? = null,
    val notes: String? = null,
    @SerializedName("assigned_officer_id") val assignedOfficerId: String? = null,
)

data class AdjudicateAppealRequest(
    val decision: String, // "reopen_rework" | "final_close"
    val notes: String,
)

// ─── Admin (matches app/routers/admin.py & schemas/complaint.py) ─────────────

data class ComplaintStats(
    val total: Int = 0,
    val submitted: Int = 0,
    val verified: Int = 0,
    val assigned: Int = 0,
    @SerializedName("in_progress") val inProgress: Int = 0,
    val resolved: Int = 0,
    val closed: Int = 0,
    val reopened: Int = 0,
    val appealed: Int = 0,
    @SerializedName("by_category") val byCategory: Map<String, Int> = emptyMap(),
    @SerializedName("by_priority") val byPriority: Map<String, Int> = emptyMap(),
)

data class AdminStatsSummary(
    @SerializedName("total_complaints") val totalComplaints: Int = 0,
    @SerializedName("active_complaints") val activeComplaints: Int = 0,
    @SerializedName("resolved_complaints") val resolvedComplaints: Int = 0,
    @SerializedName("resolution_rate") val resolutionRate: Int = 0,
    @SerializedName("total_tasks") val totalTasks: Int = 0,
    @SerializedName("tasks_completed") val tasksCompleted: Int = 0,
)

data class AdminComplaintItem(
    val id: String,
    val title: String,
    val category: String,
    val status: String,
    val priority: String = "medium",
    val location: String? = null,
    val ward: String? = null,
    @SerializedName("department_id") val departmentId: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
)

data class AdminComplaintListResponse(
    val total: Int = 0,
    val page: Int = 1,
    @SerializedName("per_page") val perPage: Int = 50,
    val complaints: List<AdminComplaintItem> = emptyList(),
)

data class DepartmentResponse(
    val id: String,
    val name: String,
    val code: String,
    val description: String? = null,
    @SerializedName("contact_email") val contactEmail: String? = null,
    @SerializedName("contact_phone") val contactPhone: String? = null,
    @SerializedName("is_active") val isActive: Boolean = true,
)

data class DepartmentCreateRequest(
    val name: String,
    val code: String,
    val description: String? = null,
    @SerializedName("contact_email") val contactEmail: String? = null,
    @SerializedName("contact_phone") val contactPhone: String? = null,
    @SerializedName("is_active") val isActive: Boolean = true,
)

data class OfficerCreateRequest(
    val email: String,
    val name: String,
    val password: String,
    val phone: String? = null,
    @SerializedName("department_id") val departmentId: String,
    @SerializedName("employee_id") val employeeId: String,
    val designation: String? = null,
)

data class OfficerResponse(
    val id: String,
    @SerializedName("user_id") val userId: String,
    val email: String,
    val name: String,
    val phone: String? = null,
    @SerializedName("department_id") val departmentId: String,
    @SerializedName("department_name") val departmentName: String? = null,
    @SerializedName("employee_id") val employeeId: String,
    val designation: String? = null,
    @SerializedName("is_active") val isActive: Boolean = true,
    @SerializedName("total_resolved") val totalResolved: Int = 0,
    @SerializedName("avg_resolution_hours") val avgResolutionHours: Double = 0.0,
    val rating: Double = 0.0,
)

// ─── Notifications (matches app/routers/notifications.py) ────────────────────

data class NotificationItem(
    val id: String,
    @SerializedName("complaint_id") val complaintId: String? = null,
    val type: String = "status_change",
    val title: String,
    val body: String,
    @SerializedName("is_read") val isRead: Boolean = false,
    @SerializedName("read_at") val readAt: String? = null,
    @SerializedName("created_at") val createdAt: String,
)

data class NotificationListResponse(
    val total: Int = 0,
    val page: Int = 1,
    @SerializedName("per_page") val perPage: Int = 20,
    val items: List<NotificationItem> = emptyList(),
)

data class UnreadCountResponse(
    @SerializedName("unread_count") val unreadCount: Int = 0,
)

data class MessageResponse(
    val message: String? = null,
    val ok: Boolean? = null,
)
