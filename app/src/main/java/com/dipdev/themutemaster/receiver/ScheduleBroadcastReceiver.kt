package com.dipdev.themutemaster.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.dipdev.themutemaster.utils.CrashReporter
import com.dipdev.themutemaster.utils.ScheduleReconciler
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineExceptionHandler
import javax.inject.Inject

@AndroidEntryPoint
class ScheduleBroadcastReceiver : BroadcastReceiver() {

    @Inject lateinit var reconciler: ScheduleReconciler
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
                // Callback type can be stale or delayed; actual wall-clock membership wins.
                reconciler.reconcile(scheduleId)
            } catch (e: Exception) {
                Log.e("ScheduleReceiver", "Error processing schedule", e)
                crashReporter.recordNonFatal(e, context = "ScheduleBroadcastReceiver internal error")
            } finally {
                pendingResult.finish()
            }
        }
    }

}
