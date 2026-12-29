package com.brgvlabs.driftsound.data.repository

import com.brgvlabs.driftsound.data.model.SoundEntity
import java.util.Locale

data class SleepSearchTag(
    val id: String,
    val label: String,
    val onlineQuery: String,
    val matchCategories: Set<String>,
    val matchKeywords: Set<String>
)

/**
 * Sleep-Safe audio quality filter and tag taxonomy.
 *
 * Ensures global online searches ONLY return genuinely soothing, long-form or continuous
 * audio suitable for relaxation and sleep — filtering out pop/rock/vocal songs, loud music,
 * podcasts/talk radio, and short jarring clips.
 */
object SleepAudioQualityFilter {

    val ALL_TAGS: List<SleepSearchTag> = listOf(
        SleepSearchTag(
            id = "natural",
            label = "Natural",
            onlineQuery = "natural rain forest ocean nature ambient",
            matchCategories = setOf("Rain", "Ocean", "Water", "Forest", "Thunder", "Campfire", "Night Crickets"),
            matchKeywords = setOf(
                "natural", "nature", "forest", "rain", "tent", "ocean", "waves", "wave",
                "birds", "wind", "water", "stream", "river", "brook", "crickets", "woods", "waterfall", "thunder"
            )
        ),
        SleepSearchTag(
            id = "instrumental",
            label = "Instrumental",
            onlineQuery = "slow soothing sleep instrumental piano guitar harp",
            matchCategories = setOf("Instrumental"),
            matchKeywords = setOf(
                "instrumental", "piano", "guitar", "harp", "cello", "flute",
                "violin", "strings", "acoustic", "bowl", "bowls", "nocturne",
                "classical", "solo", "lullaby", "adagio", "largo", "kalimba",
                "music box", "chimes", "chime", "pad"
            )
        ),
        SleepSearchTag(
            id = "piano",
            label = "Slow Piano",
            onlineQuery = "slow solo sleep piano nocturne lullaby",
            matchCategories = emptySet(),
            matchKeywords = setOf("piano", "nocturne", "lullaby", "keys", "felt", "satie", "debussy", "chopin", "music box")
        ),
        SleepSearchTag(
            id = "guitar_harp",
            label = "Guitar & Harp",
            onlineQuery = "slow acoustic guitar harp sleep instrumental",
            matchCategories = emptySet(),
            matchKeywords = setOf("guitar", "harp", "acoustic", "plucked", "strings", "lute", "kalimba")
        ),
        SleepSearchTag(
            id = "flute_bowls",
            label = "Flute & Bowls",
            onlineQuery = "bamboo flute tibetan singing bowls zen sleep",
            matchCategories = emptySet(),
            matchKeywords = setOf("flute", "bamboo", "bowl", "bowls", "tibetan", "singing", "zen", "meditation", "cello", "chimes")
        ),
        SleepSearchTag(
            id = "rain_storm",
            label = "Rain & Storm",
            onlineQuery = "gentle rain distant thunder sleep ambience",
            matchCategories = setOf("Rain", "Thunder"),
            matchKeywords = setOf("rain", "drizzle", "storm", "thunder", "downpour", "raindrop", "tent")
        ),
        SleepSearchTag(
            id = "ocean_water",
            label = "Ocean & Water",
            onlineQuery = "calm ocean waves flowing stream water sleep",
            matchCategories = setOf("Ocean", "Water"),
            matchKeywords = setOf("ocean", "wave", "waves", "sea", "surf", "water", "stream", "river", "brook")
        ),
        SleepSearchTag(
            id = "forest_woods",
            label = "Forest & Woods",
            onlineQuery = "peaceful night forest wind woods crickets nature",
            matchCategories = setOf("Forest", "Night Crickets"),
            matchKeywords = setOf("forest", "woods", "wind", "pine", "cricket", "crickets", "bird", "birds", "meadow")
        ),
        SleepSearchTag(
            id = "campfire",
            label = "Warm Fire",
            onlineQuery = "cozy campfire fireplace crackling hearth sleep",
            matchCategories = setOf("Campfire"),
            matchKeywords = setOf("campfire", "fire", "fireplace", "hearth", "crackle", "ember", "vinyl")
        ),
        SleepSearchTag(
            id = "deep_sleep",
            label = "Deep Sleep",
            onlineQuery = "deep sleep ambient drone delta calm meditation",
            matchCategories = setOf("White Noise", "Pink Noise", "Brown Noise", "Sleep Music", "Fan", "Train", "Ambient", "Binaural"),
            matchKeywords = setOf(
                "sleep", "ambient", "drone", "calm", "deep", "binaural", "noise",
                "meditation", "delta", "dream", "relax", "relaxation", "soothing", "tranquil",
                "purr", "cabin", "airplane", "vinyl", "pad"
            )
        ),
        SleepSearchTag(
            id = "live_radio",
            label = "Live 24/7",
            onlineQuery = "sleep ambient meditation instrumental radio",
            matchCategories = setOf("Live Radio"),
            matchKeywords = setOf("live", "radio", "stream", "24/7", "fm")
        )
    )

