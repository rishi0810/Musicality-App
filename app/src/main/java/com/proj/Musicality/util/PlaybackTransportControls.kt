package com.proj.Musicality.util

private const val TRACK_START_WINDOW_MS = 1_000L

fun shouldRestartCurrentTrack(positionMs: Long): Boolean = positionMs > TRACK_START_WINDOW_MS

private const val COUNTED_PLAY_MS = 30_000L

/** How long a song must be heard to count as a play: 30 seconds, or half of a short song. */
fun countedPlayThresholdMs(durationMs: Long): Long =
    if (durationMs <= 0L) COUNTED_PLAY_MS else minOf(COUNTED_PLAY_MS, durationMs / 2)
