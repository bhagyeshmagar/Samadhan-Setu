package `in`.samadhansetu.android.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.samadhansetu.android.data.api.ApiErrorParser
import `in`.samadhansetu.android.data.api.RetrofitClient
import `in`.samadhansetu.android.data.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

data class AdminDashboardBundle(
    val stats: ComplaintStats,
    val summary: AdminStatsSummary,
)

data class AdminDirectoryBundle(
    val departments: List<DepartmentResponse>,
    val officers: List<OfficerResponse>,
)

class RoleWorkspacesViewModel : ViewModel() {

    private val _nodalState = MutableStateFlow<UiResource<NodalDashboardResponse>>(UiResource.Idle)
    val nodalState: StateFlow<UiResource<NodalDashboardResponse>> = _nodalState.asStateFlow()

    private val _deptComplaintsState = MutableStateFlow<UiResource<List<ComplaintResponse>>>(UiResource.Idle)
    val deptComplaintsState: StateFlow<UiResource<List<ComplaintResponse>>> = _deptComplaintsState.asStateFlow()

    private val _inspectorState = MutableStateFlow<UiResource<InspectorDashboardResponse>>(UiResource.Idle)
    val inspectorState: StateFlow<UiResource<InspectorDashboardResponse>> = _inspectorState.asStateFlow()

    private val _teamState = MutableStateFlow<UiResource<TeamDashboardResponse>>(UiResource.Idle)
    val teamState: StateFlow<UiResource<TeamDashboardResponse>> = _teamState.asStateFlow()

    private val _adminDashState = MutableStateFlow<UiResource<AdminDashboardBundle>>(UiResource.Idle)
    val adminDashState: StateFlow<UiResource<AdminDashboardBundle>> = _adminDashState.asStateFlow()

    private val _adminComplaintsState = MutableStateFlow<UiResource<List<AdminComplaintItem>>>(UiResource.Idle)
    val adminComplaintsState: StateFlow<UiResource<List<AdminComplaintItem>>> = _adminComplaintsState.asStateFlow()

    private val _adminDirectoryState = MutableStateFlow<UiResource<AdminDirectoryBundle>>(UiResource.Idle)
    val adminDirectoryState: StateFlow<UiResource<AdminDirectoryBundle>> = _adminDirectoryState.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    fun clearFeedback() { _feedback.value = null }

    // ─── Nodal / Officer ──────────────────────────────────────────────────────

