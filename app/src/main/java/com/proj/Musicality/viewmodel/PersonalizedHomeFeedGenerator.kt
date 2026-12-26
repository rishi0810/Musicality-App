package com.proj.Musicality.viewmodel

import android.util.Log
import com.proj.Musicality.api.RequestExecutor
import com.proj.Musicality.api.VisitorManager
import com.proj.Musicality.cache.AppCache
import com.proj.Musicality.data.local.LibraryRepository
import com.proj.Musicality.data.local.ListeningHistoryRepository
import com.proj.Musicality.data.local.ListeningSignals
import com.proj.Musicality.data.model.ArtistContent
import com.proj.Musicality.data.model.ArtistDetails
import com.proj.Musicality.data.model.ArtistSong
import com.proj.Musicality.data.model.HomeItem
import com.proj.Musicality.data.model.HomeSection
import com.proj.Musicality.data.model.MediaItem
import com.proj.Musicality.data.model.PlaybackQueue
import com.proj.Musicality.data.model.SectionLayout
import com.proj.Musicality.data.parser.ArtistParser
import com.proj.Musicality.data.parser.NextParser
import com.proj.Musicality.personalization.ArtistRef
import com.proj.Musicality.personalization.DayPart
import com.proj.Musicality.personalization.FeedSelection
import com.proj.Musicality.personalization.LibrarySignals
import com.proj.Musicality.personalization.RankedArtist
import com.proj.Musicality.personalization.TasteProfile
import com.proj.Musicality.personalization.interleave
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** Builds the personalized home sections from the user's [TasteProfile]. */
internal class PersonalizedHomeFeedGenerator(
    private val historyRepository: ListeningHistoryRepository,
    private val libraryRepository: LibraryRepository
) {
    private val requests = AtomicInteger()
    private val failedRequests = AtomicInteger()

    suspend fun loadSignals(): PersonalizationSignals {
        libraryRepository.refresh()
        val library = libraryRepository.snapshot.value
        return PersonalizationSignals(
            listening = historyRepository.getListeningSignals(),
            library = LibrarySignals(
                likedSongs = library.likedSongs,
                playlistSongs = libraryRepository.recentPlaylistSongs(MAX_PLAYLIST_SONGS),
                downloadedSongs = library.downloadedMedia,
                savedArtists = library.artists.map { ArtistRef(it.id, it.title) }
            ),
            now = System.currentTimeMillis()
        )
    }

    /** [previouslyShownIds] are moved back so a new feed doesn't repeat the last one. */
    suspend fun generateSections(
        signals: PersonalizationSignals,
        previouslyShownIds: Set<String>
    ): PersonalizedSectionsResult = coroutineScope {
        requests.set(0)
        failedRequests.set(0)
        val profile = TasteProfile.build(signals.listening, signals.library, signals.now)
        Log.d(TAG, "generateSections: songs=${profile.songs.size}, artists=${profile.artists.size}")
        if (profile.songs.isEmpty()) {
            return@coroutineScope PersonalizedSectionsResult(signals.snapshotKey, emptyList(), isComplete = true)
        }

        val random = Random(signals.now)
        val selection = FeedSelection(profile, previouslyShownIds, random)
        val hasLongHistory = profile.songs.size >= LONG_HISTORY_SONGS

        // Two songs feed Keep Listening and two others get their own section. With a short
        // history there may be no others, so the first is reused; its songs still won't repeat.
        val seeds = profile.pickSeeds(4, random)
        val keepListeningSeeds = seeds.take(2)
        val similarSeeds = seeds.drop(2).ifEmpty { seeds.take(1) }
        val likedSeeds = signals.library.likedSongs
            .filterNot { liked -> seeds.any { it.videoId == liked.videoId } }
            .takeIf { it.size >= MIN_LIKED_SONGS }
            ?.take(LIKED_SEED_POOL)
            ?.shuffled(random)
            ?.take(2)
            .orEmpty()
        val topArtist = profile.artists.firstOrNull()
        val relatedArtist = profile.artists.getOrNull(1) ?: topArtist

        val radios = (seeds + likedSeeds).map { it.videoId }.distinct()
            .associateWith { async { fetchRadioSongs(it) } }
        suspend fun radiosOf(songs: List<MediaItem>) = songs.map { radios.getValue(it.videoId).await() }

        val topArtistDetails = async { topArtist?.let { fetchArtistDetails(it.id) } }
        val relatedArtistDetails =
            if (relatedArtist == topArtist) topArtistDetails
            else async { relatedArtist?.let { fetchArtistDetails(it.id) } }
        val relatedArtistSongs = async {
            relatedArtistDetails.await()?.let { fetchSimilarArtistSongs(it, random) }.orEmpty()
        }
        val topArtistCards = async {
            // These two are cached once loaded, so the cards don't request them again.
            topArtistDetails.await()
            relatedArtistDetails.await()
            profile.artists.take(MAX_TOP_ARTISTS)
                .takeIf { it.size >= MIN_TOP_ARTISTS }
                ?.map { async { it.toCard() } }
                ?.awaitAll()
                .orEmpty()
        }

        val sections = mutableListOf<HomeSection>()
        fun add(title: String, items: List<HomeItem>, layout: SectionLayout, minItems: Int = MIN_SECTION_ITEMS) {
            if (items.size < minItems) {
                Log.d(TAG, "section skipped: \"$title\" items=${items.size}")
                return
            }
            sections += HomeSection(title = title, items = items, moreEndpoint = null, layoutHint = layout)
        }

        // Claimed first, so these songs aren't used up by Keep Listening.
        val forgotten = selection.claimUnused(
            profile.forgottenFavorites(MAX_SECTION_SONGS).map { it.toHomeSong() }
        )

        val familiar = selection.claimUnused(
            profile.pickFamiliar(if (hasLongHistory) 8 else 5, random).map { it.toHomeSong() }
        )
        val fresh = selection.discover(interleaveAll(radiosOf(keepListeningSeeds)), limit = 10)
        add(
            title = "Keep Listening",
            items = interleave(familiar, fresh),
            layout = if (hasLongHistory) SectionLayout.STACKED_SONGS else SectionLayout.SONG_FEATURED_MIX,
            minItems = 1
        )

        suspend fun addSimilar(seed: MediaItem, layout: SectionLayout) {
            val songs = selection.discover(radios.getValue(seed.videoId).await(), MAX_SECTION_SONGS)
            add("Similar to ${seed.title}", songs, layout)
        }
        addSimilar(similarSeeds.first(), SectionLayout.SONG_CAROUSEL)

        topArtistDetails.await()?.let { details ->
            val albums = details.albums.shuffled(random).take(MAX_SECTION_SONGS).map { it.toAlbumCard(details.name) }
            if (hasLongHistory && albums.isNotEmpty()) {
                add("More from ${details.name}", albums, SectionLayout.ALBUM_CAROUSEL, minItems = 1)
            } else {
                val songs = selection.discover(
                    details.topSongs.map { it.toHomeSong(details.name, topArtist?.id) },
                    limit = MAX_SECTION_SONGS,
                    maxPerArtist = MAX_SECTION_SONGS
                )
                add("More from ${details.name}", songs, SectionLayout.SONG_CAROUSEL)
            }
        }

        if (relatedArtist != null) {
            add(
                "Because You Like ${relatedArtist.name}",
                selection.discover(relatedArtistSongs.await(), limit = 12),
                SectionLayout.STACKED_SONGS
            )
        }

        similarSeeds.getOrNull(1)?.let { addSimilar(it, SectionLayout.SONG_FEATURED_MIX) }
        add(
            "Inspired by Your Likes",
            selection.discover(interleaveAll(radiosOf(likedSeeds)), MAX_SECTION_SONGS),
            SectionLayout.SONG_CAROUSEL
        )
        add("Your Top Artists", topArtistCards.await(), SectionLayout.DEFAULT)
        add("Rediscover", forgotten, SectionLayout.SONG_FEATURED_MIX, minItems = 1)

        Log.d(
            TAG,
            "generateSections: requests=${requests.get()}, failed=${failedRequests.get()}, " +
                "titles=${sections.joinToString { it.title }}"
        )
        PersonalizedSectionsResult(
            snapshotKey = signals.snapshotKey,
            sections = sections,
            isComplete = failedRequests.get() * 2 <= requests.get()
        )
    }

    private fun interleaveAll(radios: List<List<HomeItem.Song>>): List<HomeItem.Song> =
        interleave(radios.getOrNull(0).orEmpty(), radios.getOrNull(1).orEmpty())

    private suspend fun fetchSimilarArtistSongs(
        artist: ArtistDetails,
        random: Random
    ): List<HomeItem.Song> = coroutineScope {
        artist.similarArtists.shuffled(random).take(3)
            .map { related ->
                async {
                    fetchArtistDetails(related.browseId)?.topSongs.orEmpty()
                        .map { it.toHomeSong(related.name, related.browseId) }
                }
            }
            .awaitAll()
            .let { lists -> List(lists.maxOfOrNull { it.size } ?: 0) { i -> lists.mapNotNull { it.getOrNull(i) } } }
            .flatten()
    }

    private suspend fun RankedArtist.toCard(): HomeItem.Card {
        val details = fetchArtistDetails(id)
        return HomeItem.Card(
            id = id,
            videoId = null,
            title = details?.name ?: name,
            subtitle = null,
            thumbnailUrl = details?.thumbnails?.lastOrNull()?.url,
            pageType = "MUSIC_PAGE_TYPE_ARTIST",
            musicVideoType = null
        )
    }

    /** Songs related to [seedVideoId], best match first; empty when they can't be loaded. */
    private suspend fun fetchRadioSongs(seedVideoId: String): List<HomeItem.Song> =
        fetchCached("next:$seedVideoId") {
            executeNextWithRecovery(seedVideoId)
                .takeIf { it.isNotBlank() }
                ?.let(NextParser::extractUpNextQueue)
        }
            ?.let { queue: PlaybackQueue -> queue.items }
            .orEmpty()
            .filter { it.videoId.isNotBlank() && it.videoId != seedVideoId }
            .map { it.toHomeSong() }

    private suspend fun fetchArtistDetails(artistId: String): ArtistDetails? =
        fetchCached(artistId) {
            VisitorManager.executeBrowseRequestWithRecovery(artistId)
                .takeIf { it.isNotBlank() }
                ?.let(ArtistParser::extractArtistDetails)
        }

    private suspend inline fun <reified T : Any> fetchCached(
        cacheKey: String,
        crossinline fetch: suspend () -> T?
    ): T? {
        (AppCache.browse.get(cacheKey) as? T)?.let { return it }
        requests.incrementAndGet()
        val result = withTimeoutOrNull(SECTION_FETCH_TIMEOUT_MS) {
            try {
                fetch()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "fetch failed: $cacheKey", error)
                null
            }
        }
        if (result == null) failedRequests.incrementAndGet() else AppCache.browse.put(cacheKey, result)
        return result
    }

    private suspend fun executeNextWithRecovery(videoId: String): String {
        val initialId = VisitorManager.ensureBrowseVisitorId()
        if (initialId.isBlank()) return ""

        val first = runCatching { RequestExecutor.executeNextRequest(videoId, initialId) }
            .getOrDefault("")
        if (first.isNotBlank()) return first

        val refreshedId = VisitorManager.refreshBrowseVisitorId()
        if (refreshedId.isBlank() || refreshedId == initialId) return first
        return runCatching { RequestExecutor.executeNextRequest(videoId, refreshedId) }
            .getOrDefault(first)
    }

    private fun MediaItem.toHomeSong(): HomeItem.Song = HomeItem.Song(
        videoId = videoId,
        playlistId = null,
        title = title,
        artistName = artistName,
        artistId = artistId,
        albumName = albumName,
        albumId = albumId,
        plays = null,
        thumbnailUrl = thumbnailUrl,
        musicVideoType = musicVideoType ?: "MUSIC_VIDEO_TYPE_ATV"
    )

    private fun ArtistSong.toHomeSong(artistName: String, artistId: String?): HomeItem.Song = HomeItem.Song(
        videoId = videoId,
        playlistId = null,
        title = title,
        artistName = artistName,
        artistId = artistId,
        albumName = album,
        albumId = null,
        plays = plays,
        thumbnailUrl = image,
        musicVideoType = "MUSIC_VIDEO_TYPE_ATV"
    )

    private fun ArtistContent.toAlbumCard(artistName: String): HomeItem.Card = HomeItem.Card(
        id = browseId,
        videoId = null,
        title = title,
        subtitle = listOfNotNull(artistName.takeIf { it.isNotBlank() }, year).joinToString(" • ")
            .ifBlank { null },
        thumbnailUrl = image,
        pageType = "MUSIC_PAGE_TYPE_ALBUM",
        musicVideoType = null
    )

    companion object {
        private const val TAG = "PersonalizedHomeGen"
        private const val SECTION_FETCH_TIMEOUT_MS = 8_000L
        private const val MAX_PLAYLIST_SONGS = 300
        private const val LONG_HISTORY_SONGS = 10
        private const val MAX_SECTION_SONGS = 10
        private const val MIN_SECTION_ITEMS = 3
        private const val MIN_LIKED_SONGS = 3
        private const val LIKED_SEED_POOL = 30
        private const val MIN_TOP_ARTISTS = 3
        private const val MAX_TOP_ARTISTS = 6
    }
}

