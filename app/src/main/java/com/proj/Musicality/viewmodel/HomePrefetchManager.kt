package com.proj.Musicality.viewmodel

import android.util.Log
import android.content.Context
import com.proj.Musicality.api.VisitorManager
import com.proj.Musicality.cache.AppCache
import com.proj.Musicality.cache.HomeDiskCache
import com.proj.Musicality.config.AppConfig
import com.proj.Musicality.data.local.LibraryRepository
import com.proj.Musicality.data.local.ListeningHistoryRepository
import com.proj.Musicality.data.model.HomeFeed
import com.proj.Musicality.data.model.HomeItem
import com.proj.Musicality.data.model.HomeSection
import com.proj.Musicality.data.parser.HomeParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object HomePrefetchManager {
    private const val TAG = "HomePrefetchManager"
    private const val HOME_BROWSE_ID = "FEmusic_home"
    private const val HOME_API_FEED_CACHE_KEY = "home-feed-api"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val apiMutex = Mutex()
    private val personalizationMutex = Mutex()
    private val prefetchMutex = Mutex()
    // Lets a feed that was being built when the history was cleared know not to save itself.
    @Volatile private var clearCount = 0
    private val _personalizationCleared = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val personalizationCleared: SharedFlow<Unit> = _personalizationCleared.asSharedFlow()
    private var pendingPrefetchContext: Context? = null
    private var prefetchJob: Job? = null

    /** Loads whatever is missing or due for the next time the home screen opens. */
    fun prefetch(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            prefetchMutex.withLock {
                pendingPrefetchContext = appContext

                if (prefetchJob?.isActive == true) {
                    return@withLock
                }

                prefetchJob = scope.launch {
                    drainPrefetchQueue()
                }
            }
        }
    }

    suspend fun loadCached(context: Context): CachedHomeSnapshot {
        val appContext = context.applicationContext
        val cachedApiFeed = (AppCache.browse.get(HOME_API_FEED_CACHE_KEY) as? HomeFeed)
            ?: HomeDiskCache.getApiFeed(appContext)?.also { cached ->
                AppCache.browse.put(HOME_API_FEED_CACHE_KEY, cached)
            }
        // Shown even if a newer feed is due: that one is prepared for the next open, so the page
        // doesn't change under the user's finger.
        val personalizedSections =
            if (AppConfig.listeningHistoryPaused.value) emptyList()
            else HomeDiskCache.getPersonalization(appContext)?.sections.orEmpty()

        return CachedHomeSnapshot(
            apiFeed = cachedApiFeed,
            personalizedSections = personalizedSections
        )
    }

    suspend fun streamApiFeed(
        context: Context,
        force: Boolean = false,
        onFeedUpdated: suspend (HomeFeed) -> Unit = {}
    ): HomeFeed? =
        apiMutex.withLock {
            val appContext = context.applicationContext
            val currentFeed = if (force) {
                null
            } else {
                loadCachedApiFeed(appContext)
            }

            // The server only serves continuations to a visitor ID that has loaded the
            // first page, so keep using that ID even if the app-wide one changes meanwhile.
            var feedVisitorId = VisitorManager.ensureBrowseVisitorId()
            suspend fun fetchFirstPage(): HomeFeed? {
                val page = VisitorManager.executeBrowsePageWithRecovery(HOME_BROWSE_ID)
                if (page.json.isBlank()) return null
                feedVisitorId = page.visitorId
                return HomeParser.extractFeed(page.json).also { cacheApiFeed(appContext, it) }
            }

            var resolvedFeed: HomeFeed = currentFeed ?: fetchFirstPage() ?: return null
            var hasRestarted = false

            onFeedUpdated(resolvedFeed)

            while (true) {
                val continuation = resolvedFeed.continuation ?: break
                val json = VisitorManager.executeBrowseContinuationRequestWithRetry(
                    continuation = continuation,
                    visitorId = feedVisitorId
                )
                if (json.isBlank()) break

                val next = HomeParser.extractContinuation(json)
                if (next == null) {
                    // Token rejected (e.g. a cached feed with a new visitor ID).
                    // The feed is incomplete, so start over once with a fresh first page.
                    if (hasRestarted) break
                    hasRestarted = true
                    Log.w(TAG, "streamApiFeed: continuation rejected, restarting feed")
                    resolvedFeed = fetchFirstPage() ?: break
                    onFeedUpdated(resolvedFeed)
                    continue
                }
                val mergedSections = if (next.sections.isEmpty()) {
                    resolvedFeed.sections
                } else {
                    resolvedFeed.sections + next.sections
                }
                val updatedFeed = resolvedFeed.copy(
                    sections = mergedSections,
                    continuation = next.continuation.takeUnless { it == continuation }
                )
                if (updatedFeed == resolvedFeed) break

                resolvedFeed = updatedFeed
                cacheApiFeed(appContext, resolvedFeed)
                onFeedUpdated(resolvedFeed)
            }

            resolvedFeed
        }

    suspend fun loadOrGeneratePersonalization(
        context: Context,
        force: Boolean = false
    ): List<HomeSection> = personalizationMutex.withLock {
        // Pausing the listening history also turns personalization off.
        if (AppConfig.listeningHistoryPaused.value) return emptyList()

        val appContext = context.applicationContext
        val generator = PersonalizedHomeFeedGenerator(
            historyRepository = ListeningHistoryRepository.getInstance(appContext),
            libraryRepository = LibraryRepository.getInstance(appContext)
        )
        val startedAtClear = clearCount
        val signals = generator.loadSignals()
        if (!force) {
            HomeDiskCache.getPersonalization(appContext)
                ?.takeIf { it.snapshotKey == signals.snapshotKey }
                ?.let { return it.sections }
        }

        if (clearCount != startedAtClear) return emptyList()
        val previous = HomeDiskCache.getPersonalization(appContext, allowExpired = true)?.sections.orEmpty()
        val result = generator.generateSections(
            signals = signals,
            previouslyShownIds = previous
                .flatMap { it.items }
                .filterIsInstance<HomeItem.Song>()
                .mapTo(HashSet()) { it.videoId }
        )
        if (clearCount != startedAtClear) return emptyList()
        if (!result.isComplete) {
            Log.w(TAG, "personalization: most requests failed, keeping the previous feed")
            return previous.ifEmpty { result.sections }
        }
        HomeDiskCache.putPersonalization(appContext, result.snapshotKey, result.sections)
        result.sections
    }

    /** Forgets listening history and everything derived from it, then tells the home screen. */
    suspend fun clearPersonalization(context: Context) {
        val appContext = context.applicationContext
        ListeningHistoryRepository.getInstance(appContext).clearAll()
        clearCount++
        HomeDiskCache.invalidate(appContext)
        AppCache.browse.clear()
        _personalizationCleared.emit(Unit)
    }

    private suspend fun warmCaches(context: Context) = coroutineScope {
        launch { streamApiFeed(context) }
        launch { loadOrGeneratePersonalization(context) }
    }

    private suspend fun drainPrefetchQueue() {
        while (true) {
            val appContext = prefetchMutex.withLock {
                pendingPrefetchContext.also {
                    pendingPrefetchContext = null
                    if (it == null) prefetchJob = null
                }
            } ?: return

            runCatching {
                warmCaches(appContext)
            }.onFailure { throwable ->
                Log.w(TAG, "prefetch: warmCaches failed", throwable)
            }
        }
    }

    private fun loadCachedApiFeed(context: Context): HomeFeed? {
        val memoryFeed = AppCache.browse.get(HOME_API_FEED_CACHE_KEY) as? HomeFeed
        if (memoryFeed != null) return memoryFeed

        return HomeDiskCache.getApiFeed(context)?.also { cached ->
            AppCache.browse.put(HOME_API_FEED_CACHE_KEY, cached)
        }
    }

    private fun cacheApiFeed(context: Context, feed: HomeFeed) {
        AppCache.browse.put(HOME_API_FEED_CACHE_KEY, feed)
        HomeDiskCache.putApiFeed(context, feed)
    }
}

internal data class CachedHomeSnapshot(
    val apiFeed: HomeFeed?,
    val personalizedSections: List<HomeSection>
)
