package com.proj.Musicality.cache

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.proj.Musicality.data.model.PlaybackQueue
import java.io.File
import kotlinx.serialization.json.Json

/** The queue, raw saved position and duration to bring back when the app is opened again. */
data class LastPlayback(
    val queue: PlaybackQueue,
    val positionMs: Long,
    val durationMs: Long
)

/**
 * Remembers what was playing so the collapsed player can return on the next app open.
 *
 * The queue is written by the ViewModel, which owns it. The position is written by the
 * playback service, which keeps running after the app is swiped away. The position is
 * keyed by song, so it is ignored if it belongs to a different song than the queue's.
 */
object LastPlaybackStore {

    private const val TAG = "LastPlaybackStore"
    private const val QUEUE_FILE = "last_playback_queue.json"
    private const val PREFS = "last_playback"
    private const val KEY_VIDEO_ID = "video_id"
    private const val KEY_POSITION_MS = "position_ms"
    private const val KEY_DURATION_MS = "duration_ms"

    // A song left this close to its end starts over instead of ending immediately.
    private const val FINISHED_WINDOW_MS = 5_000L

    // With crossfade on, resume at least this long before the fade into the next song.
    private const val CROSSFADE_RESUME_MARGIN_MS = 10_000L

    private val json = Json { ignoreUnknownKeys = true }

    /** Blocking file write: call off the main thread. */
    fun saveQueue(context: Context, queue: PlaybackQueue) {
        val file = AtomicFile(File(context.filesDir, QUEUE_FILE))
        runCatching {
            val bytes = json.encodeToString(PlaybackQueue.serializer(), queue).toByteArray()
            val stream = file.startWrite()
            try {
                stream.write(bytes)
                file.finishWrite(stream)
            } catch (error: Throwable) {
                file.failWrite(stream)
                throw error
            }
        }.onFailure { Log.w(TAG, "saveQueue failed", it) }
    }

    fun savePosition(context: Context, videoId: String, positionMs: Long, durationMs: Long) {
        prefs(context).edit()
            .putString(KEY_VIDEO_ID, videoId)
            .putLong(KEY_POSITION_MS, positionMs.coerceAtLeast(0L))
            .putLong(KEY_DURATION_MS, durationMs.coerceAtLeast(0L))
            .apply()
    }

    fun positionFor(context: Context, videoId: String): Long {
        val prefs = prefs(context)
        if (prefs.getString(KEY_VIDEO_ID, null) != videoId) return 0L
        return resumePosition(prefs.getLong(KEY_POSITION_MS, 0L), prefs.getLong(KEY_DURATION_MS, 0L))
    }

    /** Blocking file read: call off the main thread. */
    fun load(context: Context): LastPlayback? {
        val file = File(context.filesDir, QUEUE_FILE)
        if (!file.exists()) return null
        val queue = runCatching {
            json.decodeFromString(PlaybackQueue.serializer(), AtomicFile(file).readFully().decodeToString())
        }.onFailure { Log.w(TAG, "load failed", it) }.getOrNull() ?: return null
        val videoId = queue.items.getOrNull(queue.currentIndex)?.videoId ?: return null
        val prefs = prefs(context)
        val isSameSong = prefs.getString(KEY_VIDEO_ID, null) == videoId
        return LastPlayback(
            queue = queue,
            positionMs = if (isSameSong) prefs.getLong(KEY_POSITION_MS, 0L) else 0L,
            durationMs = if (isSameSong) prefs.getLong(KEY_DURATION_MS, 0L) else 0L
        )
    }

    /**
     * Where to resume a song saved at [positionMs].
     *
     * [crossfadeLeadMs] is how long before the end the crossfade starts, or null if this
     * song won't crossfade. Resuming inside or just before it would jump almost straight to
     * the next song, so the position is moved back to leave some of this one to hear.
     */
    fun resumePosition(positionMs: Long, durationMs: Long, crossfadeLeadMs: Long? = null): Long {
        val latestMs = when {
            durationMs <= 0L -> Long.MAX_VALUE
            crossfadeLeadMs != null -> durationMs - crossfadeLeadMs - CROSSFADE_RESUME_MARGIN_MS
            positionMs >= durationMs - FINISHED_WINDOW_MS -> 0L
            else -> Long.MAX_VALUE
        }
        return minOf(positionMs, latestMs).coerceAtLeast(0L)
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
