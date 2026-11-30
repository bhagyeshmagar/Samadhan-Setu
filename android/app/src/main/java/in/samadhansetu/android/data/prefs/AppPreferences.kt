package `in`.samadhansetu.android.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import `in`.samadhansetu.android.data.api.RetrofitClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "samadhan_prefs")

/**
 * Jetpack DataStore wrapper for persistent app state:
 * JWT token, user profile snippet, API Base URL, language ("en"/"hi"/"mr"), and theme ("light"/"dark"/"system").
 */
class AppPreferences(context: Context) {

    private val store = context.dataStore

    companion object {
        val KEY_TOKEN      = stringPreferencesKey("jwt_token")
        val KEY_ROLE       = stringPreferencesKey("user_role")
        val KEY_USER_ID    = stringPreferencesKey("user_id")
        val KEY_USER_NAME  = stringPreferencesKey("user_name")
        val KEY_USER_EMAIL = stringPreferencesKey("user_email")
        val KEY_BASE_URL   = stringPreferencesKey("api_base_url")
        val KEY_LANGUAGE   = stringPreferencesKey("language")
        val KEY_THEME      = stringPreferencesKey("theme")
    }

    val token: Flow<String?> = store.data.map { it[KEY_TOKEN] }
    val role: Flow<String?> = store.data.map { it[KEY_ROLE] }
    val userId: Flow<String?> = store.data.map { it[KEY_USER_ID] }
    val userName: Flow<String?> = store.data.map { it[KEY_USER_NAME] }
    val userEmail: Flow<String?> = store.data.map { it[KEY_USER_EMAIL] }
    val baseUrl: Flow<String> = store.data.map {
        it[KEY_BASE_URL]?.takeIf { url -> url.isNotBlank() } ?: RetrofitClient.defaultBaseUrl()
    }
    val language: Flow<String> = store.data.map { it[KEY_LANGUAGE] ?: "en" }
    val theme: Flow<String> = store.data.map { it[KEY_THEME] ?: "system" }

    suspend fun saveSession(token: String, userId: String, name: String, email: String, role: String) {
        store.edit { prefs ->
            prefs[KEY_TOKEN]      = token
            prefs[KEY_USER_ID]    = userId
            prefs[KEY_USER_NAME]  = name
            prefs[KEY_USER_EMAIL] = email
            prefs[KEY_ROLE]       = role
        }
    }

    suspend fun clearSession() {
        store.edit { prefs ->
            prefs.remove(KEY_TOKEN)
            prefs.remove(KEY_ROLE)
            prefs.remove(KEY_USER_ID)
            prefs.remove(KEY_USER_NAME)
            prefs.remove(KEY_USER_EMAIL)
        }
    }

    suspend fun setBaseUrl(url: String) {
        store.edit { it[KEY_BASE_URL] = url.trim().trimEnd('/') }
    }

    suspend fun setLanguage(lang: String) {
        if (lang in setOf("en", "hi", "mr")) {
            store.edit { it[KEY_LANGUAGE] = lang }
        }
    }

    suspend fun setTheme(theme: String) {
        if (theme in setOf("system", "light", "dark")) {
            store.edit { it[KEY_THEME] = theme }
        }
    }
}
