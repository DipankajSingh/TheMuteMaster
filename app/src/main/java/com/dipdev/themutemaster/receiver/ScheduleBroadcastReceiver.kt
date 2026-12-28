package com.dipdev.themutemaster.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.dipdev.themutemaster.data.local.ScheduleDao
import com.dipdev.themutemaster.data.local.MuteStateManager
import com.dipdev.themutemaster.utils.AlarmScheduler
import com.dipdev.themutemaster.utils.CrashReporter
import com.dipdev.themutemaster.utils.MuteDiagnostics
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineExceptionHandler
import javax.inject.Inject

@AndroidEntryPoint
class ScheduleBroadcastReceiver : BroadcastReceiver() {

    @Inject lateinit var muteStateManager: MuteStateManager
    @Inject lateinit var scheduleDao: ScheduleDao
    @Inject lateinit var alarmScheduler: AlarmScheduler
    @Inject lateinit var crashReporter: CrashReporter

    companion object {
        const val EXTRA_SCHEDULE_ID = "extra_schedule_id"
        const val EXTRA_IS_START = "extra_is_start"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val scheduleId = intent.getIntExtra(EXTRA_SCHEDULE_ID, -1)
        val isStart = intent.getBooleanExtra(EXTRA_IS_START, false)

        if (scheduleId == -1) return

        Log.d("ScheduleReceiver", "Alarm triggered for Schedule $scheduleId (isStart=$isStart)")

        val pendingResult = goAsync()
        val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
            crashReporter.recordNonFatal(throwable, context = "ScheduleBroadcastReceiver coroutine crash")
        }
        
        CoroutineScope(Dispatchers.IO + exceptionHandler).launch {
            crashReporter.log("ScheduleBroadcastReceiver: scheduleId=$scheduleId, isStart=$isStart")
            crashReporter.setKey("last_triggered_schedule_id", scheduleId)
            try {
                val schedule = scheduleDao.getScheduleById(scheduleId)
                
                if (schedule == null || !schedule.isEnabled) {
                    muteStateManager.attemptRestore("SCHEDULE_$scheduleId")
                    if (!muteStateManager.isAppMuted()) stopMuteService(context)
                    Log.d("ScheduleReceiver", "Schedule $scheduleId not found or disabled. Ignoring.")
                    return@launch
                }

                val triggerId = "SCHEDULE_$scheduleId"

                if (isStart) {
                    val profile = com.dipdev.themutemaster.data.local.SoundProfile(
                        ringerMode = schedule.ringerMode,
                        muteMedia = schedule.muteMedia,
                        customMediaVolumePercent = schedule.customMediaVolumePercent
                    )
                    MuteDiagnostics.record(context, "schedule_start")
                    muteStateManager.attemptMute(triggerId, profile)
                    if (muteStateManager.isAppMuted()) {
                        startMuteService(context, scheduleId)
                    }
                } else {
                    MuteDiagnostics.record(context, "schedule_end")
                    muteStateManager.attemptRestore(triggerId)
                    if (!muteStateManager.isAppMuted()) {
                        stopMuteService(context)
                    }
                }

                // Reschedule the alarm for the next week/occurrence
                alarmScheduler.schedule(schedule)
            } catch (e: Exception) {
                Log.e("ScheduleReceiver", "Error processing schedule", e)
                crashReporter.recordNonFatal(e, context = "ScheduleBroadcastReceiver internal error")
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun startMuteService(context: Context, scheduleId: Int = -1) {
        try {
            val serviceIntent = Intent(context, com.dipdev.themutemaster.service.MuteService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        } catch (e: Exception) {
            MuteDiagnostics.record(context, "service_start_failed ${e.javaClass.simpleName}")
            Log.e("ScheduleReceiver", "Failed to start MuteService: ${e.message}")
            crashReporter.recordNonFatal(e, context = "ScheduleBroadcastReceiver.startMuteService(scheduleId=$scheduleId)")
        }
    }

    private fun stopMuteService(context: Context) {
        val serviceIntent = Intent(context, com.dipdev.themutemaster.service.MuteService::class.java)
        context.stopService(serviceIntent)
    }
}
