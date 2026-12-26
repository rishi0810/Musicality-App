package com.proj.Musicality.personalization

import com.proj.Musicality.data.local.ListeningEventDbRecord
import com.proj.Musicality.data.local.ListeningSignals
import com.proj.Musicality.data.local.SongPlayCountDbRecord
import com.proj.Musicality.data.model.MediaItem
import com.proj.Musicality.util.toCleanSongTitle
import java.util.Calendar
import kotlin.math.ln
import kotlin.math.pow
import kotlin.random.Random

/** Part of the day; people tend to want different music in each. */
enum class DayPart {
    NIGHT, MORNING, AFTERNOON, EVENING;

    companion object {
        fun of(timeMs: Long): DayPart {
            val hour = Calendar.getInstance().apply { timeInMillis = timeMs }.get(Calendar.HOUR_OF_DAY)
            return when (hour) {
                in 5..10 -> MORNING
                in 11..16 -> AFTERNOON
                in 17..21 -> EVENING
                else -> NIGHT
            }
        }
    }
}

data class ArtistRef(val id: String, val name: String)

/** What the user told us on purpose, most recent first. */
data class LibrarySignals(
    val likedSongs: List<MediaItem> = emptyList(),
    val playlistSongs: List<MediaItem> = emptyList(),
    val downloadedSongs: List<MediaItem> = emptyList(),
    val savedArtists: List<ArtistRef> = emptyList()
)

/** Same song regardless of upload: "Song (Official Video)" and "Song" share a key. */
fun songKey(videoId: String, title: String, artistName: String): String {
    val cleanTitle = title.takeIf { it.isNotBlank() }?.toCleanSongTitle().orEmpty().lettersAndDigits()
    val artist = artistName.substringBefore(',').substringBefore('&').lettersAndDigits()
    return if (cleanTitle.isEmpty() || artist.isEmpty()) "id:$videoId" else "$cleanTitle|$artist"
}

fun MediaItem.songKey(): String = songKey(videoId, title, artistName)

private fun String.lettersAndDigits(): String = lowercase().filter { it.isLetterOrDigit() }

data class RankedSong(
    val item: MediaItem,
    val score: Double,
    /** Never in the player, e.g. liked from a list, when null. */
    val lastPlayedAt: Long?,
    /** How much the song has meant over time, ignoring how long ago. */
    val lifetimeAffinity: Double
)

data class RankedArtist(val id: String, val name: String, val score: Double)

/**
 * The user's taste, worked out from plays, skips and library choices.
 *
 * A song's score adds recent plays (each fading with a two-week half-life, and worth more if
 * heard at this time of day), a slower-fading share of its all-time count, and a bonus for being
 * liked, added to a playlist or downloaded; early skips subtract from it.
 */
