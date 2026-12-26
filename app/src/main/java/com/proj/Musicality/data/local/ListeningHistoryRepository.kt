package com.proj.Musicality.data.local

import android.content.Context
import com.proj.Musicality.data.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ListeningHistoryRepository private constructor(
    context: Context
) {
    private val db = SQLiteDatabaseHelper(context.applicationContext)
    private val writeMutex = Mutex()

    suspend fun recordPlayback(item: MediaItem) = withContext(Dispatchers.IO) {
        if (item.videoId.isBlank()) return@withContext
        val safeArtistId = item.artistId?.trim()?.takeIf { it.isNotBlank() } ?: return@withContext
        val safeArtistName = item.artistName
            .substringBefore(',')
            .trim()
            .ifBlank { UNKNOWN_ARTIST_NAME }
        val now = System.currentTimeMillis()
        writeMutex.withLock {
            db.insertListeningEvent(
                ListeningEventDbRecord(
                    id = 0L,
                    videoId = item.videoId,
                    title = item.title,
                    artistName = safeArtistName,
                    artistId = safeArtistId,
                    thumbnailUrl = item.thumbnailUrl,
                    playedAt = now
                )
            )
            db.incrementSongPlayCount(
                videoId = item.videoId,
                title = item.title,
                artistName = safeArtistName,
                artistId = safeArtistId,
                thumbnailUrl = item.thumbnailUrl,
                playedAt = now
            )
            db.pruneListeningHistory(MAX_HISTORY_ROWS)
            db.pruneSongPlayCounts(MAX_SONG_PLAY_COUNTS)
            // Listening properly forgives earlier skips.
            db.deleteSongSkip(item.videoId)
        }
    }

    /** Records that the user moved on from [item] shortly after it started. */
    suspend fun recordSkip(item: MediaItem) = withContext(Dispatchers.IO) {
        if (item.videoId.isBlank()) return@withContext
        writeMutex.withLock {
            db.incrementSongSkip(
                videoId = item.videoId,
                title = item.title,
                artistName = item.artistName.substringBefore(',').trim(),
                artistId = item.artistId?.trim()?.takeIf { it.isNotBlank() },
                skippedAt = System.currentTimeMillis()
            )
            db.pruneSongSkips(MAX_SKIPPED_SONGS)
        }
    }

    /** Everything personalization needs to know about past listening. */
    suspend fun getListeningSignals(): ListeningSignals = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            db.purgeRowsMissingArtistId()
            db.normalizeMissingArtistNames(UNKNOWN_ARTIST_NAME)
            ListeningSignals(
                plays = db.getRecentlyPlayed(MAX_HISTORY_ROWS),
                playCounts = db.getTopPlayedSongs(MAX_SONG_PLAY_COUNTS),
                skips = db.getRecentSongSkips(MAX_SKIPPED_SONGS)
            )
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            db.clearListeningHistory()
        }
    }

    suspend fun getSnapshot(): ListeningHistorySnapshot = withContext(Dispatchers.IO) {
        // Serialize snapshot reads with writes so callers don't see partial history.
        writeMutex.withLock {
            db.purgeRowsMissingArtistId()
            db.normalizeMissingArtistNames(UNKNOWN_ARTIST_NAME)
            ListeningHistorySnapshot(
                recentlyPlayed = db.getRecentlyPlayed(MAX_RECENT_QUERY),
                topSongs = db.getTopPlayedSongs(MAX_TOP_SONGS_QUERY)
            )
        }
    }

    companion object {
        private const val MAX_HISTORY_ROWS = 1_000
        private const val MAX_SONG_PLAY_COUNTS = 2_000
        private const val MAX_SKIPPED_SONGS = 300
        private const val MAX_RECENT_QUERY = 50
        private const val MAX_TOP_SONGS_QUERY = 50
        private const val UNKNOWN_ARTIST_NAME = "Unknown Artist"

        @Volatile
        private var INSTANCE: ListeningHistoryRepository? = null

        fun getInstance(context: Context): ListeningHistoryRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ListeningHistoryRepository(context).also { INSTANCE = it }
            }
        }
    }
}

data class ListeningHistorySnapshot(
    val recentlyPlayed: List<ListeningEventDbRecord>,
    val topSongs: List<SongPlayCountDbRecord>
)

data class ListeningSignals(
    /** Counted plays, newest first. */
    val plays: List<ListeningEventDbRecord>,
    val playCounts: List<SongPlayCountDbRecord>,
    val skips: List<SongSkipDbRecord>
)
