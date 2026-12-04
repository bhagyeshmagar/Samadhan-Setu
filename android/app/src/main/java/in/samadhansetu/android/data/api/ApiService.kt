package `in`.samadhansetu.android.data.api

import `in`.samadhansetu.android.data.model.*
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.*

interface ApiService {

    // ─── Auth (/api/auth/*) ───────────────────────────────────────────────────

    @POST("api/auth/login/json")
    suspend fun login(@Body request: UserLogin): Response<UserWithToken>

    @POST("api/auth/google")
    suspend fun loginWithGoogle(@Body request: GoogleLoginRequest): Response<UserWithToken>

    @POST("api/auth/register")
    suspend fun register(@Body request: UserCreate): Response<UserWithToken>

    @POST("api/auth/logout")
    suspend fun logout(): Response<MessageResponse>

    @GET("api/auth/me")
    suspend fun getMe(): Response<UserResponse>

    // ─── Citizen Complaints (/api/complaints/*) ──────────────────────────────

    @POST("api/complaints/")
    suspend fun submitComplaint(@Body body: ComplaintCreate): Response<ComplaintResponse>

    @GET("api/complaints/preview-ai")
    suspend fun previewAi(@Query("description") description: String): Response<ComplaintAIResponse>

    @GET("api/complaints/my")
    suspend fun myComplaints(
        @Query("status_filter") statusFilter: String? = null,
    ): Response<List<ComplaintResponse>>

    @GET("api/complaints/public/feed")
    suspend fun publicFeed(
        @Query("category") category: String? = null,
        @Query("ward") ward: String? = null,
        @Query("sort_by") sortBy: String = "recent",
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 25,
    ): Response<List<ComplaintResponse>>

    @GET("api/complaints/{id}")
    suspend fun getComplaint(@Path("id") id: String): Response<ComplaintResponse>

    @Multipart
    @POST("api/complaints/{id}/upload-images")
    suspend fun uploadComplaintImages(
        @Path("id") id: String,
        @Part files: List<MultipartBody.Part>,
    ): Response<UploadImagesResponse>

    @POST("api/complaints/{id}/upvote")
    suspend fun upvoteComplaint(@Path("id") id: String): Response<UpvoteResponse>

    @GET("api/complaints/{id}/comments")
    suspend fun getComments(
        @Path("id") id: String,
        @Query("page") page: Int = 1,
        @Query("page_size") pageSize: Int = 50,
    ): Response<CommentListResponse>

    @POST("api/complaints/{id}/comments")
    suspend fun addComment(
        @Path("id") id: String,
        @Body body: CommentCreateRequest,
    ): Response<CommentItem>

    @DELETE("api/complaints/{id}/comments/{commentId}")
    suspend fun deleteComment(
        @Path("id") id: String,
        @Path("commentId") commentId: String,
    ): Response<DeleteCommentResponse>

    @POST("api/complaints/{id}/feedback")
    suspend fun submitFeedback(
        @Path("id") id: String,
        @Body body: FeedbackRequest,
    ): Response<ComplaintActionResponse>

    @POST("api/complaints/{id}/appeal")
    suspend fun fileAppeal(
        @Path("id") id: String,
        @Body body: AppealRequest,
    ): Response<ComplaintActionResponse>

    // ─── Multi-Role Workflow (/api/workflow/*) ───────────────────────────────

    @GET("api/workflow/nodal/dashboard")
    suspend fun nodalDashboard(): Response<NodalDashboardResponse>

    @POST("api/workflow/nodal/complaints/{id}/assign-inspector")
    suspend fun nodalAssignInspector(
        @Path("id") id: String,
        @Body body: AssignInspectorRequest,
    ): Response<WorkflowComplaint>

    @POST("api/workflow/nodal/complaints/{id}/review-inspection")
    suspend fun nodalReviewInspection(
        @Path("id") id: String,
        @Body body: ReviewInspectionRequest,
    ): Response<WorkflowComplaint>

    @POST("api/workflow/nodal/complaints/{id}/assign-team")
    suspend fun nodalAssignTeam(
        @Path("id") id: String,
        @Body body: AssignTeamRequest,
    ): Response<WorkflowComplaint>

    @POST("api/workflow/nodal/complaints/{id}/assign-verifier")
    suspend fun nodalAssignVerifier(
        @Path("id") id: String,
        @Body body: AssignInspectorRequest,
    ): Response<WorkflowComplaint>

    @POST("api/workflow/nodal/complaints/{id}/final-decision")
    suspend fun nodalFinalDecision(
        @Path("id") id: String,
        @Body body: FinalDecisionRequest,
    ): Response<WorkflowComplaint>

