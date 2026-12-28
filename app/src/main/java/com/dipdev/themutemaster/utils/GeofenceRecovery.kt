package com.dipdev.themutemaster.utils

import android.content.Context
import com.dipdev.themutemaster.data.GeofenceManager
import com.dipdev.themutemaster.data.local.GeofenceDao

/** A bounded recovery attempt on app open or provider error, not a continuous location poll. */
object GeofenceRecovery {
    private const val COOLDOWN_MS = 15 * 60 * 1000L

    @Synchronized
    private fun claim(context: Context): Boolean {
        val prefs = context.getSharedPreferences("mute_diagnostics", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong("last_recovery", 0L)
        if (now >= last && now - last < COOLDOWN_MS) return false
        prefs.edit().putLong("last_recovery", now).apply()
        return true
    }

    suspend fun refresh(context: Context, dao: GeofenceDao, manager: GeofenceManager, reason: String) {
        if (!claim(context)) return
        try {
            val enabled = dao.getAllEnabledGeofencesOneShot()
            MuteDiagnostics.record(context, "registration_refresh reason=$reason count=${enabled.size}")
            enabled.forEach { manager.addGeofence(it) }
        } catch (e: Exception) {
            MuteDiagnostics.record(context, "registration_refresh_failed ${e.javaClass.simpleName}")
        }
    }
}
