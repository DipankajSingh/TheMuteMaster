package com.dipdev.themutemaster.utils

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.dipdev.themutemaster.data.local.ScheduleEntity
import com.dipdev.themutemaster.receiver.ScheduleBroadcastReceiver
import java.util.Calendar

import javax.inject.Inject
import dagger.hilt.android.qualifiers.ApplicationContext

class AlarmScheduler @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun schedule(scheduleEntity: ScheduleEntity, window: ScheduleWindowPolicy.Evaluation = evaluate(scheduleEntity)) {
        if (!scheduleEntity.isEnabled) {
            cancel(scheduleEntity)
            return
        }

        scheduleNextAlarm(scheduleEntity, isStart = true, triggerAtMillis = window.nextStartMillis)
        scheduleNextAlarm(scheduleEntity, isStart = false, triggerAtMillis = window.nextEndMillis)
    }

    fun hasExactAlarmPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun cancel(scheduleEntity: ScheduleEntity) = cancel(scheduleEntity.id)

    fun cancel(scheduleId: Int) {
        val startIntent = createPendingIntent(scheduleId, isStart = true)
        val endIntent = createPendingIntent(scheduleId, isStart = false)

        alarmManager.cancel(startIntent)
        alarmManager.cancel(endIntent)
        Log.d("AlarmScheduler", "Cancelled alarms for Schedule $scheduleId")
    }

    fun evaluate(scheduleEntity: ScheduleEntity, now: Calendar = Calendar.getInstance()): ScheduleWindowPolicy.Evaluation =
        ScheduleWindowPolicy.evaluate(now, scheduleEntity.startTimeMins, scheduleEntity.endTimeMins, scheduleEntity.daysOfWeek)

    private fun scheduleNextAlarm(scheduleEntity: ScheduleEntity, isStart: Boolean, triggerAtMillis: Long?) {
        val pendingIntent = createPendingIntent(scheduleEntity.id, isStart)
        if (triggerAtMillis == null) {
            alarmManager.cancel(pendingIntent)
            Log.w("AlarmScheduler", "No valid next occurrence found for Schedule ${scheduleEntity.id} ($isStart)")
            return
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                } else {
                    // Fallback to inexact if permission not granted
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                }
            } else {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
            Log.d("AlarmScheduler", "Scheduled alarm for Schedule ${scheduleEntity.id} (isStart=$isStart) at ${java.util.Date(triggerAtMillis)}")
        } catch (e: SecurityException) {
            Log.e("AlarmScheduler", "SecurityException scheduling exact alarm: ${e.message}")
            // Permission may be revoked between checking and arming an exact alarm.
            try {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            } catch (fallback: SecurityException) {
                Log.e("AlarmScheduler", "Alarm fallback failed", fallback)
            }
        }
    }

    private fun createPendingIntent(scheduleId: Int, isStart: Boolean): PendingIntent {
        val intent = Intent(context, ScheduleBroadcastReceiver::class.java).apply {
            putExtra(ScheduleBroadcastReceiver.EXTRA_SCHEDULE_ID, scheduleId)
            putExtra(ScheduleBroadcastReceiver.EXTRA_IS_START, isStart)
        }
        
        // Use a unique request code by combining ID and start/end state
        val requestCode = (scheduleId * 2) + (if (isStart) 1 else 0)

        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }

        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            flags
        )
    }

}
