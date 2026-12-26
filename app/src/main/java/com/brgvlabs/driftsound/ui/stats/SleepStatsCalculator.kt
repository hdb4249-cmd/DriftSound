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
            val clippedDaySessions = sessions.mapNotNull { clipSessionToWindow(it, startMs, endMs) }
            val totalSec = computeMergedIntervalSeconds(clippedDaySessions.map { it.intervalStartMs to it.intervalEndMs })
            val topSound = clippedDaySessions
                .groupBy { it.session.soundName }
                .maxByOrNull { (_, list) -> list.sumOf { it.intervalEndMs - it.intervalStartMs } }
                ?.key
            val date = Date(startMs)
            DayUsageSummary(
                dayStartMillis = startMs,
                shortLabel = shortFmt.format(date),
                fullDateLabel = fullFmt.format(date),
                totalSeconds = totalSec,
                sessionCount = clippedDaySessions.size,
                topSoundName = topSound
            )
        }

        val weekStart = dayStarts.firstOrNull() ?: 0L
        val clippedWeekSessions = sessions.mapNotNull { clipSessionToWindow(it, weekStart, Long.MAX_VALUE) }
        val totalSeconds = computeMergedIntervalSeconds(clippedWeekSessions.map { it.intervalStartMs to it.intervalEndMs })

        val mergedByCategory = clippedWeekSessions
            .groupBy { it.session.category.ifBlank { "Ambient" } }
            .map { (cat, list) ->
                cat to computeMergedIntervalSeconds(list.map { it.intervalStartMs to it.intervalEndMs })
            }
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
            totalSessions = clippedWeekSessions.size,
            timerCompletedCount = clippedWeekSessions.count { it.session.completedWithTimer },
            topCategory = categories.firstOrNull()?.category
        )
    }

    private data class ClippedSession(
        val session: UsageSession,
        val intervalStartMs: Long,
        val intervalEndMs: Long
    )

    private fun clipSessionToWindow(
        session: UsageSession,
        windowStartMs: Long,
        windowEndMs: Long
    ): ClippedSession? {
        val safeDurSec = session.durationSeconds.coerceIn(0L, Long.MAX_VALUE / 1000L)
        val durMs = safeDurSec * 1000L
        if (durMs <= 0L) return null
        val sessionStart = session.startedAtMillis
        val sessionEnd = if (Long.MAX_VALUE - sessionStart < durMs) Long.MAX_VALUE else sessionStart + durMs
        val clipStart = maxOf(sessionStart, windowStartMs)
        val clipEnd = minOf(sessionEnd, windowEndMs)
        return if (clipEnd > clipStart) ClippedSession(session, clipStart, clipEnd) else null
    }

    /**
     * Merges overlapping [startedAtMillis, startedAtMillis + durationSeconds * 1000] intervals
     * so layered multi-sound mixes report actual wall-clock rest time instead of double-counting.
     */
    fun computeMergedDurationSeconds(sessions: List<UsageSession>): Long {
        val intervals = sessions.mapNotNull { session ->
            val safeDurSec = session.durationSeconds.coerceIn(0L, Long.MAX_VALUE / 1000L)
            if (safeDurSec <= 0L) {
                null
            } else {
                val start = session.startedAtMillis
                val durMs = safeDurSec * 1000L
                val end = if (Long.MAX_VALUE - start < durMs) Long.MAX_VALUE else start + durMs
                start to end
            }
        }
        return computeMergedIntervalSeconds(intervals)
    }

    private fun computeMergedIntervalSeconds(rawIntervals: List<Pair<Long, Long>>): Long {
        val intervals = rawIntervals
            .filter { it.second > it.first }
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
