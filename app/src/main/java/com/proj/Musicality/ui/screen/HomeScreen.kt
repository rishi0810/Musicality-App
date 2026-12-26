package com.proj.Musicality.ui.screen

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.proj.Musicality.data.local.LibraryRepository
import com.proj.Musicality.data.local.MediaDownloadState
import com.proj.Musicality.data.network.NetworkStatus
import com.proj.Musicality.data.network.NetworkStatusMonitor
import coil3.compose.AsyncImage
import com.proj.Musicality.data.model.HomeItem
import com.proj.Musicality.data.model.HomeMoreEndpoint
import com.proj.Musicality.data.model.HomeSection
import com.proj.Musicality.data.model.HomeWatchEndpoint
import com.proj.Musicality.data.model.MediaItem
import com.proj.Musicality.data.model.PlaybackQueue
import com.proj.Musicality.data.model.QueueSource
import com.proj.Musicality.data.model.SectionLayout
import com.proj.Musicality.ui.components.AddToCustomAlbumSheet
import com.proj.Musicality.ui.components.ContentCard
import com.proj.Musicality.ui.components.ErrorMessage
import com.proj.Musicality.ui.components.HapticIconButton
import com.proj.Musicality.ui.components.HapticTextButton
import com.proj.Musicality.ui.components.OfflinePanel
import com.proj.Musicality.ui.components.SectionHeader
import com.proj.Musicality.ui.components.SongListItem
import com.proj.Musicality.ui.components.Thumbnail
import com.proj.Musicality.ui.components.hapticClickable
import com.proj.Musicality.ui.components.hapticCombinedClickable
import com.proj.Musicality.ui.components.pressScale
import com.proj.Musicality.ui.theme.AppSpacing
import com.proj.Musicality.ui.theme.AppTypography
import com.proj.Musicality.ui.theme.LocalPlaybackUiPalette
import com.proj.Musicality.ui.theme.rememberMediaBackdropPalette
import com.proj.Musicality.config.LocalCornerRadius
import com.proj.Musicality.config.scaled
import com.proj.Musicality.util.toCleanSongTitle
import com.proj.Musicality.util.toCompactSongTitle
import com.proj.Musicality.util.upscaleThumbnail
import com.proj.Musicality.viewmodel.HomeViewModel
import com.proj.Musicality.ui.components.SongActionsSheet
import com.proj.Musicality.ui.components.SongMenu
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.launch


