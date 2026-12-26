package com.proj.Musicality.personalization

import com.proj.Musicality.data.model.HomeItem
import kotlin.random.Random

/**
 * Chooses songs for one feed. It remembers what it has handed out, so a song appears in only
 * one section, and moves songs from the previous feed back so a refresh shows something new.
 */
class FeedSelection(
    private val profile: TasteProfile,
    private val previouslyShownIds: Set<String>,
    private val random: Random
) {
    private val usedIds = HashSet<String>()
    private val usedKeys = HashSet<String>()

    /** Songs new to the user, roughly in order of relevance, spread across artists. */
    fun discover(
        candidates: List<HomeItem.Song>,
        limit: Int,
        maxPerArtist: Int = MAX_PER_ARTIST
    ): List<HomeItem.Song> {
        val ranked = candidates
            .filterNot { profile.knows(it.videoId, it.title, it.artistName) }
            .filterNot { profile.rejects(it.videoId, it.title, it.artistName, it.artistId) }
            .mapIndexed { index, song ->
                val shownPenalty = if (song.videoId in previouslyShownIds) SHOWN_PENALTY else 0.0
                song to index + random.nextDouble() * SHUFFLE_SPREAD + shownPenalty
            }
            .sortedBy { it.second }
            .map { it.first }

        val perArtist = HashMap<String, Int>()
        val picked = ArrayList<HomeItem.Song>(limit)
        for (song in ranked) {
            if (picked.size >= limit) break
            val artist = song.artistId ?: song.artistName.lowercase()
            if ((perArtist[artist] ?: 0) >= maxPerArtist || !claim(song)) continue
            perArtist[artist] = (perArtist[artist] ?: 0) + 1
            picked += song
        }
        return picked
    }

    /** Keeps the songs no other section has used yet. */
    fun claimUnused(songs: List<HomeItem.Song>): List<HomeItem.Song> = songs.filter(::claim)

    private fun claim(song: HomeItem.Song): Boolean {
        val key = songKey(song.videoId, song.title, song.artistName)
        if (song.videoId.isBlank() || song.videoId in usedIds || key in usedKeys) return false
        usedIds += song.videoId
        usedKeys += key
        return true
    }

    private companion object {
        const val MAX_PER_ARTIST = 2
        const val SHUFFLE_SPREAD = 8.0
        // Larger than any candidate list: a repeat only fills in when nothing newer is left.
        const val SHOWN_PENALTY = 1_000.0
    }
}

/** Alternates two lists, then appends whatever is left of the longer one. */
fun <T> interleave(first: List<T>, second: List<T>): List<T> = buildList(first.size + second.size) {
    for (index in 0 until maxOf(first.size, second.size)) {
        first.getOrNull(index)?.let(::add)
        second.getOrNull(index)?.let(::add)
    }
}