    private val BLOCKED_NON_SLEEP_TERMS: List<String> = listOf(
        "rock", "metal", "rap", "hip hop", "hip-hop", "hiphop", "trap", "edm",
        "dubstep", "techno", "hardstyle", "club", "party", "dance", "workout",
        "gym", "remix", "karaoke", "lyrics", "lyric", "vocal", "vocals", "feat.",
        "ft.", "pop", "punk", "grunge", "drill", "phonk", "podcast", "news",
        "talk", "speech", "interview", "comedy", "sports", "sermon", "audiobook",
        "lecture", "commercial", "siren", "alarm", "horn", "gunshot", "explosion",
        "ringtone", "jingle", "teaser", "trailer", "preview", "live concert",
        "crowd", "cheering", "applause", "dj ", "bass boosted", "hardcore",
        "heavy metal", "scream", "explicit", "official video", "music video", "top 40",
        "top40", "hits", "chart", "reggaeton", "salsa", "disco", "funk", "house music",
        "trance", "rave", "cover song", "sing along", "anthem", "military march"
    )

    private val POSITIVE_SOOTHING_TERMS: List<String> = listOf(
        "sleep", "soothing", "calm", "relax", "relaxation", "ambient", "meditation",
        "peaceful", "gentle", "soft", "slow", "lullaby", "nocturne", "adagio",
        "largo", "instrumental", "piano", "guitar", "acoustic", "harp", "flute",
        "cello", "violin", "strings", "singing bowl", "tibetan", "drone", "binaural",
        "spa", "zen", "yoga", "deep", "dream", "twilight", "midnight", "night",
        "rain", "ocean", "wave", "waves", "sea", "water", "stream", "river",
        "waterfall", "forest", "woods", "nature", "natural", "wind", "birds",
        "crickets", "campfire", "fireplace", "thunder", "storm", "white noise",
        "pink noise", "brown noise", "lofi", "lo-fi", "chill", "downtempo",
        "classical", "debussy", "satie", "chopin", "bach", "soundscape",
        "atmosphere", "harmonic", "tranquil", "serene", "healing", "solfeggio",
        "train", "fan", "hearth", "brook", "meadow", "starlight", "moonlight"
    )

    private val SLEEP_QUALIFIER_CHECK: List<String> = listOf(
        "sleep", "soothing", "calm", "relax", "ambient", "meditation", "lullaby",
        "nocturne", "instrumental", "rain", "ocean", "forest", "nature", "natural",
        "thunder", "campfire", "crickets", "piano", "harp", "flute", "cello",
        "bowl", "zen", "noise", "drone", "binaural", "spa", "slow", "soft"
    )

    /**
     * Checks whether a candidate remote track or live stream is genuinely soothing
     * and long enough for sleep playback.
     */
    fun isSoothingForSleep(
        title: String,
        tagsOrMeta: String = "",
        durationSeconds: Double? = null,
        minDurationSeconds: Double = 90.0,
        isLiveStream: Boolean = false
    ): Boolean {
        if (title.isBlank()) return false

        // Reject short clips that irritate when looped
        if (!isLiveStream && durationSeconds != null && durationSeconds > 0.0 && durationSeconds < minDurationSeconds) {
            return false
        }

        val combined = " ${title.lowercase(Locale.US)} ${tagsOrMeta.lowercase(Locale.US)} "

        // Hard block upbeat, vocal pop/rock/rap, talk, news, SFX, and short previews
        for (blocked in BLOCKED_NON_SLEEP_TERMS) {
            if (containsWordOrPhrase(combined, blocked)) {
                return false
            }
        }

        // Must carry at least one genuine soothing/sleep/nature/instrumental signal
        return POSITIVE_SOOTHING_TERMS.any { term -> containsWordOrPhrase(combined, term) }
    }

    /**
     * Enriches user search queries with soothing/sleep/instrumental context so upstream
     * catalogs return calm sleep-appropriate recordings instead of pop songs.
     */
    fun enrichSleepSearchQuery(rawQuery: String): String {
        val cleaned = rawQuery.trim()
        if (cleaned.isEmpty()) return "soothing sleep ambient instrumental"
        val lower = cleaned.lowercase(Locale.US)
        val hasSleepSignal = SLEEP_QUALIFIER_CHECK.any { term -> lower.contains(term) }
        return if (hasSleepSignal) {
            if (lower.contains("sleep") || lower.contains("calm") || lower.contains("soothing") || lower.contains("ambient")) {
                cleaned
            } else {
                "$cleaned soothing sleep"
            }
        } else {
            "$cleaned soothing sleep ambient instrumental"
        }
    }

