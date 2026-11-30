package `in`.samadhansetu.android.ui.viewmodels

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

sealed class LocationState {
    object Idle : LocationState()
    object Requesting : LocationState()
    data class Locked(
        val lat: Double,
        val lng: Double,
        val accuracyM: Float?,
        val addressHint: String? = null,
        val wardHint: String? = null,
    ) : LocationState()
    object Denied : LocationState()
    data class Unavailable(val reason: String) : LocationState()
    object Cleared : LocationState()
}

class LocationViewModel : ViewModel() {

    private val _locationState = MutableStateFlow<LocationState>(LocationState.Idle)
    val locationState: StateFlow<LocationState> = _locationState.asStateFlow()

    fun markDenied() {
        _locationState.value = LocationState.Denied
    }

    fun clearLocation() {
        _locationState.value = LocationState.Cleared
    }

    fun requestLocation(context: Context, resolveAddress: Boolean = true) {
        viewModelScope.launch {
            acquireLocation(context.applicationContext, resolveAddress = resolveAddress, timeoutMs = 8000L)
        }
    }

    /**
     * Bounded last-chance GPS capture for form submission or camera shutter.
     * Never blocks submission permanently when GPS is unavailable or denied.
     */
    suspend fun awaitQuickFix(context: Context, timeoutMs: Long = 4500L): LocationState.Locked? {
        val current = _locationState.value
        if (current is LocationState.Locked) return current
        if (current is LocationState.Denied || current is LocationState.Cleared) return null
        return acquireLocation(context.applicationContext, resolveAddress = false, timeoutMs = timeoutMs)
    }

    private suspend fun acquireLocation(
        appContext: Context,
        resolveAddress: Boolean,
        timeoutMs: Long,
    ): LocationState.Locked? {
        _locationState.value = LocationState.Requesting
        return try {
            val client = LocationServices.getFusedLocationProviderClient(appContext)
            val cts = CancellationTokenSource()
            val req = CurrentLocationRequest.Builder()
                .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                .setMaxUpdateAgeMillis(15_000L)
                .build()

            val location: Location? = withTimeoutOrNull(timeoutMs) {
                client.getCurrentLocation(req, cts.token).await()
                    ?: client.lastLocation.await()
            } ?: run {
                cts.cancel()
                runCatching { client.lastLocation.await() }.getOrNull()
            }

            if (location == null) {
                _locationState.value = LocationState.Unavailable("GPS signal timed out")
                return null
            }

            val (addrHint, wardHint) = if (resolveAddress) {
                reverseGeocode(appContext, location.latitude, location.longitude)
            } else {
                null to null
            }

            val locked = LocationState.Locked(
                lat         = location.latitude,
                lng         = location.longitude,
                accuracyM   = if (location.hasAccuracy()) location.accuracy else null,
                addressHint = addrHint,
                wardHint    = wardHint,
            )
            _locationState.value = locked
            locked
        } catch (_: SecurityException) {
            _locationState.value = LocationState.Denied
            null
        } catch (e: Exception) {
            _locationState.value = LocationState.Unavailable(e.localizedMessage ?: "Location error")
            null
        }
    }

    private suspend fun reverseGeocode(
        context: Context,
        lat: Double,
        lng: Double,
    ): Pair<String?, String?> = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext null to null
        val geocoder = Geocoder(context, Locale.getDefault())
        val address: Address? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(lat, lng, 1) { list ->
                        if (cont.isActive) cont.resume(list.firstOrNull())
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(lat, lng, 1)?.firstOrNull()
            }
        } catch (_: Exception) {
            null
        }
        if (address == null) return@withContext null to null
        val parts = listOfNotNull(
            address.thoroughfare ?: address.featureName,
            address.subLocality,
            address.locality,
            address.adminArea,
        ).distinct()
        val formatted = parts.joinToString(", ").ifBlank { address.getAddressLine(0) }
        val ward = address.subLocality ?: address.subAdminArea
        formatted to ward
    }
}
