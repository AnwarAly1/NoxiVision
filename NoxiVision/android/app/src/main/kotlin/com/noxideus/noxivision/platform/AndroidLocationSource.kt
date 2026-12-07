package com.noxideus.noxivision.platform

import android.annotation.SuppressLint
import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.LocationSource
import com.noxideus.noxivision.core.model.PermissionChecker
import com.noxideus.noxivision.core.model.Whereabouts
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Where the phone is, from Android's LocationManager, and its street address from the Geocoder
 * (ARCHITECTURE.md §6.7). Nothing is tracked: [prepare] asks for one fix as the user starts to
 * speak, and a message waits a moment for it and its address ([current]).
 *
 * The fused provider first (Android 12+, GPS and networks together, high accuracy), then GPS, then
 * the network one. Main thread only, as the session.
 */
// Every request is made after permissions.isGranted(LOCATION), which lint can't follow.
@SuppressLint("MissingPermission")
@Singleton
class AndroidLocationSource @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val permissions: PermissionChecker,
) : LocationSource {
    private val manager: LocationManager? = context.getSystemService(LocationManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The last fix a request found. */
    private var latest: Location? = null
    private var finding: Deferred<Location?>? = null

    /** The last address found, and where; reused while the phone is still near there. */
    private var place: Pair<Location, String>? = null
    private var naming: Pair<Location, Deferred<String?>>? = null

    override fun prepare() {
        if (!permissions.isGranted(AppPermission.LOCATION)) return
        scope.launch { fix()?.let { address(it) } }
    }

    override suspend fun current(waitMs: Long): Whereabouts? = withContext(Dispatchers.Main.immediate) {
        if (!permissions.isGranted(AppPermission.LOCATION)) return@withContext null
        val start = SystemClock.elapsedRealtime()
        val fix = withTimeoutOrNull(waitMs) { fix() } ?: lastKnown() ?: return@withContext null
        val left = waitMs - (SystemClock.elapsedRealtime() - start)
        val address = knownAddress(fix) ?: withTimeoutOrNull(left.coerceAtLeast(MIN_ADDRESS_WAIT_MS)) { address(fix) }
        fix.toWhereabouts(address)
    }

    /** A fix at most [FRESH_MS] old: the last one, the one being found, or a new one. */
    private suspend fun fix(): Location? {
        latest?.takeIf { it.ageMs() <= FRESH_MS }?.let { return it }
        // In the session's scope: a message that stops waiting leaves it to finish for the next one.
        val request = finding?.takeIf { it.isActive } ?: scope.async { request() }.also { finding = it }
        return request.await()
    }

    private suspend fun request(): Location? {
        val manager = manager ?: return null
        val provider = provider(manager) ?: return lastKnown()
        val start = SystemClock.elapsedRealtime()
        val found = try {
            withTimeoutOrNull(REQUEST_TIMEOUT_MS) { currentLocation(manager, provider) }
        } catch (e: SecurityException) {
            Log.w(TAG, "location: not allowed (${e.message})")
            null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "location: $provider refused the request (${e.message})")
            null
        }
        if (found == null) {
            Log.d(TAG, "location: no fix from $provider in ${SystemClock.elapsedRealtime() - start} ms")
            return lastKnown()
        }
        Log.d(TAG, "location: fix from $provider in ${SystemClock.elapsedRealtime() - start} ms (±${found.accuracy.toInt()} m)")
        latest = found
        return found
    }

    private suspend fun currentLocation(manager: LocationManager, provider: String): Location? = suspendCancellableCoroutine { continuation ->
        val cancel = CancellationSignal()
        continuation.invokeOnCancellation { cancel.cancel() }
        val executor = ContextCompat.getMainExecutor(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val request = LocationRequest.Builder(0L)
                .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
                .setDurationMillis(REQUEST_TIMEOUT_MS)
                .build()
            manager.getCurrentLocation(provider, request, cancel, executor) { if (continuation.isActive) continuation.resume(it) }
        } else {
            LocationManagerCompat.getCurrentLocation(manager, provider, cancel, executor) { if (continuation.isActive) continuation.resume(it) }
        }
    }

    /** The first provider that exists and is on. */
    private fun provider(manager: LocationManager): String? = providers().firstOrNull {
        LocationManagerCompat.hasProvider(manager, it) && manager.isProviderEnabled(it)
    }

    private fun providers(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        } else {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        }

    /** The newest fix any provider kept, if not older than [MAX_KNOWN_AGE_MS]. */
    private fun lastKnown(): Location? {
        val manager = manager ?: return latest
        val known = providers().mapNotNull { provider ->
            try {
                if (LocationManagerCompat.hasProvider(manager, provider)) manager.getLastKnownLocation(provider) else null
            } catch (e: SecurityException) {
                null
            } catch (e: IllegalArgumentException) {
                null
            }
        }
        return (known + listOfNotNull(latest)).filter { it.ageMs() <= MAX_KNOWN_AGE_MS }.minByOrNull { it.ageMs() }
    }

    private fun knownAddress(fix: Location): String? = place?.takeIf { (at, _) -> at.distanceTo(fix) <= SAME_PLACE_M }?.second

    /** The street address of [fix]: known, being found, or asked for now. */
    private suspend fun address(fix: Location): String? {
        knownAddress(fix)?.let { return it }
        val inFlight = naming?.takeIf { (at, job) -> job.isActive && at.distanceTo(fix) <= SAME_PLACE_M }?.second
        val job = inFlight ?: scope.async { geocode(fix)?.also { place = fix to it } }.also { naming = fix to it }
        return job.await()
    }

    private suspend fun geocode(fix: Location): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        val start = SystemClock.elapsedRealtime()
        val addresses = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { continuation ->
                    geocoder.getFromLocation(
                        fix.latitude,
                        fix.longitude,
                        1,
                        object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                if (continuation.isActive) continuation.resume(addresses.toList())
                            }

                            override fun onError(errorMessage: String?) {
                                Log.d(TAG, "location: no address ($errorMessage)")
                                if (continuation.isActive) continuation.resume(emptyList())
                            }
                        },
                    )
                }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION") // the listener form is Android 13+
                    geocoder.getFromLocation(fix.latitude, fix.longitude, 1).orEmpty()
                }
            }
        } catch (e: IOException) {
            // No network, or the service is busy: the coordinates go alone.
            Log.d(TAG, "location: no address (${e.message})")
            emptyList()
        } catch (e: IllegalArgumentException) {
            emptyList()
        }
        val line = addresses.firstOrNull()?.line()
        if (line != null) Log.d(TAG, "location: address in ${SystemClock.elapsedRealtime() - start} ms")
        return line
    }

    private fun Address.line(): String? =
        (0..maxAddressLineIndex).mapNotNull { getAddressLine(it)?.trim()?.takeIf(String::isNotEmpty) }.joinToString(", ").ifEmpty { null }

    private fun Location.ageMs(): Long = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000

    private fun Location.toWhereabouts(address: String?) = Whereabouts(
        latitude = latitude,
        longitude = longitude,
        accuracyM = if (hasAccuracy()) accuracy else null,
        speedMps = if (hasSpeed()) speed else null,
        bearingDeg = if (hasBearing()) bearing else null,
        address = address,
        ageMs = ageMs(),
    )

    private companion object {
        const val TAG = "NoxiVision"

        /** A fix this recent is used again: at 50 km/h, 70 m. */
        const val FRESH_MS = 5_000L

        /** A request gives up after this; the last known fix goes instead. */
        const val REQUEST_TIMEOUT_MS = 20_000L

        /** Older fixes are not sent at all. */
        const val MAX_KNOWN_AGE_MS = 30 * 60_000L

        /** The address of a place this near is the same. */
        const val SAME_PLACE_M = 30f

        /** A message waits at least this long for an address, even after a slow fix. */
        const val MIN_ADDRESS_WAIT_MS = 300L
    }
}
