package com.dipdev.themutemaster.data.local

import android.content.Context
import android.media.AudioManager
import com.dipdev.themutemaster.utils.MuteDiagnostics
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MuteStateManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesManager: PreferencesManager
) {
    private val prefs = context.getSharedPreferences("mute_state", Context.MODE_PRIVATE)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mutex = Mutex()

    private data class Rule(val ringer: Int?, val media: Int?)
    private data class State(
        val rules: Map<String, Rule>,
        val ringer: MuteSessionPolicy.ChannelState,
        val media: MuteSessionPolicy.ChannelState
    )

    /** Register eligibility independently from whether the user or app owns audio. */
    suspend fun attemptMute(triggerId: String, profile: SoundProfile? = null): Boolean = mutex.withLock {
        val old = loadState()
        val first = old.rules.isEmpty()
        val muteMedia = if (profile == null) preferencesManager.muteMediaVolumeFlow.first() else profile.muteMedia
        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val media = if (muteMedia) 0 else profile?.customMediaVolumePercent?.coerceIn(0, 100)
            ?.let { (maxVolume * (it / 100f)).toInt() }
        val ringer = if (profile == null) AudioManager.RINGER_MODE_VIBRATE else profile.ringerMode
        val next = old.rules + (triggerId to Rule(ringer, media))
        applyRules(old, next, if (triggerId in old.rules) "duplicate_enter" else "enter")
        first
    }

    /** Always remove the rule and its own overrides, regardless of current ringer mode. */
    suspend fun attemptRestore(triggerId: String): Boolean = mutex.withLock {
        val old = loadState()
        if (triggerId !in old.rules) {
            MuteDiagnostics.record(context, "exit_unknown active=${old.rules.size}")
            if (old.rules.isEmpty() && (old.ringer.applied != null || old.media.applied != null)) {
                applyRules(old, old.rules, "retry_pending_restore")
            }
            return@withLock false
        }
        val next = old.rules - triggerId
        applyRules(old, next, "exit")
        next.isEmpty()
    }

    /** Service broadcasts may be from the app itself; compare with its last actual write. */
    suspend fun observeManualChange() = mutex.withLock {
        val old = loadState()
        if (old.rules.isNotEmpty()) applyRules(old, old.rules, "ringer_observed")
    }

    fun isAppMuted(): Boolean = loadState().rules.isNotEmpty()

    suspend fun activeScheduleIds(): Set<Int> = mutex.withLock {
        loadState().rules.keys.mapNotNull { id ->
            if (id.startsWith("SCHEDULE_")) id.removePrefix("SCHEDULE_").toIntOrNull() else null
        }.toSet()
    }

    private fun applyRules(old: State, next: Map<String, Rule>, reason: String) {
        val prevRinger = old.rules.filterValues { it.ringer != null }.keys
        val prevMedia = old.rules.filterValues { it.media != null }.keys
        val ringerTargets = next.mapNotNull { (id, rule) -> rule.ringer?.let { id to it } }.toMap()
        val mediaTargets = next.mapNotNull { (id, rule) -> rule.media?.let { id to it } }.toMap()
        val ringerActual = audioManager.ringerMode
        val mediaActual = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val ringerPlan = MuteSessionPolicy.plan(old.ringer, prevRinger, ringerTargets, ringerActual, true)
        val mediaPlan = MuteSessionPolicy.plan(old.media, prevMedia, mediaTargets, mediaActual, false)

        // Persist occupancy first. A failed Android write must not lose the ENTER/EXIT.
        if (!saveState(State(next, beforeWrite(old.ringer, ringerPlan), old.media))) return
        val ringer = applyChannel("ringer", old.ringer, ringerPlan, { audioManager.ringerMode }) {
            audioManager.ringerMode = it
        }
        if (!saveState(State(next, ringer, beforeWrite(old.media, mediaPlan)))) return
        val media = applyMediaChannel(old.media, mediaPlan, mediaActual, mediaTargets.keys) { progress ->
            saveState(State(next, ringer, progress))
        }
        if (!saveState(State(next, ringer, media))) return
        MuteDiagnostics.record(context,
            "$reason active=${next.size} ringer=$ringerActual->${audioManager.ringerMode} " +
                "media=$mediaActual->${audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)} " +
                "ringerOverrides=${ringer.overridden.size} mediaOverrides=${media.overridden.size}")
    }

    // During a final restore retain the old ownership until the audio write is verified.
    // Otherwise process death between persisting and restoring can strand muted audio.
    private fun beforeWrite(old: MuteSessionPolicy.ChannelState, plan: MuteSessionPolicy.Plan) =
        if (plan.target != null && plan.state.applied == null)
            MuteSessionPolicy.ChannelState(old.original, old.applied, plan.state.overridden)
        else plan.state

    private fun applyChannel(
        channel: String,
        old: MuteSessionPolicy.ChannelState,
        plan: MuteSessionPolicy.Plan,
        read: () -> Int,
        write: (Int) -> Unit
    ): MuteSessionPolicy.ChannelState {
        val target = plan.target ?: return plan.state
        return try {
            write(target)
            if (read() == target) plan.state else {
                MuteDiagnostics.record(context, "$channel write_mismatch")
                MuteSessionPolicy.ChannelState(old.original, old.applied, plan.state.overridden)
            }
        } catch (e: Exception) {
            MuteDiagnostics.record(context, "$channel write_failed ${e.javaClass.simpleName}")
            MuteSessionPolicy.ChannelState(old.original, old.applied, plan.state.overridden)
        }
    }

    /**
     * Some OEM builds accept a relative volume adjustment but silently ignore a direct
     * stream index write when the app isn't playing media. Try the standard absolute
     * API first; only if it returns normally without effect, use bounded single steps.
     * Stop on denied writes, unchanged steps, or an unexpected volume change.
     */
    private fun applyMediaChannel(
        old: MuteSessionPolicy.ChannelState,
        plan: MuteSessionPolicy.Plan,
        initial: Int,
        activeIds: Set<String>,
        checkpoint: (MuteSessionPolicy.ChannelState) -> Boolean
    ): MuteSessionPolicy.ChannelState {
        val target = plan.target ?: return plan.state
        val stream = AudioManager.STREAM_MUSIC
        val read = { audioManager.getStreamVolume(stream) }
        val original = plan.state.original ?: old.original
        var confirmed = MuteSessionPolicy.ChannelState(old.original, old.applied, plan.state.overridden)

        fun relinquish(): MuteSessionPolicy.ChannelState {
            MuteDiagnostics.record(context, "media_write_interrupted")
            return MuteSessionPolicy.ChannelState(null, null, plan.state.overridden + activeIds)
        }

        return try {
            if (read() != initial) return relinquish()
            audioManager.setStreamVolume(stream, target, 0)
            var current = read()
            if (current == target) return plan.state
            if (current != initial) return relinquish()

            // Public relative API; never start silent playback or toggle a mute latch.
            MuteDiagnostics.record(context, "media_absolute_ignored_try_steps")
            val max = audioManager.getStreamMaxVolume(stream)
            if (target !in 0..max || current !in 0..max || original == null) return confirmed
            repeat(minOf(kotlin.math.abs(target - current), 32)) {
                if (read() != current) return relinquish()
                val direction = if (target > current) 1 else -1
                val expected = current + direction
                val pending = MuteSessionPolicy.ChannelState(original, expected, plan.state.overridden)
                // Keep the expected partial ownership durable before each write.
                if (!checkpoint(pending)) return confirmed
                audioManager.adjustStreamVolume(stream,
                    if (direction > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
                val actual = read()
                if (actual == current) {
                    MuteDiagnostics.record(context, "media_step_ignored")
                    return confirmed
                }
                if (actual != expected) return relinquish()
                current = actual
                confirmed = pending
                if (current == target) return plan.state
            }
            MuteDiagnostics.record(context, "media_partial_write")
            confirmed
        } catch (e: Exception) {
            // Do not retry an explicit permission error through another API.
            MuteDiagnostics.record(context, "media_write_failed ${e.javaClass.simpleName}")
            confirmed
        }
    }

    private fun loadState(): State {
        val raw = prefs.getString("rules_v2", null)
        if (raw == null) {
            // Preserve legacy known active IDs and owned baselines conservatively on upgrade.
            val ids = prefs.getStringSet("active_triggers", emptySet()).orEmpty().toSet()
            if (ids.isEmpty()) return State(emptyMap(), MuteSessionPolicy.ChannelState.empty(), MuteSessionPolicy.ChannelState.empty())
            val actualRinger = audioManager.ringerMode
            val actualMedia = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val oldRinger = prefs.getInt("original_ringer_mode", actualRinger)
            val oldMedia = prefs.getInt("original_media_volume", actualMedia)
            val savedMedia = prefs.contains("original_media_volume")
            val rules = ids.associateWith {
                Rule(if (actualRinger == AudioManager.RINGER_MODE_NORMAL) AudioManager.RINGER_MODE_VIBRATE else actualRinger,
                    if (savedMedia && actualMedia == 0) 0 else null)
            }
            return State(rules,
                if (actualRinger == AudioManager.RINGER_MODE_NORMAL)
                    MuteSessionPolicy.ChannelState(null, null, ids)
                else MuteSessionPolicy.ChannelState(oldRinger, actualRinger, emptySet()),
                if (savedMedia && actualMedia == 0)
                    MuteSessionPolicy.ChannelState(oldMedia, actualMedia, emptySet())
                else MuteSessionPolicy.ChannelState.empty())
        }
        return try {
            val obj = JSONObject(raw)
            val rules = obj.keys().asSequence().associateWith { id ->
                val v = obj.getJSONObject(id)
                Rule(nullableInt(v, "ringer"), nullableInt(v, "media"))
            }
            State(rules, loadChannel("ringer_v2"), loadChannel("media_v2"))
        } catch (e: Exception) {
            MuteDiagnostics.record(context, "state_decode_failed")
            State(emptyMap(), MuteSessionPolicy.ChannelState.empty(), MuteSessionPolicy.ChannelState.empty())
        }
    }

    private fun nullableInt(obj: JSONObject, key: String): Int? =
        if (obj.isNull(key) || !obj.has(key)) null else obj.getInt(key)

    private fun loadChannel(key: String): MuteSessionPolicy.ChannelState {
        val raw = prefs.getString(key, null) ?: return MuteSessionPolicy.ChannelState.empty()
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("overridden") ?: JSONArray()
        val ids = (0 until arr.length()).map { arr.getString(it) }.toSet()
        return MuteSessionPolicy.ChannelState(nullableInt(obj, "original"), nullableInt(obj, "applied"), ids)
    }

    private fun channelJson(state: MuteSessionPolicy.ChannelState) = JSONObject().apply {
        put("original", state.original ?: JSONObject.NULL)
        put("applied", state.applied ?: JSONObject.NULL)
        put("overridden", JSONArray(state.overridden.toList()))
    }.toString()

    private fun saveState(state: State): Boolean {
        val rules = JSONObject()
        state.rules.forEach { (id, rule) ->
            rules.put(id, JSONObject().apply {
                put("ringer", rule.ringer ?: JSONObject.NULL)
                put("media", rule.media ?: JSONObject.NULL)
            })
        }
        val saved = prefs.edit()
            .putString("rules_v2", rules.toString())
            .putString("ringer_v2", channelJson(state.ringer))
            .putString("media_v2", channelJson(state.media))
            .putStringSet("active_triggers", state.rules.keys.toSet())
            .commit()
        if (!saved) MuteDiagnostics.record(context, "state_persist_failed")
        return saved
    }
}
