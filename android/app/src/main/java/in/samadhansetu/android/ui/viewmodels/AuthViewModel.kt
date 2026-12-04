package `in`.samadhansetu.android.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import `in`.samadhansetu.android.data.api.ApiErrorParser
import `in`.samadhansetu.android.data.api.RetrofitClient
import `in`.samadhansetu.android.data.model.GoogleLoginRequest
import `in`.samadhansetu.android.data.model.UserCreate
import `in`.samadhansetu.android.data.model.UserLogin
import `in`.samadhansetu.android.data.prefs.AppPreferences
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

sealed class AuthState {
    object Idle : AuthState()
    object Loading : AuthState()
    data class Success(val role: String, val name: String) : AuthState()
    data class Error(val message: String) : AuthState()
    object LoggedOut : AuthState()
}

class AuthViewModel(private val prefs: AppPreferences) : ViewModel() {

    private val _state = MutableStateFlow<AuthState>(AuthState.Idle)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    private val _serverTestMessage = MutableStateFlow<String?>(null)
    val serverTestMessage: StateFlow<String?> = _serverTestMessage.asStateFlow()

    val token: Flow<String?> = prefs.token
    val role: Flow<String?> = prefs.role
    val userName: Flow<String?> = prefs.userName
    val userEmail: Flow<String?> = prefs.userEmail
    val baseUrl: Flow<String> = prefs.baseUrl
    val language: Flow<String> = prefs.language
    val theme: Flow<String> = prefs.theme

    fun login(email: String, password: String) {
        viewModelScope.launch {
            _state.value = AuthState.Loading
            try {
                val r = RetrofitClient.api.login(UserLogin(email.trim(), password))
                if (r.isSuccessful) {
                    val body = r.body()!!
                    val u = body.user
                    RetrofitClient.bearerToken = body.accessToken
                    prefs.saveSession(
                        token  = body.accessToken,
                        userId = u.id,
                        name   = u.name,
                        email  = u.email,
                        role   = u.role.lowercase(),
                    )
                    _state.value = AuthState.Success(u.role.lowercase(), u.name)
                } else {
                    _state.value = AuthState.Error(ApiErrorParser.message(r))
                }
            } catch (e: Exception) {
                _state.value = AuthState.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun loginWithGoogle(idToken: String) {
        viewModelScope.launch {
            _state.value = AuthState.Loading
            try {
                val r = RetrofitClient.api.loginWithGoogle(GoogleLoginRequest(idToken = idToken))
                if (r.isSuccessful) {
                    val body = r.body()!!
                    val u = body.user
                    RetrofitClient.bearerToken = body.accessToken
                    prefs.saveSession(
                        token  = body.accessToken,
                        userId = u.id,
                        name   = u.name,
                        email  = u.email,
                        role   = u.role.lowercase(),
                    )
                    _state.value = AuthState.Success(u.role.lowercase(), u.name)
                } else {
                    _state.value = AuthState.Error(ApiErrorParser.message(r))
                }
            } catch (e: Exception) {
                _state.value = AuthState.Error(e.localizedMessage ?: "Google Sign-In failed")
            }
        }
    }

    fun register(name: String, email: String, phone: String?, password: String) {
        viewModelScope.launch {
            _state.value = AuthState.Loading
            try {
                val cleanPhone = phone?.trim()?.takeIf { it.isNotBlank() }
                val r = RetrofitClient.api.register(
                    UserCreate(
                        email    = email.trim(),
                        name     = name.trim(),
                        password = password,
                        phone    = cleanPhone,
                    )
                )
                if (r.isSuccessful) {
                    val body = r.body()!!
                    val u = body.user
                    RetrofitClient.bearerToken = body.accessToken
                    prefs.saveSession(
                        token  = body.accessToken,
                        userId = u.id,
                        name   = u.name,
                        email  = u.email,
                        role   = u.role.lowercase(),
                    )
                    _state.value = AuthState.Success(u.role.lowercase(), u.name)
                } else {
                    _state.value = AuthState.Error(ApiErrorParser.message(r))
                }
            } catch (e: Exception) {
                _state.value = AuthState.Error(e.localizedMessage ?: "Network error")
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            runCatching { RetrofitClient.api.logout() }
            clearLocalSession()
        }
    }

    fun clearLocalSession() {
        viewModelScope.launch {
            RetrofitClient.bearerToken = null
            prefs.clearSession()
            _state.value = AuthState.LoggedOut
        }
    }

    fun updateBaseUrl(newUrl: String, testAfter: Boolean = false) {
        val normalized = RetrofitClient.normalizeBaseUrl(newUrl).trimEnd('/')
        RetrofitClient.configure(newBaseUrl = normalized)
        viewModelScope.launch {
            prefs.setBaseUrl(normalized)
            if (testAfter) testConnection()
        }
    }

    fun testConnection() {
        viewModelScope.launch {
            _serverTestMessage.value = "…"
            try {
                val r = RetrofitClient.api.health()
                _serverTestMessage.value = if (r.isSuccessful) {
                    "OK (${r.body()?.get("db_status") ?: "healthy"})"
                } else {
                    "HTTP ${r.code()}"
                }
            } catch (e: Exception) {
                _serverTestMessage.value = e.localizedMessage ?: "Unreachable"
            }
        }
    }

    fun setLanguage(lang: String) {
        viewModelScope.launch { prefs.setLanguage(lang) }
    }

    fun setTheme(theme: String) {
        viewModelScope.launch { prefs.setTheme(theme) }
    }

    fun resetState() {
        _state.value = AuthState.Idle
    }

    class Factory(private val prefs: AppPreferences) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = AuthViewModel(prefs) as T
    }
}