    fun loadNodalDashboard() {
        viewModelScope.launch {
            _nodalState.value = UiResource.Loading
            try {
                val r = RetrofitClient.api.nodalDashboard()
                if (r.isSuccessful) _nodalState.value = UiResource.Success(r.body()!!)
                else _nodalState.value = UiResource.Error(ApiErrorParser.message(r))
            } catch (e: Exception) {
                _nodalState.value = UiResource.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun assignInspector(complaintId: String, inspectorId: String, notes: String?, priority: String?) {
        runAction {
            val r = RetrofitClient.api.nodalAssignInspector(
                complaintId,
                AssignInspectorRequest(inspectorId, notes?.ifBlank { null }, priority),
            )
            handleWorkflowResult(r) { loadNodalDashboard() }
        }
    }

    fun reviewInspection(complaintId: String, decision: String, reason: String?) {
        runAction {
            val r = RetrofitClient.api.nodalReviewInspection(
                complaintId,
                ReviewInspectionRequest(decision, reason?.ifBlank { null }),
            )
            handleWorkflowResult(r) { loadNodalDashboard() }
        }
    }

    fun assignTeam(complaintId: String, teamId: String, notes: String?, priority: String?) {
        runAction {
            val r = RetrofitClient.api.nodalAssignTeam(
                complaintId,
                AssignTeamRequest(teamId, notes?.ifBlank { null }, priority),
            )
            handleWorkflowResult(r) { loadNodalDashboard() }
        }
    }

    fun assignVerifier(complaintId: String, inspectorId: String, notes: String?, priority: String?) {
        runAction {
            val r = RetrofitClient.api.nodalAssignVerifier(
                complaintId,
                AssignInspectorRequest(inspectorId, notes?.ifBlank { null }, priority),
            )
            handleWorkflowResult(r) { loadNodalDashboard() }
        }
    }

    fun finalDecision(complaintId: String, decision: String, reason: String?) {
        runAction {
            val r = RetrofitClient.api.nodalFinalDecision(
                complaintId,
                FinalDecisionRequest(decision, reason?.ifBlank { null }),
            )
            handleWorkflowResult(r) { loadNodalDashboard() }
        }
    }

    // ─── Department Officer / Supervisor ──────────────────────────────────────

    fun loadDepartmentComplaints(statusFilter: String? = null) {
        viewModelScope.launch {
            _deptComplaintsState.value = UiResource.Loading
            try {
                val r = RetrofitClient.api.departmentComplaints(statusFilter = statusFilter)
                if (r.isSuccessful) _deptComplaintsState.value = UiResource.Success(r.body().orEmpty())
                else _deptComplaintsState.value = UiResource.Error(ApiErrorParser.message(r))
            } catch (e: Exception) {
                _deptComplaintsState.value = UiResource.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun updateComplaintStatus(complaintId: String, status: String, remarks: String?) {
        runAction {
            val r = RetrofitClient.api.updateDepartmentComplaintStatus(
                complaintId,
                ComplaintUpdateRequest(status = status, remarks = remarks?.ifBlank { null }),
            )
            if (r.isSuccessful) {
                _feedback.value = "Updated to ${status.replace("_", " ")}"
                loadDepartmentComplaints()
            } else {
                _feedback.value = ApiErrorParser.message(r)
            }
        }
    }

    fun adjudicateAppeal(complaintId: String, decision: String, notes: String) {
        runAction {
            val r = RetrofitClient.api.adjudicateAppeal(
                complaintId,
                AdjudicateAppealRequest(decision, notes.trim()),
            )
            if (r.isSuccessful) {
                _feedback.value = r.body()?.message ?: "Order recorded"
                loadDepartmentComplaints()
            } else {
                _feedback.value = ApiErrorParser.message(r)
            }
        }
    }

    // ─── Inspection Officer ───────────────────────────────────────────────────

    fun loadInspectorDashboard() {
        viewModelScope.launch {
            _inspectorState.value = UiResource.Loading
            try {
                val r = RetrofitClient.api.inspectorDashboard()
                if (r.isSuccessful) _inspectorState.value = UiResource.Success(r.body()!!)
                else _inspectorState.value = UiResource.Error(ApiErrorParser.message(r))
            } catch (e: Exception) {
                _inspectorState.value = UiResource.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun submitInspection(
        complaintId: String,
        files: List<File>,
        notes: String,
        lat: Double,
        lng: Double,
        accuracyM: Float?,
    ) {
        runAction {
            val r = RetrofitClient.api.inspectorSubmitInspection(
                id          = complaintId,
                files       = toMultipart(files),
                notes       = notes.trim().toTextPart(),
                latitude    = lat.toString().toTextPart(),
                longitude   = lng.toString().toTextPart(),
                gpsAccuracy = accuracyM?.toString()?.toTextPart(),
                gpsSource   = "live_gps".toTextPart(),
            )
            handleWorkflowResult(r) { loadInspectorDashboard() }
        }
    }

    fun submitVerification(
        complaintId: String,
        files: List<File>,
        verdict: String,
        notes: String,
        lat: Double,
        lng: Double,
        accuracyM: Float?,
    ) {
        runAction {
            val r = RetrofitClient.api.inspectorSubmitVerification(
                id          = complaintId,
                files       = toMultipart(files),
                verdict     = verdict.toTextPart(),
                notes       = notes.trim().toTextPart(),
                latitude    = lat.toString().toTextPart(),
                longitude   = lng.toString().toTextPart(),
                gpsAccuracy = accuracyM?.toString()?.toTextPart(),
                gpsSource   = "live_gps".toTextPart(),
            )
            handleWorkflowResult(r) { loadInspectorDashboard() }
        }
    }

    // ─── Field Team Lead ──────────────────────────────────────────────────────

    fun loadTeamDashboard() {
        viewModelScope.launch {
            _teamState.value = UiResource.Loading
            try {
                val r = RetrofitClient.api.teamDashboard()
                if (r.isSuccessful) _teamState.value = UiResource.Success(r.body()!!)
                else _teamState.value = UiResource.Error(ApiErrorParser.message(r))
            } catch (e: Exception) {
                _teamState.value = UiResource.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun teamStartWork(complaintId: String) {
        runAction {
            val r = RetrofitClient.api.teamStartWork(complaintId)
            handleWorkflowResult(r) { loadTeamDashboard() }
        }
    }

    fun teamSubmitResolution(
        complaintId: String,
        files: List<File>,
        atrNotes: String,
        materialsUsed: String?,
        lat: Double?,
        lng: Double?,
        accuracyM: Float?,
    ) {
        runAction {
            val r = RetrofitClient.api.teamSubmitResolution(
                id            = complaintId,
                files         = toMultipart(files),
                atrNotes      = atrNotes.trim().toTextPart(),
                materialsUsed = materialsUsed?.trim()?.ifBlank { null }?.toTextPart(),
                latitude      = lat?.toString()?.toTextPart(),
                longitude     = lng?.toString()?.toTextPart(),
                gpsAccuracy   = accuracyM?.toString()?.toTextPart(),
                gpsSource     = (if (lat != null) "live_gps" else "manual_fallback").toTextPart(),
            )
            handleWorkflowResult(r) { loadTeamDashboard() }
        }
    }

    // ─── Admin ────────────────────────────────────────────────────────────────

    fun loadAdminDashboard() {
        viewModelScope.launch {
            _adminDashState.value = UiResource.Loading
            try {
                val statsDef = async { RetrofitClient.api.adminStats() }
                val sumDef   = async { RetrofitClient.api.adminStatsSummary() }
                val statsRes = statsDef.await()
                val sumRes   = sumDef.await()
                if (statsRes.isSuccessful && sumRes.isSuccessful) {
                    _adminDashState.value = UiResource.Success(
                        AdminDashboardBundle(statsRes.body()!!, sumRes.body()!!)
                    )
                } else {
                    val err = if (!statsRes.isSuccessful) ApiErrorParser.message(statsRes)
                              else ApiErrorParser.message(sumRes)
                    _adminDashState.value = UiResource.Error(err)
                }
            } catch (e: Exception) {
                _adminDashState.value = UiResource.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun loadAdminComplaints(statusFilter: String? = null) {
        viewModelScope.launch {
            _adminComplaintsState.value = UiResource.Loading
            try {
                val r = RetrofitClient.api.adminComplaints(
                    statusFilter = statusFilter?.takeIf { it != "all" }
                )
                if (r.isSuccessful) {
                    _adminComplaintsState.value = UiResource.Success(r.body()?.complaints.orEmpty())
                } else {
                    _adminComplaintsState.value = UiResource.Error(ApiErrorParser.message(r))
                }
            } catch (e: Exception) {
                _adminComplaintsState.value = UiResource.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun loadAdminDirectory() {
        viewModelScope.launch {
            _adminDirectoryState.value = UiResource.Loading
            try {
                val deptsDef    = async { RetrofitClient.api.adminDepartments() }
                val officersDef = async { RetrofitClient.api.adminOfficers() }
                val deptsRes    = deptsDef.await()
                val officersRes = officersDef.await()
                if (deptsRes.isSuccessful && officersRes.isSuccessful) {
                    _adminDirectoryState.value = UiResource.Success(
                        AdminDirectoryBundle(deptsRes.body().orEmpty(), officersRes.body().orEmpty())
                    )
                } else {
                    val err = if (!deptsRes.isSuccessful) ApiErrorParser.message(deptsRes)
                              else ApiErrorParser.message(officersRes)
                    _adminDirectoryState.value = UiResource.Error(err)
                }
            } catch (e: Exception) {
                _adminDirectoryState.value = UiResource.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun createDepartment(
        name: String,
        code: String,
        description: String?,
        contactEmail: String?,
        contactPhone: String?,
    ) {
        runAction {
            val r = RetrofitClient.api.adminCreateDepartment(
                DepartmentCreateRequest(
                    name         = name.trim(),
                    code         = code.trim().uppercase(),
                    description  = description?.trim()?.ifBlank { null },
                    contactEmail = contactEmail?.trim()?.ifBlank { null },
                    contactPhone = contactPhone?.trim()?.ifBlank { null },
                )
            )
            if (r.isSuccessful) {
                _feedback.value = "Department created"
                loadAdminDirectory()
            } else {
                _feedback.value = ApiErrorParser.message(r)
            }
        }
    }

    fun createOfficer(
        name: String,
        email: String,
        password: String,
        phone: String?,
        departmentId: String,
        employeeId: String,
        designation: String?,
    ) {
        runAction {
            val r = RetrofitClient.api.adminCreateOfficer(
                OfficerCreateRequest(
                    email        = email.trim(),
                    name         = name.trim(),
                    password     = password,
                    phone        = phone?.trim()?.ifBlank { null },
                    departmentId = departmentId,
                    employeeId   = employeeId.trim(),
                    designation  = designation?.trim()?.ifBlank { null },
                )
            )
            if (r.isSuccessful) {
                _feedback.value = "Officer account created"
                loadAdminDirectory()
            } else {
                _feedback.value = ApiErrorParser.message(r)
            }
        }
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private fun runAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            try {
                block()
            } catch (e: Exception) {
                _feedback.value = e.localizedMessage ?: "Action failed"
            } finally {
                _busy.value = false
            }
        }
    }

    private fun <T> handleWorkflowResult(r: retrofit2.Response<T>, reload: () -> Unit) {
        if (r.isSuccessful) {
            _feedback.value = "Success"
            reload()
        } else {
            _feedback.value = ApiErrorParser.message(r)
        }
    }

    private fun toMultipart(files: List<File>): List<MultipartBody.Part> =
        files.map { file ->
            MultipartBody.Part.createFormData(
                "files",
                file.name,
                file.asRequestBody("image/jpeg".toMediaTypeOrNull()),
            )
        }

    private fun String.toTextPart() = toRequestBody("text/plain".toMediaTypeOrNull())
}
