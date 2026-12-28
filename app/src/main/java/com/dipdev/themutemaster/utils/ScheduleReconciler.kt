package com.dipdev.themutemaster.utils

import android.content.Context
import android.content.Intent
import android.os.Build
import com.dipdev.themutemaster.data.local.MuteStateManager
import com.dipdev.themutemaster.data.local.ScheduleDao
import com.dipdev.themutemaster.data.local.ScheduleEntity
import com.dipdev.themutemaster.data.local.SoundProfile
import com.dipdev.themutemaster.service.MuteService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

/** Serialize schedule refreshes and derive eligibility from the database and actual local time. */
@Singleton
class ScheduleReconciler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: ScheduleDao,
    private val alarms: AlarmScheduler,
    private val state: MuteStateManager
) {
    private val mutex = Mutex()

    suspend fun reconcile(scheduleId: Int) = mutex.withLock {
        val row = dao.getScheduleById(scheduleId)
        if (row?.isEnabled == true) {
            val window = alarms.evaluate(row)
            alarms.schedule(row, window)
            if (window.active) apply(row) else state.attemptRestore("SCHEDULE_$scheduleId")
        } else {
            alarms.cancel(scheduleId)
            state.attemptRestore("SCHEDULE_$scheduleId")
        }
        refreshService()
    }

    suspend fun reconcileAll() = mutex.withLock {
        val enabled = dao.getEnabledSchedules()
        val now = Calendar.getInstance()
        val evaluated = enabled.map { it to alarms.evaluate(it, now) }
        evaluated.forEach { (row, window) -> alarms.schedule(row, window) }
        val active = evaluated.filter { it.second.active }.map { it.first }
        val activeIds = active.map { it.id }.toSet()
        // Add still-eligible rules before removing stale ones to protect overlaps.
        active.forEach { apply(it) }
        val enabledIds = enabled.map { it.id }.toSet()
        (state.activeScheduleIds() - activeIds).forEach { id ->
            state.attemptRestore("SCHEDULE_$id")
            if (id !in enabledIds) alarms.cancel(id)
        }
        refreshService()
    }

    private suspend fun apply(row: ScheduleEntity) {
        state.attemptMute("SCHEDULE_${row.id}",
            SoundProfile(row.ringerMode, row.muteMedia, row.customMediaVolumePercent))
    }

    private fun refreshService() {
        val intent = Intent(context, MuteService::class.java)
        try {
            if (state.isAppMuted()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
                else context.startService(intent)
            } else context.stopService(intent)
        } catch (e: Exception) {
            MuteDiagnostics.record(context, "schedule_service_failed ${e.javaClass.simpleName}")
        }
    }
}
