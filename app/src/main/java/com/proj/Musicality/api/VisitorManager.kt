package com.proj.Musicality.api

import android.content.Context
import android.util.Log
import com.proj.Musicality.data.parser.StreamParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A browse response and the visitor ID to use for its continuations. */
data class BrowsePage(val json: String, val visitorId: String)

object VisitorManager {
    private const val TAG = "VisitorManager"
    private const val STREAM_HEALTHCHECK_VIDEO_ID = "dQw4w9WgXcQ"

    @Volatile
    var browseVisitorId: String = ""
        private set
    @Volatile
    var streamVisitorId: String = ""
        private set

    @Volatile
    var isInitialized: Boolean = false
        private set

    private const val PREFS_NAME = "visitor_prefs"
    private const val KEY_UNIFIED = "visitor_id"
    private const val KEY_BROWSE = "browse_visitor_id"
    private const val KEY_STREAM = "stream_visitor_id"
    private var appContext: Context? = null
    private val browseMutex = Mutex()
    private val streamMutex = Mutex()

    fun loadFromPrefs(context: Context) {
        appContext = context.applicationContext
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val unifiedRaw = prefs.getString(KEY_UNIFIED, "") ?: ""
        val browseRaw = prefs.getString(KEY_BROWSE, "") ?: ""
        val streamRaw = prefs.getString(KEY_STREAM, "") ?: ""
        val unified = normalizeStoredVisitorId(unifiedRaw)
        val browse = normalizeStoredVisitorId(browseRaw)
        val stream = normalizeStoredVisitorId(streamRaw)
        val resolved = unified.ifBlank { browse.ifBlank { stream } }
        browseVisitorId = resolved
        streamVisitorId = resolved
        if (resolved.isNotBlank() &&
            (resolved != unifiedRaw || resolved != browseRaw || resolved != streamRaw)
        ) {
            persistToPrefs()
        }
        Log.d(TAG, "loadFromPrefs: browse='$browseVisitorId', stream='$streamVisitorId'")
        updateInitializedFlag()
    }

    /**
     * Earlier builds URL-decoded the visitor ID (%3D -> =), which makes the
     * server reissue responseContext.visitorData on every request. Restore the
     * canonical wire format for existing installs without changing identity.
     */
    private fun normalizeStoredVisitorId(value: String): String =
        if (value.isNotBlank() && !value.contains('%')) value.replace("=", "%3D") else value

    @Synchronized
    fun adoptVisitorIdFromResponse(visitorId: String) {
        val normalized = visitorId.trim()
        if (normalized.isBlank()) return
        if (normalized == browseVisitorId && normalized == streamVisitorId) return
        browseVisitorId = normalized
        streamVisitorId = normalized
        updateInitializedFlag()
        persistToPrefs()
    }

    suspend fun initialize(context: Context) = withContext(Dispatchers.IO) {
        appContext = context.applicationContext
        Log.d(TAG, "initialize: validating cached visitor IDs")

        val hadVisitorId = browseVisitorId.isNotBlank()
        ensureBrowseVisitorId()
        if (hadVisitorId) {
            validateAndRefreshStreamVisitorIdIfNeeded()
        }
        updateInitializedFlag()
        Log.d(TAG, "initialize DONE: isInitialized=$isInitialized")
    }

    suspend fun ensureBrowseVisitorId(): String {
        if (browseVisitorId.isNotBlank()) return browseVisitorId
        return refreshBrowseVisitorId(staleId = "")
    }

    suspend fun ensureStreamVisitorId(): String {
        if (streamVisitorId.isNotBlank()) return streamVisitorId
        // Browse and stream calls share one visitor ID.
        return ensureBrowseVisitorId()
    }

    /**
     * Replaces [staleId] with a newly fetched visitor ID. Concurrent callers share
     * one fetch: whoever waited on the lock reuses the ID that was just stored.
     * Otherwise each caller would overwrite the identity others are already using.
     */
    suspend fun refreshBrowseVisitorId(
        staleId: String = browseVisitorId
    ): String = browseMutex.withLock {
        val current = browseVisitorId
        if (current.isNotBlank() && current != staleId) return@withLock current

        val fetched = runCatching { RequestExecutor.fetchBrowseVisitorId() }
            .onFailure { Log.e(TAG, "refreshBrowseVisitorId: fetch failed", it) }
            .getOrDefault("")
        if (fetched.isNotBlank()) {
            setVisitorIds(fetched)
            persistToPrefs()
            updateInitializedFlag()
        }
        browseVisitorId
    }

    suspend fun refreshStreamVisitorId(): String = streamMutex.withLock {
        // Stream calls now use the same SW-derived visitor ID as browse calls.
        refreshBrowseVisitorId()
    }

