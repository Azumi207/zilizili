package com.replayradio.android.domain

import com.replayradio.android.data.model.ReplayProgram
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 24 小时直播回放电台循环时钟引擎（与原仓库 assets/app.js 完全一致的确定性算法）：
 *
 *   position = ((now - EPOCH_SEC) + driftSec) mod cycleLength
 *
 * 其中 EPOCH_SEC 固定为 2026-09-25T00:00:00+08:00 (1790265600L)，
 * 保证任何时间打开频道都会精准对齐到「现在该播第几场的第几秒」。
 */
object RadioClock {

    const val EPOCH_SEC: Long = 1790265600L // 2026-09-25 00:00:00 UTC+8

    data class CurrentSlot(
        val index: Int,
        val program: ReplayProgram,
        val offsetSec: Long,
        val remainingSec: Long,
        val cyclePosSec: Long,
        val totalCycleSec: Long
    )

    data class ScheduleEntry(
        val programIndex: Int,
        val program: ReplayProgram,
        val startEpochSec: Long,
        val endEpochSec: Long,
        val isNowPlaying: Boolean
    )

    fun totalCycleDuration(programs: List<ReplayProgram>): Long {
        return programs.sumOf { it.durationSec.coerceAtLeast(1L) }
    }

    fun currentSlot(
        programs: List<ReplayProgram>,
        driftSec: Long = 0L,
        nowSec: Long = System.currentTimeMillis() / 1000L
    ): CurrentSlot? {
        if (programs.isEmpty()) return null
        val total = totalCycleDuration(programs)
        if (total <= 0L) return null

        val rawPos = (nowSec - EPOCH_SEC) + driftSec
        val cyclePos = ((rawPos % total) + total) % total

        var acc = 0L
        for (i in programs.indices) {
            val dur = programs[i].durationSec.coerceAtLeast(1L)
            if (cyclePos < acc + dur) {
                val offset = cyclePos - acc
                return CurrentSlot(
                    index = i,
                    program = programs[i],
                    offsetSec = offset,
                    remainingSec = (dur - offset).coerceAtLeast(0L),
                    cyclePosSec = cyclePos,
                    totalCycleSec = total
                )
            }
            acc += dur
        }
        val last = programs.last()
        return CurrentSlot(
            index = programs.lastIndex,
            program = last,
            offsetSec = 0L,
            remainingSec = last.durationSec,
            cyclePosSec = 0L,
            totalCycleSec = total
        )
    }

    /**
     * 计算跳转到指定节目及偏移秒数所需的 driftSec，使频道时钟精确落在该位置。
     */
    fun driftForJump(
        programs: List<ReplayProgram>,
        targetIndex: Int,
        targetOffsetSec: Long = 0L,
        nowSec: Long = System.currentTimeMillis() / 1000L
    ): Long {
        if (programs.isEmpty() || targetIndex !in programs.indices) return 0L
        val total = totalCycleDuration(programs)
        if (total <= 0L) return 0L

        var startPos = 0L
        for (i in 0 until targetIndex) {
            startPos += programs[i].durationSec.coerceAtLeast(1L)
        }
        val targetPos = (startPos + targetOffsetSec.coerceAtLeast(0L)) % total
        val basePos = (((nowSec - EPOCH_SEC) % total) + total) % total
        return ((targetPos - basePos) % total + total) % total
    }

    /**
     * 构建未来 horizonHours 小时（或整个循环，当 horizonHours <= 0）的节目单。
     */
    fun buildSchedule(
        programs: List<ReplayProgram>,
        driftSec: Long = 0L,
        horizonHours: Int = 24,
        nowSec: Long = System.currentTimeMillis() / 1000L
    ): List<ScheduleEntry> {
        if (programs.isEmpty()) return emptyList()
        val slot = currentSlot(programs, driftSec, nowSec) ?: return emptyList()
        val maxSpanSec = if (horizonHours <= 0) {
            slot.totalCycleSec
        } else {
            horizonHours * 3600L
        }

        val entries = mutableListOf<ScheduleEntry>()
        var cursorIdx = slot.index
        var cursorStart = nowSec - slot.offsetSec
        val endLimit = nowSec + maxSpanSec
        var guard = 0

        while (cursorStart < endLimit && guard < 300) {
            val prog = programs[cursorIdx]
            val dur = prog.durationSec.coerceAtLeast(1L)
            val entryEnd = cursorStart + dur
            entries.add(
                ScheduleEntry(
                    programIndex = cursorIdx,
                    program = prog,
                    startEpochSec = cursorStart,
                    endEpochSec = entryEnd,
                    isNowPlaying = guard == 0
                )
            )
            cursorStart = entryEnd
            cursorIdx = (cursorIdx + 1) % programs.size
            guard++
            if (horizonHours <= 0 && guard >= programs.size) break
        }
        return entries
    }

    fun formatDuration(seconds: Long): String {
        val s = seconds.coerceAtLeast(0L)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, sec)
        else String.format("%02d:%02d", m, sec)
    }

    private val timeFmt = DateTimeFormatter.ofPattern("MM-dd HH:mm")

    fun formatEpochTime(epochSec: Long): String {
        return Instant.ofEpochSecond(epochSec)
            .atZone(ZoneId.systemDefault())
            .format(timeFmt)
    }
}
