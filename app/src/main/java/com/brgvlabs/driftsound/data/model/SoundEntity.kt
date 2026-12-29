package com.brgvlabs.driftsound.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sounds")
data class SoundEntity(
    @PrimaryKey val id: String,            // e.g. "dsp_white_noise", "wiki_1234"
    val displayName: String,               // e.g. "Heavy Rain on Window"
    val category: String,                  // e.g. "Rain", "Ocean", "Thunder", "Forest", "White Noise", etc.
    val source: String,                    // "generated" | "wikimedia" | "bundled"
    val previewUrl: String? = null,
    val localFilePath: String? = null,     // null until downloaded/generated
    val license: String = "",
    val attributionRequired: Boolean = false,
    val attributionText: String? = null,
    val thumbnailUrl: String? = null,
    val iconName: String = "water_drop",    // Material icon identifier for quick UI rendering
    val defaultVolume: Float = 0.8f,
    val isFavorite: Boolean = false
)

@Entity(tableName = "custom_mixes")
data class CustomMix(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val soundIdsCsv: String,     // Comma separated sound IDs
    val volumesCsv: String,      // Comma separated float volumes
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "synth_presets")
data class SynthPreset(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val noiseColor: String,      // "WHITE" | "PINK" | "BROWN"
    val highPassHz: Float,
    val lowPassHz: Float,
    val volume: Float,
    val createdAt: Long = System.currentTimeMillis(),
    val waveLfoEnabled: Boolean = false
)

@Entity(tableName = "usage_sessions")
data class UsageSession(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val soundId: String,
    val soundName: String,
    val category: String,
    val startedAtMillis: Long,
    val durationSeconds: Long,
    val completedWithTimer: Boolean = false
)

