package com.proj.Musicality.data.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Immutable
@Serializable
data class PlaybackQueue(
    val items: List<MediaItem>,
    val currentIndex: Int,
    val source: QueueSource,
    val searchQuery: String? = null
)

@Serializable
enum class QueueSource {
    HOME,
    SEARCH,
    ALBUM,
    PLAYLIST,
    ARTIST_TOP_SONGS,
    LIKED_SONGS,
    CUSTOM_ALBUM,
    TOP_SONGS,
    LIBRARY,
    DOWNLOADED,
    SINGLE,
    UP_NEXT,
    PLAYED
}
