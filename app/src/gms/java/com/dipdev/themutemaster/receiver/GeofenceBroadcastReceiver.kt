package com.dipdev.themutemaster.receiver

import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineExceptionHandler
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.dipdev.themutemaster.R
import com.dipdev.themutemaster.data.local.MuteStateManager
import com.dipdev.themutemaster.utils.CrashReporter
import com.dipdev.themutemaster.utils.MuteDiagnostics
import com.dipdev.themutemaster.data.local.GeofenceDao
import com.dipdev.themutemaster.utils.NotificationConstants
import com.dipdev.themutemaster.utils.hasNotificationPermission
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.dipdev.themutemaster.data.GeofenceManager
import com.dipdev.themutemaster.utils.GeofenceRecovery
import com.google.android.gms.location.GeofencingEvent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class GeofenceBroadcastReceiver : BroadcastReceiver() {

    @Inject lateinit var muteStateManager: MuteStateManager
    @Inject lateinit var crashReporter: CrashReporter
    @Inject lateinit var geofenceDao: GeofenceDao
    @Inject lateinit var geofenceManager: GeofenceManager

    override fun onReceive(context: Context, intent: Intent) {
        val geofencingEvent = GeofencingEvent.fromIntent(intent) ?: run {
            MuteDiagnostics.record(context, "geofence_callback_invalid")
            return
        }
        if (geofencingEvent.hasError()) {
            val errorCode = geofencingEvent.errorCode
            Log.e("GeofenceReceiver", "Error Code: $errorCode")
            MuteDiagnostics.record(context, "geofence_error code=$errorCode")
            crashReporter.log("GeofenceEvent error received")
            crashReporter.setKey("geofence_error_code", errorCode)
            crashReporter.recordNonFatal(
                RuntimeException("GeofencingEvent error: code=$errorCode"),
                context = "GeofenceBroadcastReceiver.onReceive"
            )
            if (errorCode == GeofenceStatusCodes.GEOFENCE_NOT_AVAILABLE) {
                val pending = goAsync()
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    try {
                        GeofenceRecovery.refresh(context, geofenceDao, geofenceManager, "geofence_unavailable")
                    } finally {
                        pending.finish()
                    }
                }
            }
            return
        }

        MuteDiagnostics.record(context, "geofence_callback")
        val pendingResult = goAsync()
        val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
            crashReporter.recordNonFatal(throwable, context = "GeofenceBroadcastReceiver coroutine crash")
        }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + exceptionHandler).launch {
            crashReporter.log("GeofenceBroadcastReceiver: transition=${geofencingEvent.geofenceTransition}, geofences=${geofencingEvent.triggeringGeofences?.map { it.requestId }}")        
            try {
                when (geofencingEvent.geofenceTransition) {
                    Geofence.GEOFENCE_TRANSITION_ENTER -> {
                        geofencingEvent.triggeringGeofences?.forEach { geofence ->
                            val id = geofence.requestId.toIntOrNull()
                            val enabled = id?.let { geofenceDao.getGeofenceById(it)?.isEnabled } == true
                            if (enabled) {
                                MuteDiagnostics.record(context, "geofence_enter")
                                muteStateManager.attemptMute("GEOFENCE_${geofence.requestId}")
                                if (muteStateManager.isAppMuted()) startMuteService(context)
                            } else {
                                MuteDiagnostics.record(context, "geofence_enter_ignored_disabled")
                            }
                        }
                    }
                    Geofence.GEOFENCE_TRANSITION_EXIT -> {
                        geofencingEvent.triggeringGeofences?.forEach { geofence ->
                            MuteDiagnostics.record(context, "geofence_exit")
                            muteStateManager.attemptRestore("GEOFENCE_${geofence.requestId}")
                            if (!muteStateManager.isAppMuted()) {
                                stopMuteService(context)
                            }
                        }
                    }
                    else -> {
                        val transition = geofencingEvent.geofenceTransition
                        Log.e("GeofenceReceiver", "Unknown transition: $transition")
                        crashReporter.recordNonFatal(
                            RuntimeException("Unknown geofence transition type: $transition"),
                            context = "GeofenceBroadcastReceiver.onReceive"
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("GeofenceReceiver", "Error processing geofence transition", e)
                crashReporter.recordNonFatal(e, context = "GeofenceBroadcastReceiver internal error")
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun startMuteService(context: Context) {
        try {
            val intent = Intent(context, com.dipdev.themutemaster.service.MuteService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } catch (e: Exception) {
            MuteDiagnostics.record(context, "service_start_failed ${e.javaClass.simpleName}")
            Log.e("GeofenceReceiver", "Failed to start MuteService: ${e.message}")
            crashReporter.recordNonFatal(e, context = "GeofenceBroadcastReceiver.startMuteService")
        }
    }

    private fun stopMuteService(context: Context) {
        val intent = Intent(context, com.dipdev.themutemaster.service.MuteService::class.java)
        context.stopService(intent)
    }
}
