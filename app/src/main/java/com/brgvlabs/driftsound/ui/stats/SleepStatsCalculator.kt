package com.brgvlabs.driftsound.ui.stats

import com.brgvlabs.driftsound.data.model.UsageSession
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DayUsageSummary(
    val dayStartMillis: Long,
    val shortLabel: String,
    val fullDateLabel: String,
    val totalSeconds: Long,
    val sessionCount: Int,
    val topSoundName: String?
) {
    val totalMinutesFloat: Float
        get() = totalSeconds / 60f
}

data class CategoryUsageSummary(
    val category: String,
    val totalSeconds: Long,
    val fraction: Float
)

data class WeeklySleepSummary(
    val days: List<DayUsageSummary>,
    val categories: List<CategoryUsageSummary>,
    val totalSeconds: Long,
    val totalSessions: Int,
    val timerCompletedCount: Int,
    val topCategory: String?
)

object SleepStatsCalculator {

    fun buildWeeklySummary(
        sessions: List<UsageSession>,
        referenceNowMillis: Long = System.currentTimeMillis()
    ): WeeklySleepSummary {
        val dayStarts = buildLast7DayStarts(referenceNowMillis)
        val shortFmt = SimpleDateFormat("EEE", Locale.getDefault())
        val fullFmt = SimpleDateFormat("EEE, MMM d", Locale.getDefault())

        val dayBuckets = dayStarts.mapIndexed { idx, startMs ->
            val endMs = if (idx < dayStarts.lastIndex) dayStarts[idx + 1] else Long.MAX_VALUE
            val daySessions = sessions.filter { it.startedAtMillis in startMs until endMs }
            val totalSec = computeMergedDurationSeconds(daySessions)
            val topSound = daySessions
                .groupBy { it.soundName }
                .maxByOrNull { (_, list) -> list.sumOf { it.durationSeconds } }
                ?.key
            val date = Date(startMs)
            DayUsageSummary(
                dayStartMillis = startMs,
                shortLabel = shortFmt.format(date),
                fullDateLabel = fullFmt.format(date),
                totalSeconds = totalSec,
                sessionCount = daySessions.size,
                topSoundName = topSound
            )
        }

        val weekStart = dayStarts.firstOrNull() ?: 0L
        val weekSessions = sessions.filter { it.startedAtMillis >= weekStart }
        val totalSeconds = computeMergedDurationSeconds(weekSessions)

        val mergedByCategory = weekSessions
            .groupBy { it.category.ifBlank { "Ambient" } }
            .map { (cat, list) -> cat to computeMergedDurationSeconds(list) }
            .filter { it.second > 0L }
        val totalMergedCategorySeconds = mergedByCategory.sumOf { it.second }

        val categories = if (totalMergedCategorySeconds > 0L) {
            mergedByCategory
                .map { (cat, catSeconds) ->
                    CategoryUsageSummary(
                        category = cat,
                        totalSeconds = catSeconds,
                        fraction = (catSeconds.toFloat() / totalMergedCategorySeconds.toFloat()).coerceIn(0f, 1f)
                    )
                }
                .sortedByDescending { it.totalSeconds }
        } else {
            emptyList()
        }

        return WeeklySleepSummary(
            days = dayBuckets,
            categories = categories,
            totalSeconds = totalSeconds,
            totalSessions = weekSessions.size,
            timerCompletedCount = weekSessions.count { it.completedWithTimer },
            topCategory = categories.firstOrNull()?.category
        )
    }

    /**
     * Merges overlapping [startedAtMillis, startedAtMillis + durationSeconds * 1000] intervals
     * so layered multi-sound mixes report actual wall-clock rest time instead of double-counting.
     */
    fun computeMergedDurationSeconds(sessions: List<UsageSession>): Long {
        val intervals = sessions
            .mapNotNull { session ->
                val dur = session.durationSeconds.coerceAtLeast(0L)
                if (dur <= 0L) null else session.startedAtMillis to (session.startedAtMillis + dur * 1000L)
            }
            .sortedBy { it.first }

        if (intervals.isEmpty()) return 0L

        var mergedMillis = 0L
        var curStart = intervals[0].first
        var curEnd = intervals[0].second

        for (i in 1 until intervals.size) {
            val (nextStart, nextEnd) = intervals[i]
            if (nextStart <= curEnd) {
                if (nextEnd > curEnd) curEnd = nextEnd
            } else {
                mergedMillis += (curEnd - curStart)
                curStart = nextStart
                curEnd = nextEnd
            }
        }
        mergedMillis += (curEnd - curStart)
        return mergedMillis / 1000L
    }

    fun formatDurationHuman(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return when {
            hours > 0L -> "${hours}h ${mins}m"
            mins > 0L -> "${mins}m"
            else -> "${secs}s"
        }
    }

    private fun buildLast7DayStarts(referenceNowMillis: Long): List<Long> {
        val cal = Calendar.getInstance().apply {
            timeInMillis = referenceNowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, -6)
        }
        return List(7) { idx ->
            val start = cal.timeInMillis
            if (idx < 6) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            start
        }
    }
}
