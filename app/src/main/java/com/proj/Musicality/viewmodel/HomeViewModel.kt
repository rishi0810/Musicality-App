package com.proj.Musicality.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.proj.Musicality.api.VisitorManager
import com.proj.Musicality.cache.AppCache
import com.proj.Musicality.config.AppConfig
import com.proj.Musicality.data.model.AlbumPage
import com.proj.Musicality.data.model.HomeFeed
import com.proj.Musicality.data.model.HomeItem
import com.proj.Musicality.data.model.HomeSection
import com.proj.Musicality.data.model.MediaItem
import com.proj.Musicality.data.model.PlaylistPage
import com.proj.Musicality.data.model.toMediaItem
import com.proj.Musicality.data.parser.AlbumParser
import com.proj.Musicality.data.parser.PlaylistParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext

data class HomeUiState(
    val apiFeed: HomeFeed? = null,
    val personalizedSections: List<HomeSection> = emptyList(),
    val isApiLoading: Boolean = true,
    val isPersonalizationLoading: Boolean = false,
    val errorMessage: String? = null
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private var initialized = false
    private var apiFeed: HomeFeed? = null
    private var personalizedSections: List<HomeSection> = emptyList()
    private var isApiLoading: Boolean = true
    private var isPersonalizationLoading: Boolean = false

    fun initialize() {
        if (initialized) return
        initialized = true

        val appContext = getApplication<Application>().applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            val cached = HomePrefetchManager.loadCached(appContext)
            apiFeed = cached.apiFeed
            personalizedSections = cached.personalizedSections
            isApiLoading = cached.apiFeed == null
            publishState(errorMessage = null)

            // Otherwise the app's startup prefetch prepares any newer feed for the next open.
            if (cached.personalizedSections.isEmpty()) {
                isPersonalizationLoading = true
                publishState(errorMessage = null)
                refreshPersonalizationAsync(force = false)
            }

            streamApiFeed(force = false)
        }
        viewModelScope.launch {
            merge(
                AppConfig.listeningHistoryPaused.drop(1).map { },
                HomePrefetchManager.personalizationCleared
            ).collect { refreshPersonalizationAsync(force = true) }
        }
    }

    /** Songs of a playlist or album card; empty when they can't be loaded. */
    suspend fun loadCardSongs(card: HomeItem.Card): List<MediaItem> = withContext(Dispatchers.IO) {
        val browseId = card.id ?: return@withContext emptyList()
        val songs = when (card.pageType) {
            "MUSIC_PAGE_TYPE_PLAYLIST" ->
                loadPage(browseId, PlaylistParser::extractPlaylistPage)
                    ?.let { page: PlaylistPage -> page.tracks.map { it.toMediaItem() } }
            "MUSIC_PAGE_TYPE_ALBUM" ->
                loadPage(browseId, AlbumParser::extractAlbumPage)
                    ?.let { page: AlbumPage -> page.tracks.map { it.toMediaItem(page) } }
            else -> null
        }
        songs.orEmpty().filter { it.videoId.isNotBlank() }
    }

    private suspend inline fun <reified T : Any> loadPage(
        browseId: String,
        parse: (String) -> T?
    ): T? {
        (AppCache.browse.get(browseId) as? T)?.let { return it }
        val json = VisitorManager.executeBrowseRequestWithRecovery(browseId)
        return runCatching { parse(json) }
            .onFailure { Log.w(TAG, "loadPage: could not parse $browseId", it) }
            .getOrNull()
            ?.also { AppCache.browse.put(browseId, it) }
    }

    suspend fun refresh() {
        withContext(Dispatchers.IO) {
            coroutineScope {
                val apiRefresh = async { streamApiFeed(force = true) }
                val personalizationRefresh = async { refreshPersonalization(force = true) }
                apiRefresh.await()
                personalizationRefresh.await()
            }
        }
    }

    private suspend fun streamApiFeed(force: Boolean) {
        val appContext = getApplication<Application>().applicationContext
        if (force && apiFeed == null) {
            isApiLoading = true
            publishState(errorMessage = null)
        }

        runCatching {
            HomePrefetchManager.streamApiFeed(
                context = appContext,
                force = force,
                onFeedUpdated = { updatedFeed ->
                    apiFeed = updatedFeed
                    isApiLoading = false
                    publishState(errorMessage = null)
                    _isLoadingMore.value = updatedFeed.continuation != null
                }
            )
        }.onFailure { throwable ->
            isApiLoading = false
            if (apiFeed == null) {
                publishState(
                    errorMessage = throwable.message ?: "Failed to load home feed"
                )
            }
            _isLoadingMore.value = false
        }.onSuccess { streamedFeed ->
            isApiLoading = false
            if (streamedFeed == null && apiFeed == null) {
                publishState(
                    errorMessage = "Failed to load home feed"
                )
            }
            _isLoadingMore.value = false
        }
    }

    private fun refreshPersonalizationAsync(force: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            refreshPersonalization(force)
        }
    }

    private suspend fun refreshPersonalization(force: Boolean) {
        val appContext = getApplication<Application>().applicationContext
        if (personalizedSections.isEmpty()) {
            isPersonalizationLoading = true
            publishState(errorMessage = _state.value.errorMessage)
        }
        val result = runCatching {
            withTimeout(PERSONALIZATION_LOAD_TIMEOUT_MS) {
                HomePrefetchManager.loadOrGeneratePersonalization(appContext, force = force)
            }
        }.getOrElse {
            // Avoid infinite personalization shimmer when generation fails or stalls.
            // If we already have sections, keep showing them.
            if (personalizedSections.isEmpty()) {
                Log.w(
                    TAG,
                    "refreshPersonalization: failed, showing the API feed only, reason=${it::class.java.simpleName}"
                )
                publishState(
                    errorMessage = _state.value.errorMessage
                )
            }
            isPersonalizationLoading = false
            publishState(errorMessage = _state.value.errorMessage)
            return
        }

        personalizedSections = result
        isPersonalizationLoading = false
        Log.d(
            TAG,
            "refreshPersonalization: success sections=${result.size}, titles=${result.joinToString { it.title }}"
        )
        publishState(errorMessage = _state.value.errorMessage)
    }

    private fun publishState(errorMessage: String?) {
        _state.value = HomeUiState(
            apiFeed = apiFeed,
            personalizedSections = personalizedSections,
            isApiLoading = isApiLoading,
            isPersonalizationLoading = isPersonalizationLoading,
            errorMessage = errorMessage
        )
    }

    companion object {
        private const val TAG = "HomeViewModel"
        private const val PERSONALIZATION_LOAD_TIMEOUT_MS = 20_000L
    }
}