class TasteProfile private constructor(
    /** Songs the user enjoys, best first. */
    val songs: List<RankedSong>,
    /** Artists the user enjoys, best first. */
    val artists: List<RankedArtist>,
    private val knownIds: Set<String>,
    private val knownKeys: Set<String>,
    private val rejectedIds: Set<String>,
    private val rejectedKeys: Set<String>,
    private val rejectedArtistIds: Set<String>,
    private val now: Long
) {
    fun knows(videoId: String, title: String, artistName: String): Boolean =
        videoId in knownIds || songKey(videoId, title, artistName) in knownKeys

    fun rejects(videoId: String, title: String, artistName: String, artistId: String?): Boolean =
        videoId in rejectedIds ||
            songKey(videoId, title, artistName) in rejectedKeys ||
            (artistId != null && artistId in rejectedArtistIds)

    /** Songs that meant a lot but haven't been played for a while. */
    fun forgottenFavorites(limit: Int): List<MediaItem> = songs
        .filter { song ->
            song.lifetimeAffinity >= MIN_FAVORITE_AFFINITY &&
                song.lastPlayedAt != null && now - song.lastPlayedAt >= FORGOTTEN_AFTER_MS
        }
        .sortedByDescending { it.lifetimeAffinity }
        .take(limit)
        .map { it.item }

    /**
     * Picks up to [count] songs to base sections on. Better songs are likelier, but not certain,
     * so the feed changes between refreshes; artists only repeat when there's no other choice.
     */
    fun pickSeeds(count: Int, random: Random): List<MediaItem> {
        val shuffled = weightedShuffle(songs.take(SEED_POOL_SIZE), random) { it.score }.map { it.item }
        val onePerArtist = shuffled.distinctBy { it.artistName.lettersAndDigits() }
        return (onePerArtist + shuffled).distinctBy { it.videoId }.take(count)
    }

    /** A shuffled selection of songs the user already enjoys, favoring the best. */
    fun pickFamiliar(count: Int, random: Random): List<MediaItem> =
        weightedShuffle(songs.take(count * 2), random) { it.score }.take(count).map { it.item }

    companion object {
        private const val DAY_MS = 24.0 * 60.0 * 60.0 * 1000.0
        private const val PLAY_HALF_LIFE_DAYS = 14.0
        private const val COUNT_HALF_LIFE_DAYS = 90.0
        private const val SKIP_HALF_LIFE_DAYS = 30.0
        private const val SAME_DAY_PART_BOOST = 1.5
        private const val COUNT_WEIGHT = 0.5
        private const val LIKE_BONUS = 2.0
        private const val PLAYLIST_BONUS = 1.5
        private const val DOWNLOAD_BONUS = 1.0
        private const val SAVED_ARTIST_BONUS = 3.0
        private const val LIBRARY_HALF_RANK = 100.0
        private const val MAX_COUNTED_SKIPS = 5
        private const val ACTIVE_SKIP = 0.5
        private const val ARTIST_SKIP_LIMIT = 2.5
        private const val SEED_POOL_SIZE = 15
        private const val MIN_FAVORITE_AFFINITY = 0.65 // three plays, or any library choice
        private const val FORGOTTEN_AFTER_MS = 14L * 24L * 60L * 60L * 1000L

        fun build(
            listening: ListeningSignals,
            library: LibrarySignals,
            now: Long,
            dayPartOf: (Long) -> DayPart = DayPart::of
        ): TasteProfile {
            val drafts = LinkedHashMap<String, Draft>()
            fun draft(item: MediaItem): Draft {
                val draft = drafts.getOrPut(item.songKey()) { Draft(item) }
                draft.ids += item.videoId
                if (draft.item.artistId.isNullOrBlank() && !item.artistId.isNullOrBlank()) draft.item = item
                return draft
            }

            val currentPart = dayPartOf(now)
            listening.plays.forEach { play ->
                val draft = draft(play.toMediaItem())
                val boost = if (dayPartOf(play.playedAt) == currentPart) SAME_DAY_PART_BOOST else 1.0
                draft.recent += decay(now - play.playedAt, PLAY_HALF_LIFE_DAYS) * boost
                draft.markPlayed(play.playedAt)
            }
            listening.playCounts.forEach { count ->
                val draft = draft(count.toMediaItem())
                val weight = COUNT_WEIGHT * ln(1.0 + count.playCount)
                draft.recent += weight * decay(now - count.lastPlayedAt, COUNT_HALF_LIFE_DAYS)
                draft.lifetime += weight
                draft.markPlayed(count.lastPlayedAt)
            }
            fun addLibrary(items: List<MediaItem>, bonus: Double) {
                items.forEachIndexed { index, item ->
                    // Older additions say a little less about current taste.
                    draft(item).library += bonus / (1.0 + index / LIBRARY_HALF_RANK)
                }
            }
            addLibrary(library.likedSongs, LIKE_BONUS)
            addLibrary(library.playlistSongs.distinctBy { it.videoId }, PLAYLIST_BONUS)
            addLibrary(library.downloadedSongs, DOWNLOAD_BONUS)

            val rejectedIds = HashSet<String>()
            val rejectedKeys = HashSet<String>()
            val artistSkips = HashMap<String, Double>()
            listening.skips.forEach { skip ->
                val strength = minOf(skip.skipCount, MAX_COUNTED_SKIPS) *
                    decay(now - skip.lastSkippedAt, SKIP_HALF_LIFE_DAYS)
                val key = songKey(skip.videoId, skip.title, skip.artistName)
                val draft = drafts[key]
                draft?.let { it.skips += strength }
                if (strength >= ACTIVE_SKIP && (draft == null || draft.score <= 0.0)) {
                    rejectedIds += skip.videoId
                    rejectedKeys += key
                }
                skip.artistId?.let { artistSkips[it] = (artistSkips[it] ?: 0.0) + strength }
            }

            val songs = drafts.values
                .filter { it.score > 0.0 }
                .map { RankedSong(it.item, it.score, it.lastPlayedAt, it.lifetime + it.library) }
                .sortedByDescending { it.score }

            val artistNames = LinkedHashMap<String, String>()
            val artistScores = HashMap<String, Double>()
            songs.groupBy { it.item.artistId.orEmpty() }.forEach { (artistId, artistSongs) ->
                if (artistId.isBlank()) return@forEach
                artistNames[artistId] = artistSongs.first().item.artistName
                // Each further song counts for less, so one long playlist can't decide everything.
                artistScores[artistId] = artistSongs.withIndex().sumOf { (index, song) -> song.score / (index + 1) }
            }
            library.savedArtists.forEach { artist ->
                artistNames.putIfAbsent(artist.id, artist.name)
                artistScores[artist.id] = (artistScores[artist.id] ?: 0.0) + SAVED_ARTIST_BONUS
            }
            val rejectedArtistIds = artistSkips
                .filter { (id, strength) -> strength >= ARTIST_SKIP_LIMIT && strength > (artistScores[id] ?: 0.0) }
                .keys

            return TasteProfile(
                songs = songs,
                artists = artistNames
                    .filterKeys { it !in rejectedArtistIds }
                    .map { (id, name) -> RankedArtist(id, name, artistScores.getValue(id)) }
                    .sortedByDescending { it.score },
                knownIds = drafts.values.flatMapTo(HashSet()) { it.ids },
                knownKeys = drafts.keys.toSet(),
                rejectedIds = rejectedIds,
                rejectedKeys = rejectedKeys,
                rejectedArtistIds = rejectedArtistIds,
                now = now
            )
        }

        private fun decay(ageMs: Long, halfLifeDays: Double): Double =
            0.5.pow(ageMs.coerceAtLeast(0L) / DAY_MS / halfLifeDays)

        private fun <T> weightedShuffle(items: List<T>, random: Random, weight: (T) -> Double): List<T> =
            items
                .map { it to random.nextDouble().pow(1.0 / weight(it).coerceAtLeast(0.01)) }
                .sortedByDescending { it.second }
                .map { it.first }
    }

    private class Draft(var item: MediaItem) {
        val ids = HashSet<String>()
        var recent = 0.0
        var lifetime = 0.0
        var library = 0.0
        var skips = 0.0
        var lastPlayedAt: Long? = null
        val score: Double get() = recent + library - skips

        fun markPlayed(at: Long) {
            lastPlayedAt = maxOf(lastPlayedAt ?: at, at)
        }
    }
}

private fun ListeningEventDbRecord.toMediaItem() =
    historyItem(videoId, title, artistName, artistId, thumbnailUrl)

private fun SongPlayCountDbRecord.toMediaItem() =
    historyItem(videoId, title, artistName, artistId, thumbnailUrl)

private fun historyItem(
    videoId: String,
    title: String,
    artistName: String,
    artistId: String?,
    thumbnailUrl: String?
) = MediaItem(
    videoId = videoId,
    title = title,
    artistName = artistName,
    artistId = artistId,
    albumName = null,
    albumId = null,
    thumbnailUrl = thumbnailUrl,
    durationText = null,
    musicVideoType = "MUSIC_VIDEO_TYPE_ATV"
)
