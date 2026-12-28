package com.dipdev.themutemaster.ui.screens.schedules

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dipdev.themutemaster.data.local.ScheduleDao
import com.dipdev.themutemaster.data.local.ScheduleEntity
import com.dipdev.themutemaster.utils.ScheduleReconciler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AddScheduleViewModel @Inject constructor(
    private val scheduleDao: ScheduleDao,
    private val scheduleReconciler: ScheduleReconciler,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val scheduleId: String? = savedStateHandle.get<String>("id")
    private var existingSchedule: ScheduleEntity? = null
    
    val isEditing: Boolean
        get() = scheduleId != null && scheduleId != "null"

    var scheduleName by mutableStateOf("")
    var startTimeMins by mutableIntStateOf(540) // 9:00 AM
    var endTimeMins by mutableIntStateOf(1020) // 5:00 PM
    var activeDays by mutableStateOf(setOf(1, 2, 3, 4, 5)) // Mon-Fri
    var isEnabled by mutableStateOf(true)

    // Sound Profile Settings
    var muteMedia by mutableStateOf(false)
    var customMediaVolumePercent by mutableStateOf<Int?>(null)

    init {
        scheduleId?.let { idStr ->
            if (idStr != "null") {
                viewModelScope.launch {
                    val id = idStr.toIntOrNull() ?: return@launch
                    existingSchedule = scheduleDao.getScheduleById(id)
                    existingSchedule?.let { schedule ->
                        scheduleName = schedule.name
                        startTimeMins = schedule.startTimeMins
                        endTimeMins = schedule.endTimeMins
                        activeDays = if (schedule.daysOfWeek.isEmpty()) emptySet() else schedule.daysOfWeek.split(",").mapNotNull { it.toIntOrNull() }.toSet()
                        isEnabled = schedule.isEnabled
                        muteMedia = schedule.muteMedia
                        customMediaVolumePercent = schedule.customMediaVolumePercent
                    }
                }
            }
        }
    }

    fun toggleDay(day: Int) {
        val updated = activeDays.toMutableSet()
        if (updated.contains(day)) updated.remove(day) else updated.add(day)
        activeDays = updated
    }

    var saving by mutableStateOf(false)
        private set

    fun saveChanges(onComplete: () -> Unit, onError: (String) -> Unit) {
        if (saving) return
        if (activeDays.isEmpty()) {
            onError("Select at least one day.")
            return
        }
        if (startTimeMins == endTimeMins) {
            onError("Choose different start and end times.")
            return
        }
        if (isEditing && existingSchedule == null) {
            onError("Wait for the schedule to load.")
            return
        }
        val daysStr = activeDays.sorted().joinToString(",")
        val schedule = ScheduleEntity(
            id = existingSchedule?.id ?: 0,
            name = scheduleName.ifEmpty { "My Schedule" },
            startTimeMins = startTimeMins,
            endTimeMins = endTimeMins,
            daysOfWeek = daysStr,
            isEnabled = isEnabled,
            ringerMode = android.media.AudioManager.RINGER_MODE_VIBRATE,
            muteMedia = muteMedia,
            customMediaVolumePercent = customMediaVolumePercent
        )

        saving = true
        viewModelScope.launch {
            try {
                val id = if (schedule.id == 0) scheduleDao.insertSchedule(schedule).toInt()
                else {
                    check(scheduleDao.updateSchedule(schedule) == 1)
                    schedule.id
                }
                existingSchedule = schedule.copy(id = id)
                scheduleReconciler.reconcile(id)
                onComplete()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                onError("Could not save schedule. Please try again.")
            } finally {
                saving = false
            }
        }
    }

    fun deleteSchedule(onComplete: () -> Unit, onError: (String) -> Unit) {
        if (saving) return
        val row = existingSchedule ?: return
        saving = true
        viewModelScope.launch {
            try {
                scheduleDao.deleteSchedule(row)
                scheduleReconciler.reconcile(row.id)
                onComplete()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                onError("Could not delete schedule. Please try again.")
            } finally {
                saving = false
            }
        }
    }
}
