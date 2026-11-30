package `in`.samadhansetu.android.data.api

import android.os.Build
import `in`.samadhansetu.android.BuildConfig
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Thread-safe Retrofit client backed by OkHttp with configurable Base URL,
 * automatic Bearer JWT injection, 401 session-expiry event emission, and
 * authenticated media URL signing for Coil.
 */
object RetrofitClient {

    fun isEmulator(): Boolean {
        val fp = Build.FINGERPRINT.lowercase()
        val model = Build.MODEL.lowercase()
        val brand = Build.BRAND.lowercase()
        val device = Build.DEVICE.lowercase()
        val product = Build.PRODUCT.lowercase()
        return fp.startsWith("generic") ||
            fp.startsWith("unknown") ||
            model.contains("google_sdk") ||
            model.contains("emulator") ||
            model.contains("android sdk built for") ||
            Build.MANUFACTURER.lowercase().contains("genymotion") ||
            (brand.startsWith("generic") && device.startsWith("generic")) ||
            product.contains("sdk_gphone") ||
            product.contains("emulator") ||
            product.contains("simulator")
    }

    fun defaultBaseUrl(): String = if (BuildConfig.DEBUG) {
        if (isEmulator()) "http://10.0.2.2:8000" else "http://127.0.0.1:8000"
    } else {
        BuildConfig.DEFAULT_API_BASE_URL
    }

    @Volatile
    var baseUrl: String = normalizeBaseUrl(defaultBaseUrl())
        private set

    @Volatile
    var bearerToken: String? = null

    private val _unauthorizedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val unauthorizedEvents: SharedFlow<Unit> = _unauthorizedEvents.asSharedFlow()

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BODY
                else HttpLoggingInterceptor.Level.BASIC
    }

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().ifBlank { defaultBaseUrl() }
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return withScheme.trimEnd('/') + "/"
    }

    fun configure(newBaseUrl: String? = null, token: String? = bearerToken) {
        bearerToken = token
        if (newBaseUrl != null) {
            val normalized = normalizeBaseUrl(newBaseUrl)
            if (normalized != baseUrl) {
                baseUrl = normalized
                rebuild()
            }
        }
    }

    /** Build an authenticated image URL (matching frontend getImageUrl in src/lib/api.js). */
    fun authenticatedMediaUrl(rawPath: String?): String {
        if (rawPath.isNullOrBlank()) return ""
        var url = when {
            rawPath.startsWith("http://") || rawPath.startsWith("https://") -> rawPath
            rawPath.startsWith("/api/") -> baseUrl.trimEnd('/') + rawPath
            rawPath.startsWith("/uploads/") -> baseUrl.trimEnd('/') + rawPath
            else -> baseUrl.trimEnd('/') + "/api/media/" + rawPath.trimStart('/')
        }
        val tok = bearerToken
        if (!tok.isNullOrBlank() && !url.contains("token=")) {
            val sep = if ('?' in url) '&' else '?'
            url += "${sep}token=${URLEncoder.encode(tok, "UTF-8")}"
        }
        return url
    }

    private fun buildOkHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val original = chain.request()
            val req = bearerToken?.let { tok ->
                original.newBuilder()
                    .header("Authorization", "Bearer $tok")
                    .build()
            } ?: original
            val response = chain.proceed(req)
            val path = original.url.encodedPath
            if (response.code == 401 && !path.endsWith("/login/json") && !path.endsWith("/register")) {
                _unauthorizedEvents.tryEmit(Unit)
            }
            response
        }
        .addInterceptor(loggingInterceptor)
        .build()

    @Volatile
    private var _retrofit: Retrofit = buildRetrofit()

    @Volatile
    private var _api: ApiService = _retrofit.create(ApiService::class.java)

    private fun buildRetrofit(): Retrofit = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(buildOkHttp())
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    fun rebuild() {
        _retrofit = buildRetrofit()
        _api = _retrofit.create(ApiService::class.java)
    }

    val api: ApiService get() = _api
}
