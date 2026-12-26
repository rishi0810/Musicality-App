package com.proj.Musicality.viewmodel

import android.util.Log
import com.proj.Musicality.api.VisitorManager
import com.proj.Musicality.cache.AppCache
import com.proj.Musicality.data.model.ArtistDetails
import com.proj.Musicality.data.parser.ArtistParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Finds an artist's picture. Song results only carry the song's cover, so the picture has to come
 * from the artist's page; the page is cached, which also makes opening the artist instant.
 */
object ArtistImageLoader {
    private const val TAG = "ArtistImageLoader"

    fun cached(artistId: String): String? =
        (AppCache.browse.get(artistId) as? ArtistDetails)?.imageUrl()

    /** The picture's URL, or null when it can't be loaded. */
    suspend fun load(artistId: String): String? = cached(artistId) ?: withContext(Dispatchers.IO) {
        try {
            ArtistParser.extractArtistDetails(VisitorManager.executeBrowseRequestWithRecovery(artistId))
                ?.also { AppCache.browse.put(artistId, it) }
                ?.imageUrl()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Could not load the picture of $artistId", error)
            null
        }
    }

    private fun ArtistDetails.imageUrl(): String? = thumbnails.maxByOrNull { it.width }?.url
}
