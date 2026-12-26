package com.proj.Musicality

import com.proj.Musicality.data.local.ListeningEventDbRecord
import com.proj.Musicality.data.local.ListeningSignals
import com.proj.Musicality.data.local.SongPlayCountDbRecord
import com.proj.Musicality.data.local.SongSkipDbRecord
import com.proj.Musicality.data.model.HomeItem
import com.proj.Musicality.data.model.MediaItem
import com.proj.Musicality.personalization.DayPart
import com.proj.Musicality.personalization.FeedSelection
import com.proj.Musicality.personalization.LibrarySignals
import com.proj.Musicality.personalization.TasteProfile
import com.proj.Musicality.personalization.interleave
import com.proj.Musicality.personalization.songKey
import com.proj.Musicality.util.countedPlayThresholdMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TasteProfileTest {

    private val day = 24L * 60L * 60L * 1000L
    private val now = 1_000L * day

    @Test
    fun recentFavoriteOutranksOldHeavyRotation() {
        val profile = profile(
            plays = List(4) { play("new", daysAgo = 1) },
            counts = listOf(count("old", 40, daysAgo = 200), count("new", 4, daysAgo = 1))
        )
        assertEquals("new", profile.songs.first().item.videoId)
    }

    @Test
    fun likedSongOutranksASinglePlay() {
        val profile = profile(
            plays = listOf(play("heard", daysAgo = 1)),
            library = LibrarySignals(likedSongs = listOf(song("liked")))
        )
        assertEquals("liked", profile.songs.first().item.videoId)
    }

    @Test
    fun songsHeardAtThisTimeOfDayRankHigher() {
        val evening = now + 1
        val profile = TasteProfile.build(
            listening = ListeningSignals(listOf(play("morning", 1), play("evening", 1).copy(playedAt = evening - day)), emptyList(), emptyList()),
            library = LibrarySignals(),
            now = evening,
            dayPartOf = { if (it % day == 1L) DayPart.EVENING else DayPart.MORNING }
        )
        assertEquals("evening", profile.songs.first().item.videoId)
    }

    @Test
    fun skippedSongIsRejectedUntilTheSkipFades() {
        val recent = profile(skips = listOf(skip("a", 1, daysAgo = 1)))
        val old = profile(skips = listOf(skip("a", 1, daysAgo = 90)))
        assertTrue(recent.rejects("a", "Song a", "Artist a", "artist-a"))
        assertFalse(old.rejects("a", "Song a", "Artist a", "artist-a"))
    }

    @Test
    fun oneSkipDoesNotUndoALikedSong() {
        val profile = profile(
            skips = listOf(skip("a", 1, daysAgo = 1)),
            library = LibrarySignals(likedSongs = listOf(song("a")))
        )
        assertFalse(profile.rejects("a", "Song a", "Artist a", "artist-a"))
        assertEquals(listOf("a"), profile.songs.map { it.item.videoId })
    }

    @Test
    fun artistSkippedAgainAndAgainIsRejected() {
        val profile = profile(skips = listOf("a", "b", "c").map { skip(it, 1, daysAgo = 1, artist = "x") })
        assertTrue(profile.rejects("new", "Another", "Artist x", "artist-x"))
    }

    @Test
    fun rediscoverReturnsOldFavoritesOnly() {
        val profile = profile(
            counts = listOf(
                count("loved-long-ago", 12, daysAgo = 40),
                count("heard-once-long-ago", 1, daysAgo = 40),
                count("loved-now", 12, daysAgo = 1)
            )
        )
        assertEquals(listOf("loved-long-ago"), profile.forgottenFavorites(10).map { it.videoId })
    }

    @Test
    fun differentUploadsOfASongAreTheSameSong() {
        assertEquals(songKey("1", "Bailando (Official Video)", "Enrique"), songKey("2", "Bailando", "Enrique"))
        assertTrue(profile(plays = listOf(play("a", 1))).knows("other-id", "Song a (Official Audio)", "Artist a"))
    }

    @Test
    fun discoveriesAreNewUniqueAndSpreadAcrossArtists() {
        val profile = profile(plays = listOf(play("known", 1)))
        val selection = FeedSelection(profile, emptySet(), Random(1))
        val candidates = listOf(homeSong("known")) +
            List(6) { homeSong("same$it", artist = "same") } +
            List(6) { homeSong("other$it") }

        val first = selection.discover(candidates, limit = 20)
        assertEquals(8, first.size)
        assertEquals(2, first.count { it.artistId == "artist-same" })
        assertFalse(first.any { it.videoId == "known" })

        val second = selection.discover(candidates, limit = 20)
        assertTrue(second.none { it in first })
    }

    @Test
    fun previousFeedIsShownOnlyWhenNothingNewerIsLeft() {
        val candidates = List(40) { homeSong("s$it") }
        val shown = candidates.take(10).map { it.videoId }.toSet()
        val picked = FeedSelection(profile(), shown, Random(1)).discover(candidates, limit = 10)
        assertTrue(picked.none { it.videoId in shown })
    }

    @Test
    fun interleaveKeepsEverything() {
        assertEquals(listOf(1, 9, 2, 3), interleave(listOf(1, 2, 3), listOf(9)))
    }

    @Test
    fun playCountsAfterHalfAMinuteOrHalfAShortSong() {
        assertEquals(30_000L, countedPlayThresholdMs(200_000L))
        assertEquals(20_000L, countedPlayThresholdMs(40_000L))
        assertEquals(30_000L, countedPlayThresholdMs(0L))
    }

    private fun profile(
        plays: List<ListeningEventDbRecord> = emptyList(),
        counts: List<SongPlayCountDbRecord> = emptyList(),
        skips: List<SongSkipDbRecord> = emptyList(),
        library: LibrarySignals = LibrarySignals()
    ) = TasteProfile.build(ListeningSignals(plays, counts, skips), library, now) { DayPart.MORNING }

    private fun play(id: String, daysAgo: Int) =
        ListeningEventDbRecord(0, id, "Song $id", "Artist $id", "artist-$id", null, now - daysAgo * day)

    private fun count(id: String, plays: Int, daysAgo: Int) =
        SongPlayCountDbRecord(id, "Song $id", "Artist $id", "artist-$id", null, plays, now - daysAgo * day)

    private fun skip(id: String, count: Int, daysAgo: Int, artist: String = id) =
        SongSkipDbRecord(id, "Song $id", "Artist $artist", "artist-$artist", count, now - daysAgo * day)

    private fun song(id: String) =
        MediaItem(id, "Song $id", "Artist $id", "artist-$id", null, null, null, null, null)

    private fun homeSong(id: String, artist: String = id) =
        HomeItem.Song(id, null, "Song $id", "Artist $artist", "artist-$artist", null, null, null, null, null)
}