@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalSharedTransitionApi::class
)
@Composable
fun HomeScreen(
    animatedVisibilityScope: AnimatedVisibilityScope,
    onSongTap: (MediaItem, PlaybackQueue) -> Unit,
    onPlayNext: (MediaItem) -> Unit,
    onAddToQueue: (MediaItem) -> Unit,
    onVideoTap: (MediaItem) -> Unit,
    onArtistTap: (String, String, String?) -> Unit,
    onAlbumTap: (String, String, String?, String?) -> Unit,
    onPlaylistTap: (String, String, String?, String?) -> Unit,
    onSettingsTap: () -> Unit = {},
    onExplorePlayed: () -> Unit = {},
    collapsedMiniPlayerHeight: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repository = remember(context.applicationContext) {
        LibraryRepository.getInstance(context.applicationContext)
    }
    val networkMonitor = remember(context.applicationContext) {
        NetworkStatusMonitor.getInstance(context.applicationContext)
    }
    val networkStatus by networkMonitor.status.collectAsStateWithLifecycle()
    val viewModel: HomeViewModel = viewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isLoadingMore by viewModel.isLoadingMore.collectAsStateWithLifecycle()
    val downloadStates by repository.downloadStates.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }
    var selectedSongMenu by remember { mutableStateOf<SongMenu?>(null) }
    var playlistAddItems by remember { mutableStateOf<List<MediaItem>?>(null) }
    var cardLoadingSongs by remember { mutableStateOf<HomeItem.Card?>(null) }
    val onItemLongPress: (HomeItem) -> Unit = { item ->
        when (item) {
            is HomeItem.Song -> selectedSongMenu = item.toMenuModel()
            is HomeItem.Card ->
                if (item.videoId != null) selectedSongMenu = SongMenu(item.toVideoMediaItem(), item.subtitle) else cardLoadingSongs = item
            is HomeItem.PodcastEpisode -> playlistAddItems = listOf(item.toMediaItem())
            is HomeItem.NavButton -> Unit
        }
    }
    val pullState = rememberPullToRefreshState()
    val listState = rememberLazyListState()
    val playbackUiPalette = LocalPlaybackUiPalette.current
    val refreshContainerColor = playbackUiPalette?.accent ?: MaterialTheme.colorScheme.primary
    val refreshIndicatorColor = playbackUiPalette?.onAccent ?: MaterialTheme.colorScheme.onPrimary
    val isOffline = networkStatus is NetworkStatus.None

    LaunchedEffect(Unit) {
        viewModel.initialize()
    }

    // When the connection comes back, refresh the home feed so the user immediately gets
    // fresh content instead of needing a manual pull-to-refresh.
    var wasOffline by remember { mutableStateOf(isOffline) }
    LaunchedEffect(isOffline) {
        if (wasOffline && !isOffline) {
            scope.launch {
                isRefreshing = true
                viewModel.refresh()
                isRefreshing = false
            }
        }
        wasOffline = isOffline
    }

    if (isOffline) {
        Column(modifier = modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
            ) {
                Text(
                    text = "Home",
                    style = AppTypography.PageTitle,
                    modifier = Modifier.weight(1f)
                )
                HapticIconButton(onClick = onSettingsTap) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                }
            }
            OfflinePanel(
                onExplorePlayed = onExplorePlayed,
                bottomPadding = collapsedMiniPlayerHeight + AppSpacing.MiniPlayerBottomExtra,
                modifier = Modifier.weight(1f)
            )
        }
        return
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            scope.launch {
                isRefreshing = true
                viewModel.refresh()
                isRefreshing = false
            }
        },
        state = pullState,
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(
                state = pullState,
                isRefreshing = isRefreshing,
                containerColor = refreshContainerColor,
                color = refreshIndicatorColor,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        },
        modifier = modifier.fillMaxSize()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = collapsedMiniPlayerHeight + AppSpacing.MiniPlayerBottomExtra)
        ) {
            item(key = "home-title") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
                ) {
                    Text(
                        text = "Home",
                        style = AppTypography.PageTitle,
                        modifier = Modifier.weight(1f)
                    )
                    HapticIconButton(onClick = onSettingsTap) {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = "Settings"
                        )
                    }
                }
            }

            val personalizedSections = state.personalizedSections
            if (personalizedSections.isNotEmpty()) {
                itemsIndexed(
                    personalizedSections,
                    key = { index, section -> "personalized-$index-${section.title}" }
                ) { _, section ->
                    HomeSectionShelf(
                        section = section,
                        downloadStates = downloadStates,
                        animatedVisibilityScope = animatedVisibilityScope,
                        onSongTap = onSongTap,
                        onSongOverflowClick = { selectedSongMenu = it.toMenuModel() },
                        onItemLongPress = onItemLongPress,
                        onVideoTap = onVideoTap,
                        onArtistTap = onArtistTap,
                        onAlbumTap = onAlbumTap,
                        onPlaylistTap = onPlaylistTap
                    )
                }
            }

            val showUnifiedLoader = state.isApiLoading || state.isPersonalizationLoading
            if (showUnifiedLoader) {
                item(key = "home-unified-loader") {
                    HomeLoadingPlaceholder(
                        accentColor = refreshContainerColor
                    )
                }
            }

            val apiFeed = state.apiFeed
            val errorMessage = state.errorMessage
            when {
                apiFeed != null -> {
                    itemsIndexed(
                        apiFeed.sections,
                        key = { index, section -> "section-$index-${section.title}" }
                    ) { _, section ->
                        HomeSectionShelf(
                            section = section,
                            downloadStates = downloadStates,
                            animatedVisibilityScope = animatedVisibilityScope,
                            onSongTap = onSongTap,
                            onSongOverflowClick = { selectedSongMenu = it.toMenuModel() },
                        onItemLongPress = onItemLongPress,
                            onVideoTap = onVideoTap,
                            onArtistTap = onArtistTap,
                            onAlbumTap = onAlbumTap,
                            onPlaylistTap = onPlaylistTap
                        )
                    }

                    if (apiFeed.continuation != null) {
                        item(key = "home-load-more-${apiFeed.continuation}") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isLoadingMore) {
                                    CircularProgressIndicator()
                                }
                            }
                        }
                    }
                }

                errorMessage != null -> {
                    item(key = "home-error") {
                        ErrorMessage(message = errorMessage)
                    }
                }
            }
        }
    }

    SongActionsSheet(
        menu = selectedSongMenu,
        onDismiss = { selectedSongMenu = null },
        onPlayNext = onPlayNext,
        onAddToQueue = onAddToQueue,
        onViewArtist = { onArtistTap(it.artistName, it.artistId.orEmpty(), null) },
        onViewAlbum = { onAlbumTap(it.albumName ?: it.title, it.albumId.orEmpty(), it.artistName, it.thumbnailUrl) }
    )

    cardLoadingSongs?.let { card ->
        LaunchedEffect(card) {
            val songs = viewModel.loadCardSongs(card)
            cardLoadingSongs = null
            if (songs.isEmpty()) {
                Toast.makeText(context, "Couldn't load songs from ${card.title}", Toast.LENGTH_SHORT).show()
            } else {
                playlistAddItems = songs
            }
        }
        Dialog(onDismissRequest = { cardLoadingSongs = null }) {
            LoadingIndicator(modifier = Modifier.size(56.dp), color = refreshContainerColor)
        }
    }

    playlistAddItems?.let { items ->
        AddToCustomAlbumSheet(
            selectedItems = items,
            repository = repository,
            onDismiss = { playlistAddItems = null }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeLoadingPlaceholder(
    accentColor: Color
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        LoadingIndicator(
            modifier = Modifier.size(56.dp),
            color = accentColor
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun HomeSectionShelf(
    section: HomeSection,
    downloadStates: Map<String, MediaDownloadState>,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onSongTap: (MediaItem, PlaybackQueue) -> Unit,
    onSongOverflowClick: (HomeItem.Song) -> Unit,
    onItemLongPress: (HomeItem) -> Unit,
    onVideoTap: (MediaItem) -> Unit,
    onArtistTap: (String, String, String?) -> Unit,
    onAlbumTap: (String, String, String?, String?) -> Unit,
    onPlaylistTap: (String, String, String?, String?) -> Unit
) {
    val songs = remember(section.items) { section.items.filterIsInstance<HomeItem.Song>() }
    val queueItems = remember(songs) { songs.map { it.toMediaItem() } }
    val songIndexById = remember(songs) {
        songs.mapIndexed { index, song -> song.videoId to index }.toMap()
    }
    val isSongShelf = section.items.isNotEmpty() && songs.size == section.items.size
    val isFourStackShelf = remember(section.title, isSongShelf, section.layoutHint) {
        section.layoutHint == SectionLayout.STACKED_SONGS ||
            section.title.equals("Quick picks", ignoreCase = true) ||
            section.title.equals("Top music videos", ignoreCase = true) ||
            (isSongShelf && section.title.contains("trending", ignoreCase = true))
    }
    val isTrendingShortsShelf = remember(section.title) {
        section.title.equals("Trending on Shorts", ignoreCase = true)
    }

    val displayTitle = remember(section.title) { cleanSectionTitle(section.title) }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Dispatch on layout hints for personalized sections
        when (section.layoutHint) {
            SectionLayout.ALBUM_CAROUSEL -> {
                if (section.title.isNotBlank()) {
                    SectionHeader(
                        title = displayTitle,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                AlbumCarousel(
                    section = section,
                    onAlbumTap = onAlbumTap,
                    onCardLongPress = onItemLongPress
                )
                Spacer(Modifier.height(AppSpacing.SectionGap))
                return@Column
            }
            SectionLayout.SONG_CAROUSEL -> {
                if (section.title.isNotBlank()) {
                    SectionHeader(
                        title = displayTitle,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                SongCarousel(
                    section = section,
                    onSongTap = onSongTap,
                    onSongOverflowClick = onSongOverflowClick
                )
                Spacer(Modifier.height(AppSpacing.SectionGap))
                return@Column
            }
            SectionLayout.SONG_FEATURED_MIX -> {
                if (section.title.isNotBlank()) {
                    SectionHeader(
                        title = displayTitle,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                SongFeaturedMix(
                    section = section,
                    onSongTap = onSongTap,
                    onSongOverflowClick = onSongOverflowClick
                )
                Spacer(Modifier.height(AppSpacing.SectionGap))
                return@Column
            }
            else -> { /* fall through to existing logic */ }
        }

        if (section.title.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(
                    title = displayTitle,
                    modifier = Modifier.weight(1f)
                )
                HomeMoreButton(
                    endpoint = section.moreEndpoint,
                    onVideoTap = onVideoTap
                )
            }
        }

        if (isFourStackShelf) {
            val groupedItems = remember(section.items) { section.items.chunked(4) }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 0.dp)
            ) {
                itemsIndexed(groupedItems, key = { index, _ -> "group-$index-${section.title}" }) { _, group ->
                    Column(
                        modifier = Modifier.width(340.dp)
                    ) {
                        group.forEach { item ->
                            when (item) {
                                is HomeItem.Song -> {
                                    SongListItem(
                                        title = item.title,
                                        subtitle = listOfNotNull(
                                            item.artistName.takeIf { it.isNotBlank() },
                                            item.plays
                                        ).joinToString(" • "),
                                        thumbnailUrl = item.thumbnailUrl,
                                        downloadState = downloadStates[item.videoId],
                                        sharedElementKey = "thumb-${item.videoId}",
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        onOverflowClick = { onSongOverflowClick(item) },
                                        onClick = {
                                            val index = songIndexById[item.videoId] ?: 0
                                            val mediaItem = item.toMediaItem()
                                            onSongTap(
                                                mediaItem,
                                                buildHomeSectionQueue(
                                                    section = section,
                                                    tappedItem = mediaItem,
                                                    queueItems = queueItems,
                                                    currentIndex = index
                                                )
                                            )
                                        }
                                    )
                                }

                                is HomeItem.Card -> {
                                    SongListItem(
                                        title = item.title,
                                        subtitle = item.subtitle,
                                        thumbnailUrl = item.thumbnailUrl,
                                        onOverflowClick = null,
                                        onClick = {
                                            when {
                                                item.videoId != null -> onVideoTap(item.toVideoMediaItem())
                                                item.pageType == "MUSIC_PAGE_TYPE_PLAYLIST" && item.id != null -> {
                                                    onPlaylistTap(
                                                        item.title,
                                                        item.id,
                                                        item.subtitle?.substringAfterLast(
                                                            " • ",
                                                            missingDelimiterValue = ""
                                                        )?.takeIf { it.isNotBlank() },
                                                        item.thumbnailUrl
                                                    )
                                                }

                                                item.pageType == "MUSIC_PAGE_TYPE_ALBUM" && item.id != null -> {
                                                    onAlbumTap(
                                                        item.title,
                                                        item.id,
                                                        item.subtitle?.substringAfterLast(
                                                            " • ",
                                                            missingDelimiterValue = ""
                                                        )?.takeIf { it.isNotBlank() },
                                                        item.thumbnailUrl
                                                    )
                                                }

                                                (item.pageType == "MUSIC_PAGE_TYPE_ARTIST" ||
                                                    item.pageType == "MUSIC_PAGE_TYPE_USER_CHANNEL") &&
                                                    item.id != null -> {
                                                    onArtistTap(item.title, item.id, item.thumbnailUrl)
                                                }
                                            }
                                        }
                                    )
                                }

                                is HomeItem.PodcastEpisode -> {
                                    SongListItem(
                                        title = item.title,
                                        subtitle = listOfNotNull(
                                            item.showName,
                                            item.timeAgo,
                                            item.duration
                                        ).joinToString(" • "),
                                        thumbnailUrl = item.thumbnailUrl,
                                        onOverflowClick = null,
                                        onClick = { onVideoTap(item.toMediaItem()) }
                                    )
                                }

                                is HomeItem.NavButton -> {
                                    HomeNavButton(item = item)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(AppSpacing.SectionGap))
            return@Column
        }

        if (isTrendingShortsShelf) {
            val shortsCards = remember(section.items) {
                section.items.filterIsInstance<HomeItem.Card>()
            }
            val groupedCards = remember(shortsCards) { shortsCards.chunked(2) }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 16.dp)
            ) {
                itemsIndexed(groupedCards, key = { index, _ -> "shorts-group-$index-${section.title}" }) { _, group ->
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        group.forEach { card ->
                            ContentCard(
                                title = card.title,
                                subtitle = card.subtitle,
                                thumbnailUrl = card.thumbnailUrl,
                                cardWidth = 220.dp,
                                thumbnailSize = 220.dp,
                                onOverflowClick = null,
                                onLongClick = { onItemLongPress(card) }.takeIf { card.hasSongs() },
                                onClick = { if (card.videoId != null) onVideoTap(card.toVideoMediaItem()) }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(AppSpacing.SectionGap))
            return@Column
        }

        if (isSongShelf) {
            val groupedSongs = remember(songs) { songs.chunked(4) }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 0.dp)
            ) {
                itemsIndexed(groupedSongs, key = { index, _ -> "song-group-$index-${section.title}" }) { _, group ->
                    Column(modifier = Modifier.width(340.dp)) {
                        group.forEach { song ->
                            SongListItem(
                                title = song.title,
                                subtitle = listOfNotNull(
                                    song.artistName.takeIf { it.isNotBlank() },
                                    song.plays
                                ).joinToString(" • "),
                                thumbnailUrl = song.thumbnailUrl,
                                downloadState = downloadStates[song.videoId],
                                sharedElementKey = "thumb-${song.videoId}",
                                animatedVisibilityScope = animatedVisibilityScope,
                                onOverflowClick = { onSongOverflowClick(song) },
                                onClick = {
                                    val index = songIndexById[song.videoId] ?: 0
                                    val mediaItem = song.toMediaItem()
                                    onSongTap(
                                        mediaItem,
                                        buildHomeSectionQueue(
                                            section = section,
                                            tappedItem = mediaItem,
                                            queueItems = queueItems,
                                            currentIndex = index
                                        )
                                    )
                                }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(AppSpacing.SectionGap))
            return@Column
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 16.dp)
        ) {
            itemsIndexed(
                section.items,
                key = { index, item -> item.key(index) }
            ) { _, item ->
                when (item) {
                    is HomeItem.Card -> {
                        ContentCard(
                            title = item.title,
                            subtitle = item.subtitle,
                            thumbnailUrl = item.thumbnailUrl,
                            sharedElementKey = item.sharedElementKey(),
                            animatedVisibilityScope = animatedVisibilityScope,
                            onLongClick = { onItemLongPress(item) }.takeIf { item.hasSongs() },
                            onClick = {
                                when {
                                    item.videoId != null -> onVideoTap(item.toVideoMediaItem())
                                    item.pageType == "MUSIC_PAGE_TYPE_PLAYLIST" && item.id != null -> {
                                        onPlaylistTap(
                                            item.title,
                                            item.id,
                                            item.subtitle?.substringAfterLast(" • ", missingDelimiterValue = "")
                                                ?.takeIf { it.isNotBlank() },
                                            item.thumbnailUrl
                                        )
                                    }

                                    item.pageType == "MUSIC_PAGE_TYPE_ALBUM" && item.id != null -> {
                                        onAlbumTap(
                                            item.title,
                                            item.id,
                                            item.subtitle?.substringAfterLast(" • ", missingDelimiterValue = "")
                                                ?.takeIf { it.isNotBlank() },
                                            item.thumbnailUrl
                                        )
                                    }

                                    (item.pageType == "MUSIC_PAGE_TYPE_ARTIST" ||
                                        item.pageType == "MUSIC_PAGE_TYPE_USER_CHANNEL") &&
                                        item.id != null -> {
                                        onArtistTap(item.title, item.id, item.thumbnailUrl)
                                    }
                                }
                            }
                        )
                    }

                    is HomeItem.NavButton -> {
                        HomeNavButton(item = item)
                    }

                    is HomeItem.PodcastEpisode -> {
                        PodcastEpisodeCard(
                            episode = item,
                            onLongPress = { onItemLongPress(item) },
                            onClick = {
                                onVideoTap(item.toMediaItem())
                            }
                        )
                    }

                    is HomeItem.Song -> {
                        HomeSongCard(
                            song = item,
                            onLongPress = { onSongOverflowClick(item) },
                            onClick = {
                                val index = songIndexById[item.videoId] ?: 0
                                val mediaItem = item.toMediaItem()
                                onSongTap(
                                    mediaItem,
                                    buildHomeSectionQueue(
                                        section = section,
                                        tappedItem = mediaItem,
                                        queueItems = queueItems,
                                        currentIndex = index
                                    )
                                )
                            }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(AppSpacing.SectionGap))
    }
}

@Composable
private fun SongCarousel(
    section: HomeSection,
    onSongTap: (MediaItem, PlaybackQueue) -> Unit,
    onSongOverflowClick: (HomeItem.Song) -> Unit
) {
    val songs = remember(section.items) { section.items.filterIsInstance<HomeItem.Song>() }
    if (songs.isEmpty()) return
    val queueItems = remember(songs) { songs.map { it.toMediaItem() } }

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 16.dp)
    ) {
        itemsIndexed(
            songs,
            key = { _, song -> "carousel-song-${song.videoId}" }
        ) { index, song ->
            HomeSongCard(
                song = song,
                onLongPress = { onSongOverflowClick(song) },
                onClick = {
                    val mediaItem = song.toMediaItem()
                    onSongTap(
                        mediaItem,
                        buildHomeSectionQueue(
                            section = section,
                            tappedItem = mediaItem,
                            queueItems = queueItems,
                            currentIndex = index
                        )
                    )
                }
            )
        }
    }
}

private val FeaturedArtworkWidth = 132.dp

@Composable
private fun SongFeaturedMix(
    section: HomeSection,
    onSongTap: (MediaItem, PlaybackQueue) -> Unit,
    onSongOverflowClick: (HomeItem.Song) -> Unit
) {
    val radiusPreset = LocalCornerRadius.current
    val songs = remember(section.items) { section.items.filterIsInstance<HomeItem.Song>() }
    if (songs.isEmpty()) return
    val queueItems = remember(songs) { songs.map { it.toMediaItem() } }
    val featured = songs.first()
    val followUps = songs.drop(1).take(7)
    val featuredPalette = rememberMediaBackdropPalette(
        imageUrl = upscaleThumbnail(featured.thumbnailUrl, 720),
        fallbackSurface = MaterialTheme.colorScheme.surfaceContainerHigh,
        animateTransitions = false
    )

    // The artwork fades into its own color; darkened so white text reads on any cover.
    val cardColor = lerp(featuredPalette.top, Color.Black, 0.42f)
    val haptics = LocalHapticFeedback.current
    val cardInteraction = remember { MutableInteractionSource() }

    Column(modifier = Modifier.fillMaxWidth()) {
        val featuredItem = featured.toMediaItem()
        val playTapped = {
            onSongTap(
                featuredItem,
                buildHomeSectionQueue(
                    section = section,
                    tappedItem = featuredItem,
                    queueItems = queueItems,
                    currentIndex = 0
                )
            )
        }

        Box(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .pressScale(cardInteraction)
                .clip(RoundedCornerShape(16.dp.scaled(radiusPreset)))
                .background(cardColor)
                .hapticCombinedClickable(
                    interactionSource = cardInteraction,
                    indication = null,
                    onClick = { playTapped() },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSongOverflowClick(featured)
                    }
                )
        ) {
            // Fills the card's height, which grows with the text at large font sizes.
            Box(modifier = Modifier.matchParentSize()) {
                Box(
                    modifier = Modifier
                        .width(FeaturedArtworkWidth)
                        .fillMaxHeight()
                ) {
                    AsyncImage(
                        model = upscaleThumbnail(featured.thumbnailUrl, 720),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    0.55f to Color.Transparent,
                                    1f to cardColor
                                )
                            )
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = FeaturedArtworkWidth)
                    .padding(start = FeaturedArtworkWidth + 4.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 16.dp)
                ) {
                    Text(
                        text = featured.title.toCompactSongTitle(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = listOfNotNull(
                        featured.artistName.takeIf { it.isNotBlank() },
                        featured.plays
                    ).joinToString(" • ")
                    if (meta.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    HapticIconButton(onClick = { onSongOverflowClick(featured) }) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "More actions for ${featured.title}",
                            tint = Color.White.copy(alpha = 0.72f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .hapticClickable(onClick = { playTapped() }),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play ${featured.title}",
                            tint = Color.Black,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
        }

        if (followUps.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp)
            ) {
                itemsIndexed(
                    followUps,
                    key = { _, song -> "featured-followup-${song.videoId}" }
                ) { _, song ->
                    val songIndex = songs.indexOfFirst { it.videoId == song.videoId }.coerceAtLeast(0)
                    CompactSongCard(
                        song = song,
                        onClick = {
                            val mediaItem = song.toMediaItem()
                            onSongTap(
                                mediaItem,
                                buildHomeSectionQueue(
                                    section = section,
                                    tappedItem = mediaItem,
                                    queueItems = queueItems,
                                    currentIndex = songIndex
                                )
                            )
                        },
                        onLongPress = { onSongOverflowClick(song) },
                        modifier = Modifier.width(122.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeMoreButton(
    endpoint: HomeMoreEndpoint?,
    onVideoTap: (MediaItem) -> Unit
) {
    val watchEndpoint = endpoint?.watchEndpoint ?: return
    HapticTextButton(onClick = { onVideoTap(watchEndpoint.toMediaItem("Home")) }) {
        Text("Play all")
    }
}

@Composable
private fun HomeSongCard(
    song: HomeItem.Song,
    onLongPress: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val clickModifier = if (onLongPress != null) {
        Modifier.hapticCombinedClickable(
            interactionSource = interaction,
            indication = null,
            onLongClick = onLongPress,
            onClick = onClick
        )
    } else {
        Modifier.hapticClickable(
            interactionSource = interaction,
            indication = null,
            onClick = onClick
        )
    }

    Column(
        modifier = Modifier
            .width(160.dp)
            .pressScale(interaction)
            .then(clickModifier)
    ) {
        Box {
            Thumbnail(
                url = song.thumbnailUrl,
                size = 160.dp,
                cornerRadius = 8.dp
            )
        }
        Spacer(Modifier.height(8.dp))
        Column(modifier = Modifier.height(52.dp)) {
            Text(
                text = song.title.toCompactSongTitle(),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = listOfNotNull(
                    song.artistName.takeIf { it.isNotBlank() },
                    song.plays
                ).joinToString(" • "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HomeNavButton(item: HomeItem.NavButton) {
    val radiusPreset = LocalCornerRadius.current
    val accentColor = item.color
        ?.let { Color(it.toInt()) }
        ?: MaterialTheme.colorScheme.primary
    val icon = item.icon.toImageVector()
    Surface(
        modifier = Modifier.width(176.dp),
        shape = RoundedCornerShape(10.dp.scaled(radiusPreset)),
        color = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accentColor)
            )
            if (icon != null) {
                Spacer(Modifier.width(12.dp))
                androidx.compose.material3.Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = item.label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
    }
}

@Composable
private fun PodcastEpisodeCard(
    episode: HomeItem.PodcastEpisode,
    onLongPress: () -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .width(300.dp)
            .hapticCombinedClickable(onLongClick = onLongPress, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .width(140.dp)
                .height(140.dp)
        ) {
            Thumbnail(
                url = episode.thumbnailUrl,
                size = 140.dp,
                cornerRadius = 8.dp
            )
            episode.playbackProgressPercent
                ?.takeIf { it > 0f }
                ?.let { pct ->
                    LinearProgressIndicator(
                        progress = { (pct / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                    )
                }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.align(Alignment.CenterVertically)) {
            Text(
                text = episode.title,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = listOfNotNull(episode.showName, episode.timeAgo, episode.duration)
                .joinToString(" • ")
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private val sectionTitlePrefixRegex = Regex(
    """^(Similar to)\s+""",
    RegexOption.IGNORE_CASE
)

private fun cleanSectionTitle(title: String): String {
    val match = sectionTitlePrefixRegex.find(title) ?: return title
    val prefix = match.groupValues[1]
    var songName = title.removePrefix(match.value).toCleanSongTitle()
    if (songName.length > 40) songName = songName.take(40).trimEnd() + "…"
    return "$prefix $songName"
}

private fun HomeSection.usesUpNextSeedQueue(): Boolean {
    return title.startsWith("Similar to", ignoreCase = true)
}

private fun buildHomeSectionQueue(
    section: HomeSection,
    tappedItem: MediaItem,
    queueItems: List<MediaItem>,
    currentIndex: Int
): PlaybackQueue {
    if (section.usesUpNextSeedQueue()) {
        // Seed with only the tapped song so PlaybackViewModel upgrades it via the Next endpoint queue.
        return PlaybackQueue(
            items = listOf(tappedItem),
            currentIndex = 0,
            source = QueueSource.SINGLE
        )
    }

    val safeQueueItems = queueItems.ifEmpty { listOf(tappedItem) }
    val safeIndex = currentIndex.coerceIn(0, safeQueueItems.lastIndex)
    return PlaybackQueue(
        items = safeQueueItems,
        currentIndex = safeIndex,
        source = QueueSource.HOME
    )
}

@Composable
private fun CompactSongCard(
    song: HomeItem.Song,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null
) {
    val radiusPreset = LocalCornerRadius.current
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val clickModifier = if (onLongPress != null) {
        Modifier.hapticCombinedClickable(
            interactionSource = interaction,
            indication = null,
            onClick = onClick,
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongPress()
            }
        )
    } else {
        Modifier.hapticClickable(onClick = onClick)
    }
    Surface(
        modifier = modifier
            .pressScale(interaction)
            .then(clickModifier),
        shape = RoundedCornerShape(8.dp.scaled(radiusPreset)),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column {
            AsyncImage(
                model = upscaleThumbnail(song.thumbnailUrl, 720),
                contentDescription = song.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(topStart = 8.dp.scaled(radiusPreset), topEnd = 8.dp.scaled(radiusPreset)))
            )
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                Text(
                    text = song.title.toCompactSongTitle(),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (song.artistName.isNotBlank()) {
                    Text(
                        text = song.artistName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumCarousel(
    section: HomeSection,
    onAlbumTap: (String, String, String?, String?) -> Unit,
    onCardLongPress: (HomeItem) -> Unit
) {
    val albumCards = remember(section.items) {
        section.items.filterIsInstance<HomeItem.Card>()
    }
    if (albumCards.isEmpty()) return

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 16.dp)
    ) {
        itemsIndexed(
            albumCards,
            key = { index, card -> "album-${card.id ?: index}" }
        ) { _, card ->
            ContentCard(
                title = card.title,
                subtitle = card.subtitle,
                thumbnailUrl = card.thumbnailUrl,
                cardWidth = 170.dp,
                thumbnailSize = 170.dp,
                onLongClick = { onCardLongPress(card) }.takeIf { card.hasSongs() },
                onClick = {
                    if (card.id != null) {
                        onAlbumTap(
                            card.title,
                            card.id,
                            card.subtitle?.substringAfterLast(" • ", missingDelimiterValue = "")
                                ?.takeIf { it.isNotBlank() },
                            card.thumbnailUrl
                        )
                    }
                }
            )
        }
    }
}

private fun HomeItem.key(index: Int): String = when (this) {
    is HomeItem.Song -> "song-$videoId"
    is HomeItem.Card -> "card-${id ?: videoId ?: index}"
    is HomeItem.NavButton -> "nav-$browseId-$index"
    is HomeItem.PodcastEpisode -> "podcast-$videoId"
}

private fun HomeItem.Song.toMediaItem(): MediaItem {
    return MediaItem(
        videoId = videoId,
        title = title,
        artistName = artistName,
        artistId = artistId,
        albumName = albumName,
        albumId = albumId,
        thumbnailUrl = thumbnailUrl,
        durationText = null,
        musicVideoType = musicVideoType ?: "MUSIC_VIDEO_TYPE_ATV"
    )
}

private fun HomeItem.Song.toMenuModel() = SongMenu(toMediaItem())

private fun HomeItem.Card.toVideoMediaItem(): MediaItem {
    return MediaItem(
        videoId = videoId ?: "",
        title = title,
        artistName = subtitle?.substringBefore(" • ").orEmpty(),
        artistId = null,
        albumName = null,
        albumId = null,
        thumbnailUrl = thumbnailUrl,
        durationText = null,
        musicVideoType = musicVideoType ?: "MUSIC_VIDEO_TYPE_OMV"
    )
}

/** Artist and channel cards have no song list to add to a playlist. */
private fun HomeItem.Card.hasSongs(): Boolean =
    videoId != null ||
        (id != null && (pageType == "MUSIC_PAGE_TYPE_PLAYLIST" || pageType == "MUSIC_PAGE_TYPE_ALBUM"))

private fun HomeItem.PodcastEpisode.toMediaItem(): MediaItem {
    return MediaItem(
        videoId = videoId,
        title = title,
        artistName = showName ?: "",
        artistId = showId,
        albumName = showName,
        albumId = showId,
        thumbnailUrl = thumbnailUrl,
        durationText = duration,
        musicVideoType = "MUSIC_VIDEO_TYPE_PODCAST_EPISODE"
    )
}

private fun HomeWatchEndpoint.toMediaItem(fallbackTitle: String): MediaItem {
    return MediaItem(
        videoId = videoId,
        title = fallbackTitle,
        artistName = "",
        artistId = null,
        albumName = null,
        albumId = null,
        thumbnailUrl = null,
        durationText = null,
        musicVideoType = "MUSIC_VIDEO_TYPE_ATV"
    )
}

private fun HomeItem.Card.sharedElementKey(): String? {
    if (videoId != null) return "thumb-$videoId"
    if (id.isNullOrBlank()) return null
    return when (pageType) {
        "MUSIC_PAGE_TYPE_ALBUM" -> "thumb-album-$id"
        "MUSIC_PAGE_TYPE_PLAYLIST" -> "thumb-playlist-$id"
        "MUSIC_PAGE_TYPE_ARTIST",
        "MUSIC_PAGE_TYPE_USER_CHANNEL" -> "thumb-artist-$id"
        else -> null
    }
}

private fun String?.toImageVector(): ImageVector? = when (this) {
    "MUSIC_NEW_RELEASE" -> Icons.Rounded.Widgets
    "TRENDING_UP" -> Icons.AutoMirrored.Rounded.TrendingUp
    "BROADCAST" -> Icons.Rounded.Podcasts
    else -> null
}
