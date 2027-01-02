package com.example.motolog.service

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import java.util.Locale

data class LocationTagResult(
    val latitude: Double,
    val longitude: Double,
    val stationName: String?
)

class SingleShotLocationHelper(private val context: Context) {
    private val fusedLocationClient = LocationServices.getFusedLocationProviderClient(context)

    /**
     * Executes a strict single-shot high accuracy location fetch.
     * Zero background polling, zero passive battery drain.
     */
    suspend fun fetchSingleShotLocation(): LocationTagResult? = withContext(Dispatchers.IO) {
        // A wedged Play Services task never completes otherwise: cap the
        // whole lookup at 15s so the UI spinner can always recover.
        return@withContext try {
            withTimeout(15_000) { fetchSingleShotLocationInternal() }
        } catch (t: TimeoutCancellationException) {
            null
        }
    }

    @SuppressLint("MissingPermission") // refused permission throws, which both lookups catch
    private suspend fun fetchSingleShotLocationInternal(): LocationTagResult? = withContext(Dispatchers.IO) {
        try {
            var resolvedLocation = try {
                val cancellationTokenSource = CancellationTokenSource()
                fusedLocationClient.getCurrentLocation(
                    Priority.PRIORITY_HIGH_ACCURACY,
                    cancellationTokenSource.token
                ).await()
            } catch (t: Throwable) {
                null
            }

            // Fallback to system LocationManager if Play Services returned null or failed
            if (resolvedLocation == null) {
                try {
                    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
                    if (locationManager != null) {
                        resolvedLocation = locationManager.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER)
                            ?: locationManager.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
                    }
                } catch (t: Throwable) {
                    // Ignore fallback failure
                }
            }

            if (resolvedLocation != null) {
                var stationName: String? = null
                try {
                    val geocoder = Geocoder(context, Locale.getDefault())
                    @Suppress("DEPRECATION")
                    val addresses = geocoder.getFromLocation(resolvedLocation.latitude, resolvedLocation.longitude, 1)
                    if (!addresses.isNullOrEmpty()) {
                        val addr = addresses[0]
                        stationName = addr.featureName ?: addr.thoroughfare ?: addr.locality
                    }
                } catch (e: Exception) {
                    // Geocoding network might be offline, still return coordinates
                }

                LocationTagResult(
                    latitude = resolvedLocation.latitude,
                    longitude = resolvedLocation.longitude,
                    stationName = stationName
                )
            } else {
                null
            }
        } catch (e: Throwable) {
            e.printStackTrace()
            null
        }
    }
}
