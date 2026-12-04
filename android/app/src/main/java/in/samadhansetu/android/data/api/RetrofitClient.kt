package `in`.samadhansetu.android.data.api

import android.os.Build
import `in`.samadhansetu.android.BuildConfig
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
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

    // Never use Level.BODY — buffering multi-MB geotagged JPEG uploads in RAM spikes heap and GC.
    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC
                else HttpLoggingInterceptor.Level.NONE
    }

    @Volatile
    private var httpCache: Cache? = null

    fun initCache(cacheDir: File) {
        if (httpCache == null) {
            httpCache = Cache(File(cacheDir, "samadhan_http_cache"), 10L * 1024L * 1024L)
            rebuild()
        }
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
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(5, 3, TimeUnit.MINUTES))
        .apply { httpCache?.let { cache(it) } }
        .addInterceptor { chain ->
            val original = chain.request()
            val reqBuilder = original.newBuilder()
                .header("X-Client-Platform", "android")
            bearerToken?.let { tok ->
                reqBuilder.header("Authorization", "Bearer $tok")
            }
            val response = chain.proceed(reqBuilder.build())
            val path = original.url.encodedPath
            if (response.code == 401 &&
                !path.endsWith("/login/json") &&
                !path.endsWith("/register") &&
                !path.endsWith("/google")
            ) {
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
