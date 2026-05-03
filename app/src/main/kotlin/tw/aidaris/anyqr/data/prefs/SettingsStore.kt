package tw.aidaris.anyqr.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore("anyqr_settings")

@Singleton
class SettingsStore @Inject constructor(@ApplicationContext private val ctx: Context) {
    private val activeTagKey = stringPreferencesKey("active_tag_id")
    private val defaultDupSecondsKey = intPreferencesKey("default_duplicate_window_seconds")
    private val seededKey = stringPreferencesKey("seeded_v1")
    private val hapticKey = stringPreferencesKey("haptic_on_complete")
    private val soundKey = stringPreferencesKey("sound_on_complete")
    private val postBatchCooldownKey = intPreferencesKey("post_batch_cooldown_seconds")

    val activeTagId: Flow<UUID?> =
        ctx.dataStore.data.map { it[activeTagKey]?.let(UUID::fromString) }

    val defaultDuplicateWindowSeconds: Flow<Int> =
        ctx.dataStore.data.map { it[defaultDupSecondsKey] ?: 300 }

    val isSeededFlow: Flow<Boolean> =
        ctx.dataStore.data.map { it[seededKey] == "1" }

    val hapticOnCompleteFlow: Flow<Boolean> =
        ctx.dataStore.data.map { it[hapticKey] == "1" }

    val soundOnCompleteFlow: Flow<Boolean> =
        ctx.dataStore.data.map { it[soundKey] == "1" }

    /** Seconds to keep camera ingestion paused after finishing a batch. 0 = no pause. */
    val postBatchCooldownSecondsFlow: Flow<Int> =
        ctx.dataStore.data.map { it[postBatchCooldownKey] ?: 2 }

    suspend fun setPostBatchCooldownSeconds(seconds: Int) {
        ctx.dataStore.edit { it[postBatchCooldownKey] = seconds.coerceIn(0, 30) }
    }

    suspend fun setHapticOnComplete(enabled: Boolean) {
        ctx.dataStore.edit { it[hapticKey] = if (enabled) "1" else "0" }
    }

    suspend fun setSoundOnComplete(enabled: Boolean) {
        ctx.dataStore.edit { it[soundKey] = if (enabled) "1" else "0" }
    }

    suspend fun setActiveTag(id: UUID?) {
        ctx.dataStore.edit { p ->
            if (id == null) p.remove(activeTagKey) else p[activeTagKey] = id.toString()
        }
    }

    suspend fun setDefaultDuplicateWindowSeconds(seconds: Int) {
        ctx.dataStore.edit { it[defaultDupSecondsKey] = seconds }
    }

    suspend fun markSeeded() = ctx.dataStore.edit { it[seededKey] = "1" }
}
