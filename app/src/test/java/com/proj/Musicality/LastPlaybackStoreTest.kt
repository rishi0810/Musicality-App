package com.proj.Musicality

import com.proj.Musicality.cache.LastPlaybackStore
import com.proj.Musicality.data.model.MediaItem
import com.proj.Musicality.data.model.PlaybackQueue
import com.proj.Musicality.data.model.QueueSource
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class LastPlaybackStoreTest {

    @Test
    fun resumesWhereTheSongWasLeft() {
        assertEquals(90_000L, LastPlaybackStore.resumePosition(90_000L, 200_000L))
        assertEquals(90_000L, LastPlaybackStore.resumePosition(90_000L, 0L))
    }

    @Test
    fun startsAgainWhenTheSongHadFinished() {
        assertEquals(0L, LastPlaybackStore.resumePosition(200_000L, 200_000L))
        assertEquals(0L, LastPlaybackStore.resumePosition(196_000L, 200_000L))
    }

    @Test
    fun resumesTenSecondsBeforeTheCrossfade() {
        val lead = 6_700L
        // Inside the fade, and just before it: moved back to 10 s before the fade.
        assertEquals(183_300L, LastPlaybackStore.resumePosition(198_000L, 200_000L, lead))
        assertEquals(183_300L, LastPlaybackStore.resumePosition(190_000L, 200_000L, lead))
        // Earlier positions are untouched, and short songs never go negative.
        assertEquals(90_000L, LastPlaybackStore.resumePosition(90_000L, 200_000L, lead))
        assertEquals(0L, LastPlaybackStore.resumePosition(9_000L, 12_000L, lead))
    }

    @Test
    fun queueSurvivesSavingAndLoading() {
        val song = MediaItem("a", "Song", "Artist", null, null, null, "https://x/y.jpg", "3:20", null)
        val queue = PlaybackQueue(listOf(song, song.copy(videoId = "b")), 1, QueueSource.PLAYLIST)
        val json = Json.encodeToString(PlaybackQueue.serializer(), queue)
        assertEquals(queue, Json.decodeFromString(PlaybackQueue.serializer(), json))
    }
}
