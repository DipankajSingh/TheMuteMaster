package com.dipdev.themutemaster.data

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.dipdev.themutemaster.data.local.GeofenceEntity
import com.dipdev.themutemaster.utils.MuteDiagnostics
import com.dipdev.themutemaster.receiver.GeofenceBroadcastReceiver
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GmsGeofenceManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val muteStateManager: com.dipdev.themutemaster.data.local.MuteStateManager
) : GeofenceManager {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val client = LocationServices.getGeofencingClient(context)

    private val geofencePendingIntent: PendingIntent by lazy {
        val intent = Intent(context, GeofenceBroadcastReceiver::class.java)
        // FLAG_MUTABLE is required for Android 12+ (S) compatibility
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        PendingIntent.getBroadcast(context, 0, intent, flags)
    }

    /**
     * Safely adds a geofence. Returns true if request was sent successfully.
     */
    override fun addGeofence(entity: GeofenceEntity): Boolean {
        if (!hasLocationPermission()) {
            MuteDiagnostics.record(context, "geofence_registration_permission_missing")
            Log.e("GeofenceManager", "Cannot add geofence: Location permission missing.")
            return false
        }

        if (!entity.isEnabled) return false

        try {
            val geofence = Geofence.Builder()
                .setRequestId(entity.id.toString())
                .setCircularRegion(entity.latitude, entity.longitude, entity.radius)
                .setExpirationDuration(Geofence.NEVER_EXPIRE)
                .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
                .build()

            val request = GeofencingRequest.Builder()
                .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
                .addGeofence(geofence)
                .build()

            // SECURITY: The try-catch handles the case where perm is revoked *during* execution
            client.addGeofences(request, geofencePendingIntent).run {
                addOnSuccessListener { MuteDiagnostics.record(context, "geofence_registration_ok"); Log.d("GeofenceManager", "Added Geofence: ${entity.id}") }
                addOnFailureListener { MuteDiagnostics.record(context, "geofence_registration_failed ${it.javaClass.simpleName}"); Log.e("GeofenceManager", "Failed to add: ${it.message}") }
            }
            return true
        } catch (e: SecurityException) {
            Log.e("GeofenceManager", "Security Exception adding geofence: ${e.message}")
            return false
        } catch (e: Exception) {
            Log.e("GeofenceManager", "Unknown error adding geofence: ${e.message}")
            return false
        }
    }

    /**
     * Removes a geofence and checks if we need to unmute.
     */
    override fun removeGeofence(entity: GeofenceEntity) {
        // Removing geofences technically doesn't require FINE_LOCATION in all API levels,
        // but checking "lastLocation" DOES. So we check safely.

        try {
            // 1. Remove from System (Stop tracking)
            client.removeGeofences(listOf(entity.id.toString())).addOnSuccessListener {
                MuteDiagnostics.record(context, "geofence_removed")
                safeUnmute(entity.id)
            }.addOnFailureListener {
                Log.e("GeofenceManager", "Failed to remove: ${it.message}")
            }
        } catch (e: Exception) {
            Log.e("GeofenceManager", "Error removing geofence: ${e.message}")
        }
    }

    private fun safeUnmute(entityId: Int) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                muteStateManager.attemptRestore("GEOFENCE_$entityId")
                if (!muteStateManager.isAppMuted()) {
                    val intent = Intent(context, com.dipdev.themutemaster.service.MuteService::class.java)
                    context.stopService(intent)
                }
            } catch (e: Exception) {
                MuteDiagnostics.record(context, "geofence_removed_cleanup_failed ${e.javaClass.simpleName}")
            }
        }
    }

    private fun hasLocationPermission(): Boolean {
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val hasBackground = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return hasFine && hasBackground
    }
}