internal data class PersonalizationSignals(
    val listening: ListeningSignals,
    val library: LibrarySignals,
    val now: Long
) {
    /**
     * Changes when the feed is worth rebuilding: after every play for a new user, then every
     * few plays, skips or library additions, and when the part of the day changes.
     */
    val snapshotKey: String
        get() {
            // Ids only ever grow, so this keeps counting after old plays are pruned.
            val plays = listening.plays.maxOfOrNull { it.id } ?: 0L
            val playStep = if (plays <= NEW_USER_PLAYS) "$plays" else "x${plays / PLAYS_PER_REBUILD}"
            val librarySize = library.likedSongs.size + library.playlistSongs.size +
                library.downloadedSongs.size + library.savedArtists.size
            return listOf(
                "v2",
                DayPart.of(now),
                playStep,
                listening.skips.sumOf { it.skipCount } / SKIPS_PER_REBUILD,
                librarySize / LIBRARY_CHANGES_PER_REBUILD
            ).joinToString("|")
        }

    private companion object {
        const val NEW_USER_PLAYS = 10L
        const val PLAYS_PER_REBUILD = 5L
        const val SKIPS_PER_REBUILD = 5
        const val LIBRARY_CHANGES_PER_REBUILD = 3
    }
}

internal data class PersonalizedSectionsResult(
    val snapshotKey: String,
    val sections: List<HomeSection>,
    /** False when most requests failed, e.g. offline; such a feed shouldn't replace a good one. */
    val isComplete: Boolean
)