    /**
     * Ranks soothing tracks so the calmest, longest full-length recordings and 24/7 sleep
     * streams rise to the top of search results.
     */
    fun soothingRelevanceScore(
        title: String,
        category: String,
        attribution: String?,
        durationSeconds: Double?,
        isLiveStream: Boolean
    ): Int {
        val text = "${title.lowercase(Locale.US)} ${category.lowercase(Locale.US)} ${attribution.orEmpty().lowercase(Locale.US)}"
        var score = 0

        if (isLiveStream) {
            score += 45
        } else if (durationSeconds != null) {
            score += when {
                durationSeconds >= 600.0 -> 55 // 10m+ long-form sleep track
                durationSeconds >= 240.0 -> 45 // 4m–10m full track
                durationSeconds >= 120.0 -> 30 // 2m–4m track
                durationSeconds >= 90.0 -> 18
                else -> 0
            }
        } else {
            score += 12
        }

        if (category.equals("Instrumental", ignoreCase = true)) score += 18
        if (text.contains("sleep") || text.contains("lullaby") || text.contains("nocturne")) score += 16
        if (text.contains("soothing") || text.contains("calm") || text.contains("peaceful") || text.contains("slow")) score += 12
        if (text.contains("piano") || text.contains("harp") || text.contains("guitar") || text.contains("flute") || text.contains("cello") || text.contains("bowl")) score += 12
        if (text.contains("rain") || text.contains("ocean") || text.contains("forest") || text.contains("nature") || text.contains("natural")) score += 10
        if (text.contains("ambient") || text.contains("meditation") || text.contains("zen")) score += 8

        return score
    }

    /**
     * Returns true if [sound] matches any of the active [selectedTagIds] (OR semantics across
     * selected tags for natural browsing, e.g. selecting "Natural" shows Rain, Forest, Ocean, etc.).
     */
    fun matchesAnyTag(sound: SoundEntity, selectedTagIds: Set<String>): Boolean {
        if (selectedTagIds.isEmpty()) return true
        val activeTags = ALL_TAGS.filter { it.id in selectedTagIds }
        if (activeTags.isEmpty()) return true

        val searchableText = buildString {
            append(' ')
            append(sound.displayName.lowercase(Locale.US))
            append(' ')
            append(sound.category.lowercase(Locale.US))
            append(' ')
            append(sound.source.lowercase(Locale.US))
            append(' ')
            append(sound.attributionText.orEmpty().lowercase(Locale.US))
            append(' ')
        }

        return activeTags.any { tag ->
            (tag.id == "live_radio" && sound.source.equals("radiobrowser", ignoreCase = true)) ||
                tag.matchCategories.any { it.equals(sound.category, ignoreCase = true) } ||
                tag.matchKeywords.any { kw -> containsWordOrPhrase(searchableText, kw) }
        }
    }

    /**
     * Builds a combined sleep-safe online query for the active tag selection.
     */
    fun buildOnlineQueryForTags(selectedTagIds: Set<String>): String {
        val selected = ALL_TAGS.filter { it.id in selectedTagIds }
        if (selected.isEmpty()) return "soothing sleep instrumental nature"
        if (selected.size == 1) return selected.first().onlineQuery
        return selected.take(2).joinToString(" ") { it.label.lowercase(Locale.US) } + " soothing sleep"
    }

    /**
     * Parses Internet Archive `length` field which can be `"312.4"`, `"05:12"`, or `"1:04:20"`.
     */
    fun parseArchiveLengthSeconds(lengthStr: String?): Double? {
        val trimmed = lengthStr?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (!trimmed.contains(":")) {
            return trimmed.toDoubleOrNull()?.takeIf { it > 0.0 }
        }
        val parts = trimmed.split(":").mapNotNull { it.toDoubleOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60.0 + parts[1]
            3 -> parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]
            else -> null
        }?.takeIf { it > 0.0 }
    }

    /**
     * Formats duration in seconds into a clean badge string like `"5m 14s"` or `"1h 02m"`.
     */
    fun formatDurationBadge(durationSeconds: Double?): String {
        val total = durationSeconds?.toLong() ?: return "Long Form"
        if (total <= 0L) return "Long Form"
        val hours = total / 3600L
        val minutes = (total % 3600L) / 60L
        val seconds = total % 60L
        return when {
            hours > 0L -> String.format(Locale.US, "%dh %02dm", hours, minutes)
            minutes > 0L -> String.format(Locale.US, "%dm %02ds", minutes, seconds)
            else -> "${seconds}s"
        }
    }

    private fun containsWordOrPhrase(paddedLowerText: String, term: String): Boolean {
        val needle = term.lowercase(Locale.US).trim()
        if (needle.isEmpty()) return false
        var idx = paddedLowerText.indexOf(needle)
        while (idx >= 0) {
            val beforeOk = idx == 0 || !paddedLowerText[idx - 1].isLetterOrDigit()
            val endIdx = idx + needle.length
            val afterOk = endIdx >= paddedLowerText.length || !paddedLowerText[endIdx].isLetterOrDigit()
            if (beforeOk && afterOk) return true
            idx = paddedLowerText.indexOf(needle, idx + 1)
        }
        return false
    }
}
