package com.brgvlabs.driftsound.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.brgvlabs.driftsound.data.model.CustomMix
import com.brgvlabs.driftsound.data.model.SoundEntity
import com.brgvlabs.driftsound.data.model.SynthPreset
import com.brgvlabs.driftsound.data.model.UsageSession
import kotlinx.coroutines.flow.Flow

@Dao
interface SoundDao {
    @Query("SELECT * FROM sounds ORDER BY category ASC, displayName ASC")
    fun getAllSounds(): Flow<List<SoundEntity>>

    @Query("SELECT * FROM sounds WHERE category = :category ORDER BY displayName ASC")
    fun getSoundsByCategory(category: String): Flow<List<SoundEntity>>

    @Query("SELECT * FROM sounds WHERE isFavorite = 1")
    fun getFavoriteSounds(): Flow<List<SoundEntity>>

    @Query("SELECT * FROM sounds WHERE id = :id")
    suspend fun getSoundById(id: String): SoundEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSounds(sounds: List<SoundEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSound(sound: SoundEntity)

    @Query("UPDATE sounds SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun setFavorite(id: String, isFavorite: Boolean)

    @Query("UPDATE sounds SET localFilePath = :filePath WHERE id = :id")
    suspend fun updateLocalFilePath(id: String, filePath: String)

    @Query("UPDATE sounds SET localFilePath = NULL WHERE id = :id")
    suspend fun clearLocalFilePath(id: String)

    @Query("SELECT * FROM custom_mixes ORDER BY createdAt DESC")
    fun getAllCustomMixes(): Flow<List<CustomMix>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomMix(mix: CustomMix)

    @Query("DELETE FROM custom_mixes WHERE id = :mixId")
    suspend fun deleteCustomMix(mixId: Int)

    @Query("SELECT * FROM synth_presets ORDER BY createdAt DESC")
    fun getAllSynthPresets(): Flow<List<SynthPreset>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSynthPreset(preset: SynthPreset)

    @Query("DELETE FROM synth_presets WHERE id = :presetId")
    suspend fun deleteSynthPreset(presetId: Int)

    @Query("SELECT COUNT(*) FROM sounds WHERE source = 'generated'")
    suspend fun countCoreSounds(): Int

    @Query("SELECT COUNT(*) FROM sounds WHERE source != 'generated' AND source != 'bundled'")
    suspend fun countRemoteSounds(): Int

    @Query("SELECT soundIdsCsv FROM custom_mixes")
    suspend fun getAllCustomMixSoundIdsCsv(): List<String>

    @Query("UPDATE sounds SET localFilePath = NULL")
    suspend fun clearAllLocalFilePaths()

    @Query("DELETE FROM sounds WHERE source != 'generated' AND source != 'bundled'")
    suspend fun clearRemoteCache()

    @Query("DELETE FROM sounds WHERE source != 'generated' AND source != 'bundled' AND isFavorite = 0 AND id NOT IN (:protectedIds)")
    suspend fun clearUnusedRemoteSounds(protectedIds: List<String>)

    @Query("DELETE FROM sounds WHERE source IN ('deezer', 'itunes') AND isFavorite = 0")
    suspend fun deleteLegacyShortPreviews()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUsageSession(session: UsageSession): Long

    @Query("SELECT * FROM usage_sessions WHERE startedAtMillis >= :sinceMillis ORDER BY startedAtMillis DESC")
    fun getUsageSessionsSince(sinceMillis: Long): Flow<List<UsageSession>>

    @Query("SELECT * FROM usage_sessions ORDER BY startedAtMillis DESC LIMIT :limit")
    fun getRecentUsageSessions(limit: Int = 50): Flow<List<UsageSession>>

    @Query("DELETE FROM usage_sessions")
    suspend fun clearUsageHistory()
}