    @GET("api/workflow/inspector/dashboard")
    suspend fun inspectorDashboard(): Response<InspectorDashboardResponse>

    @Multipart
    @POST("api/workflow/inspector/complaints/{id}/submit-inspection")
    suspend fun inspectorSubmitInspection(
        @Path("id") id: String,
        @Part files: List<MultipartBody.Part>,
        @Part("notes") notes: RequestBody,
        @Part("latitude") latitude: RequestBody,
        @Part("longitude") longitude: RequestBody,
        @Part("gps_accuracy") gpsAccuracy: RequestBody?,
        @Part("gps_source") gpsSource: RequestBody,
    ): Response<WorkflowComplaint>

    @Multipart
    @POST("api/workflow/inspector/complaints/{id}/submit-verification")
    suspend fun inspectorSubmitVerification(
        @Path("id") id: String,
        @Part files: List<MultipartBody.Part>,
        @Part("verdict") verdict: RequestBody,
        @Part("notes") notes: RequestBody,
        @Part("latitude") latitude: RequestBody,
        @Part("longitude") longitude: RequestBody,
        @Part("gps_accuracy") gpsAccuracy: RequestBody?,
        @Part("gps_source") gpsSource: RequestBody,
    ): Response<WorkflowComplaint>

    @GET("api/workflow/team/dashboard")
    suspend fun teamDashboard(): Response<TeamDashboardResponse>

    @POST("api/workflow/team/complaints/{id}/start-work")
    suspend fun teamStartWork(@Path("id") id: String): Response<WorkflowComplaint>

    @Multipart
    @POST("api/workflow/team/complaints/{id}/submit-resolution")
    suspend fun teamSubmitResolution(
        @Path("id") id: String,
        @Part files: List<MultipartBody.Part>,
        @Part("atr_notes") atrNotes: RequestBody,
        @Part("materials_used") materialsUsed: RequestBody?,
        @Part("latitude") latitude: RequestBody?,
        @Part("longitude") longitude: RequestBody?,
        @Part("gps_accuracy") gpsAccuracy: RequestBody?,
        @Part("gps_source") gpsSource: RequestBody,
    ): Response<WorkflowComplaint>

    // ─── Department / Officer / Supervisor (/api/department/*) ───────────────

    @GET("api/department/complaints")
    suspend fun departmentComplaints(
        @Query("status_filter") statusFilter: String? = null,
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 30,
    ): Response<List<ComplaintResponse>>

    @PUT("api/department/complaints/{id}/status")
    suspend fun updateDepartmentComplaintStatus(
        @Path("id") id: String,
        @Body body: ComplaintUpdateRequest,
    ): Response<ComplaintResponse>

    @POST("api/department/complaints/{id}/adjudicate-appeal")
    suspend fun adjudicateAppeal(
        @Path("id") id: String,
        @Body body: AdjudicateAppealRequest,
    ): Response<ComplaintActionResponse>

    // ─── Admin (/api/admin/*) ────────────────────────────────────────────────

    @GET("api/admin/stats")
    suspend fun adminStats(): Response<ComplaintStats>

    @GET("api/admin/stats/summary")
    suspend fun adminStatsSummary(): Response<AdminStatsSummary>

    @GET("api/admin/complaints")
    suspend fun adminComplaints(
        @Query("status_filter") statusFilter: String? = null,
        @Query("category") category: String? = null,
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 50,
    ): Response<AdminComplaintListResponse>

    @GET("api/admin/departments")
    suspend fun adminDepartments(): Response<List<DepartmentResponse>>

    @POST("api/admin/departments")
    suspend fun adminCreateDepartment(@Body body: DepartmentCreateRequest): Response<DepartmentResponse>

    @GET("api/admin/officers")
    suspend fun adminOfficers(): Response<List<OfficerResponse>>

    @POST("api/admin/officers")
    suspend fun adminCreateOfficer(@Body body: OfficerCreateRequest): Response<OfficerResponse>

    // ─── Notifications (/api/notifications*) ──────────────────────────────────

    @GET("api/notifications")
    suspend fun listNotifications(
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 30,
    ): Response<NotificationListResponse>

    @GET("api/notifications/count")
    suspend fun unreadNotificationCount(): Response<UnreadCountResponse>

    @POST("api/notifications/{id}/read")
    suspend fun markNotificationRead(@Path("id") id: String): Response<MessageResponse>

    @POST("api/notifications/read-all")
    suspend fun markAllNotificationsRead(): Response<MessageResponse>

    // ─── Health ───────────────────────────────────────────────────────────────

    @GET("health")
    suspend fun health(): Response<Map<String, String>>
}
