package com.dipdev.themutemaster.data.local

import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MuteStateManagerTest {

    private lateinit var context: Context
    private lateinit var audioManager: AudioManager
    private lateinit var preferencesManager: PreferencesManager
    private lateinit var muteStateManager: MuteStateManager

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

        preferencesManager = mock {
            on { muteMediaVolumeFlow } doReturn flowOf(true)
        }

        muteStateManager = MuteStateManager(context, preferencesManager)
        
        // Ensure starting from a clean slate
        context.getSharedPreferences("mute_state", Context.MODE_PRIVATE).edit().clear().commit()
        audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
    }

    @Test
    fun `attemptMute mutes ringer and media on first trigger`() = runTest {
        // First trigger
        val isFirst = muteStateManager.attemptMute("Geofence_1")

        assertTrue(isFirst)
        assertTrue(muteStateManager.isAppMuted())
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audioManager.ringerMode)
    }

    @Test
    fun `attemptMute records overlap and preserves a stricter manual ringer`() = runTest {
        muteStateManager.attemptMute("Geofence_1")
        
        // Let's manually change the ringer to something else
        audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT

        // Second trigger should return false (not the first)
        val isFirst = muteStateManager.attemptMute("Geofence_2")

        assertFalse(isFirst)
        assertTrue(muteStateManager.isAppMuted())
        // A new rule must not loosen an already silent ringer.
        assertEquals(AudioManager.RINGER_MODE_SILENT, audioManager.ringerMode)
    }

    @Test
    fun `attemptRestore only unmuted when last trigger is removed`() = runTest {
        muteStateManager.attemptMute("Geofence_1")
        muteStateManager.attemptMute("Geofence_2")

        // First restore attempt
        var restored = muteStateManager.attemptRestore("Geofence_1")
        assertFalse(restored) // Still Geofence_2 active
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audioManager.ringerMode)

        // Second restore attempt
        restored = muteStateManager.attemptRestore("Geofence_2")
        assertTrue(restored) // Now empty, should restore
        assertFalse(muteStateManager.isAppMuted())
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audioManager.ringerMode)
    }

    @Test
    fun `attemptRestore ignores unknown triggers`() = runTest {
        muteStateManager.attemptMute("Geofence_1")

        val restored = muteStateManager.attemptRestore("Unknown_Trigger")
        
        assertFalse(restored)
        assertTrue(muteStateManager.isAppMuted())
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audioManager.ringerMode)
    }

    @Test
    fun `manual unmute preserves occupancy but fresh entry mutes again`() = runTest {
        muteStateManager.attemptMute("GEOFENCE_1")
        audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
        muteStateManager.observeManualChange()
        assertTrue(muteStateManager.isAppMuted())

        muteStateManager.attemptMute("GEOFENCE_1")
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audioManager.ringerMode)

        muteStateManager.attemptRestore("GEOFENCE_1")
        assertFalse(muteStateManager.isAppMuted())
        muteStateManager.attemptMute("GEOFENCE_1")
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audioManager.ringerMode)
    }

    @Test
    fun `media only does not change normal ringer and restores media`() = runTest {
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0)
        val baseline = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        muteStateManager.attemptMute("SCHEDULE_1", SoundProfile(null, true, null))
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audioManager.ringerMode)
        assertEquals(0, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
        muteStateManager.attemptRestore("SCHEDULE_1")
        assertEquals(baseline, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
    }
}