    suspend fun validateAndRefreshStreamVisitorIdIfNeeded() = withContext(Dispatchers.IO) {
        val current = ensureStreamVisitorId()
        if (current.isBlank()) return@withContext
        val isHealthy = runCatching {
            val json = RequestExecutor.executePlayerRequest(STREAM_HEALTHCHECK_VIDEO_ID, current)
            val details = StreamParser.extractSongDetails(json)
            !details?.streamUrl.isNullOrBlank()
        }.onFailure {
            Log.w(TAG, "validateStreamVisitorId: health check failed", it)
        }.getOrDefault(false)
        if (!isHealthy) {
            Log.w(TAG, "validateStreamVisitorId: cached stream visitor ID invalid, refreshing")
            refreshStreamVisitorId()
        }
    }

    suspend fun executeBrowseRequestWithRecovery(browseId: String, params: String? = null): String =
        executeBrowsePageWithRecovery(browseId, params).json

    /** Like [executeBrowseRequestWithRecovery], but also reports which visitor ID was used. */
    suspend fun executeBrowsePageWithRecovery(browseId: String, params: String? = null): BrowsePage {
        val initialId = ensureBrowseVisitorId()
        if (initialId.isBlank()) return BrowsePage(json = "", visitorId = "")
        val first = runCatching {
            RequestExecutor.executeBrowseRequest(browseId, initialId, params)
        }.getOrDefault("")
        if (first.isNotBlank()) return BrowsePage(first, initialId)

        val refreshedId = refreshBrowseVisitorId(staleId = initialId)
        if (refreshedId.isBlank() || refreshedId == initialId) return BrowsePage(first, initialId)
        val retried = runCatching {
            RequestExecutor.executeBrowseRequest(browseId, refreshedId, params)
        }.getOrDefault(first)
        return BrowsePage(retried, refreshedId)
    }

    /**
     * The server only serves continuations to a visitor ID that has already loaded a
     * first page, so a failed request is retried with the same [visitorId], never a new one.
     */
    suspend fun executeBrowseContinuationRequestWithRetry(
        continuation: String,
        visitorId: String
    ): String {
        if (visitorId.isBlank()) return ""
        repeat(2) {
            val json = runCatching {
                RequestExecutor.executeBrowseContinuationRequest(continuation, visitorId)
            }.getOrDefault("")
            if (json.isNotBlank()) return json
        }
        return ""
    }

    suspend fun executeSearchAllRequestWithRecovery(query: String): String {
        val initialId = ensureBrowseVisitorId()
        if (initialId.isBlank()) return ""
        val first = runCatching {
            RequestExecutor.executeSearchAllRequest(query, initialId)
        }.getOrDefault("")
        if (first.isNotBlank()) return first

        val refreshedId = refreshBrowseVisitorId()
        if (refreshedId.isBlank() || refreshedId == initialId) return first
        return runCatching {
            RequestExecutor.executeSearchAllRequest(query, refreshedId)
        }.getOrDefault(first)
    }

    suspend fun executeSearchRequestWithRecovery(query: String, params: String): String {
        val initialId = ensureBrowseVisitorId()
        if (initialId.isBlank()) return ""
        val first = runCatching {
            RequestExecutor.executeSearchRequest(query, params, initialId)
        }.getOrDefault("")
        if (first.isNotBlank()) return first

        val refreshedId = refreshBrowseVisitorId()
        if (refreshedId.isBlank() || refreshedId == initialId) return first
        return runCatching {
            RequestExecutor.executeSearchRequest(query, params, refreshedId)
        }.getOrDefault(first)
    }

    suspend fun executeSuggestionRequestWithRecovery(input: String): String {
        val initialId = ensureBrowseVisitorId()
        if (initialId.isBlank()) return ""
        val first = runCatching {
            RequestExecutor.executeSuggestionRequest(input, initialId)
        }.getOrDefault("")
        if (first.isNotBlank()) return first

        val refreshedId = refreshBrowseVisitorId()
        if (refreshedId.isBlank() || refreshedId == initialId) return first
        return runCatching {
            RequestExecutor.executeSuggestionRequest(input, refreshedId)
        }.getOrDefault(first)
    }

    private fun updateInitializedFlag() {
        isInitialized = browseVisitorId.isNotBlank() && streamVisitorId.isNotBlank()
    }

    private fun persistToPrefs() {
        val ctx = appContext ?: return
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_UNIFIED, browseVisitorId)
            .putString(KEY_BROWSE, browseVisitorId)
            .putString(KEY_STREAM, streamVisitorId)
            .apply()
    }

    private fun setVisitorIds(visitorId: String) {
        browseVisitorId = visitorId
        streamVisitorId = visitorId
    }
}
