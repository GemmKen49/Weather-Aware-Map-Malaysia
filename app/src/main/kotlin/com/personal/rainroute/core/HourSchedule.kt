package com.personal.rainroute.core

/** When the background weather refresh runs: sharp on the hour, and a few minutes after the phone starts. */
object HourSchedule {
    const val HOUR_MS = 3_600_000L
    const val BOOT_DELAY_MS = 3 * 60_000L

    /** The next whole hour strictly after [nowMs] (0:00, 1:00, 2:00 ...). Time zones here are whole hours from UTC, so UTC hours line up. */
    fun nextHour(nowMs: Long): Long = (Math.floorDiv(nowMs, HOUR_MS) + 1) * HOUR_MS

    /** After a restart the hours missed while off are not caught up: one refresh shortly after boot, then back to the hour. */
    fun afterBoot(nowMs: Long): Long = nowMs + BOOT_DELAY_MS
}
