package com.proj.Musicality.ui.components

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.proj.Musicality.data.local.LibraryRepository
import com.proj.Musicality.data.local.MediaDownloadState
import com.proj.Musicality.data.local.MediaLibraryState
import com.proj.Musicality.data.model.MediaItem
import com.proj.Musicality.ui.theme.AppShapes
import com.proj.Musicality.util.upscaleThumbnail
import androidx.compose.runtime.produceState
import com.proj.Musicality.viewmodel.ArtistImageLoader
import kotlinx.coroutines.launch

/** A song whose options are open. [subtitle] replaces "artist • album" when those aren't known. */
data class SongMenu(
    val item: MediaItem,
    val subtitle: String? = null
)

/**
 * The options sheet for a song, the same on every screen. Keep this composed while [menu] is null:
 * downloads started from it belong to this composable and continue after the sheet closes.
 * In [onViewArtist], don't pass the song's thumbnail on as the artist's picture: it is the cover.
 * Actions whose callback is null, or that the song has no data for, are left out.
 */
@Composable
fun SongActionsSheet(
    menu: SongMenu?,
    onDismiss: () -> Unit,
    onPlayNext: ((MediaItem) -> Unit)? = null,
    onAddToQueue: ((MediaItem) -> Unit)? = null,
    onViewArtist: ((MediaItem) -> Unit)? = null,
    onViewAlbum: ((MediaItem) -> Unit)? = null,
    onRemove: ((MediaItem) -> Unit)? = null,
    showDownload: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(context.applicationContext) {
        LibraryRepository.getInstance(context.applicationContext)
    }
    var playlistItem by remember { mutableStateOf<MediaItem?>(null) }
    val latestMenu by rememberUpdatedState(menu)
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    if (menu != null) {
        val item = menu.item
        val downloadStates by repository.downloadStates.collectAsStateWithLifecycle()
        val mediaState by remember(item.videoId) {
            repository.observeMediaState(item.videoId)
        }.collectAsStateWithLifecycle(initialValue = MediaLibraryState())

        val artistId = item.artistId?.takeIf { it.isNotBlank() && onViewArtist != null }
        val artistImageUrl by produceState(artistId?.let(ArtistImageLoader::cached), artistId) {
            value = artistId?.let { ArtistImageLoader.load(it) }
        }

        fun then(action: ((MediaItem) -> Unit)?): (() -> Unit)? = action?.let {
            {
                it(item)
                onDismiss()
            }
        }

        SongActionsSheetContent(
            menu = menu,
            artistImageUrl = artistImageUrl,
            isLiked = mediaState.isLiked,
            downloadState = downloadStates[item.videoId],
            onDismiss = onDismiss,
            onToggleLike = { scope.launch { repository.toggleLike(item) } },
            onShare = {
                val text = listOfNotNull(
                    item.title,
                    menu.displaySubtitle().ifBlank { null },
                    "https://music.youtube.com/watch?v=${item.videoId}"
                ).joinToString("\n")
                runCatching {
                    context.startActivity(
                        Intent.createChooser(
                            Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, item.title)
                                putExtra(Intent.EXTRA_TEXT, text)
                            },
                            "Share"
                        )
                    )
                }
                onDismiss()
            },
            onPlayNext = then(onPlayNext),
            onAddToPlaylist = {
                playlistItem = item
                onDismiss()
            },
            onAddToQueue = then(onAddToQueue),
            onViewArtist = then(onViewArtist.takeIf { artistId != null }),
            onViewAlbum = then(onViewAlbum.takeUnless { item.albumId.isNullOrBlank() }),
            onRemove = then(onRemove),
            onDownload = {
                scope.launch {
                    val result = repository.download(item)
                    Toast.makeText(
                        context,
                        if (result.isSuccess) "Downloaded: ${item.title}" else "Download failed: ${item.title}",
                        Toast.LENGTH_SHORT
                    ).show()
                    // The user may have opened another song's options meanwhile.
                    if (latestMenu?.item?.videoId == item.videoId) latestOnDismiss()
                }
                Unit
            }.takeIf { showDownload }
        )
    }

    playlistItem?.let { item ->
        AddToCustomAlbumSheet(
            item = item,
            repository = repository,
            onDismiss = { playlistItem = null }
        )
    }
}

private fun SongMenu.displaySubtitle(): String =
    listOfNotNull(
        item.artistName.takeIf { it.isNotBlank() },
        item.albumName?.takeIf { it.isNotBlank() }
    ).joinToString(" • ").ifBlank { subtitle.orEmpty() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongActionsSheetContent(
    menu: SongMenu,
    artistImageUrl: String?,
    isLiked: Boolean,
    downloadState: MediaDownloadState?,
    onDismiss: () -> Unit,
    onToggleLike: () -> Unit,
    onShare: () -> Unit,
    onPlayNext: (() -> Unit)?,
    onAddToPlaylist: () -> Unit,
    onAddToQueue: (() -> Unit)?,
    onViewArtist: (() -> Unit)?,
    onViewAlbum: (() -> Unit)?,
    onRemove: (() -> Unit)?,
    onDownload: (() -> Unit)?
) {
    val item = menu.item
    // Some album tracks are listed but unavailable, so there is nothing to play or save.
    val isPlayable = item.videoId.isNotBlank()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = AppShapes.bottomSheet(),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp)
        ) {
            SongActionsHeader(
                menu = menu,
                isLiked = isLiked,
                showButtons = isPlayable,
                onToggleLike = onToggleLike,
                onShare = onShare
            )
            HorizontalDivider()
            if (isPlayable) {
                onPlayNext?.let {
                    SongActionItem(
                        label = "Play next",
                        supportingText = "Play right after the current song",
                        icon = Icons.Rounded.PlayArrow,
                        onClick = it
                    )
                }
                SongActionItem(
                    label = "Add to playlist",
                    supportingText = "Choose where to save this song",
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    onClick = onAddToPlaylist
                )
                onAddToQueue?.let {
                    SongActionItem(
                        label = "Add to Queue",
                        supportingText = "Append to the end of your queue",
                        icon = Icons.Rounded.Add,
                        onClick = it
                    )
                }
            }
            onViewArtist?.let {
                SongActionItem(
                    label = "View Artist",
                    supportingText = item.artistName.takeIf { name -> name.isNotBlank() }?.let { name -> "More from $name" },
                    icon = Icons.Rounded.Person,
                    leading = { ActionThumbnail(artistImageUrl, Icons.Rounded.Person, CircleShape) },
                    onClick = it
                )
            }
            onViewAlbum?.let {
                SongActionItem(
                    label = "View Album",
                    supportingText = item.albumName ?: "Open album",
                    icon = Icons.Rounded.Album,
                    leading = { ActionThumbnail(item.thumbnailUrl, Icons.Rounded.Album, RoundedCornerShape(8.dp)) },
                    onClick = it
                )
            }
            if (isPlayable && onDownload != null) {
                val percent = ((downloadState?.progress ?: 0f) * 100).toInt()
                SongActionItem(
                    label = when {
                        downloadState?.isDownloading == true -> "Downloading $percent%"
                        downloadState?.isDownloaded == true -> "Downloaded"
                        else -> "Download"
                    },
                    supportingText = when {
                        downloadState?.isDownloading == true -> "$percent% complete"
                        downloadState?.isDownloaded == true -> "Saved for offline"
                        else -> "Listen without a connection"
                    },
                    icon = Icons.Rounded.Download,
                    onClick = onDownload,
                    enabled = downloadState?.isDownloading != true
                )
            }
            onRemove?.let {
                SongActionItem(
                    label = "Remove song",
                    supportingText = "Take this song out of the collection",
                    icon = Icons.Rounded.DeleteForever,
                    onClick = it
                )
            }
        }
    }
}

@Composable
private fun ActionThumbnail(url: String?, fallback: ImageVector, shape: Shape) {
    if (url.isNullOrBlank()) {
        // Same size as the image, so the row doesn't move when the image arrives.
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = fallback,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        AsyncImage(
            model = upscaleThumbnail(url),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(40.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        )
    }
}

private val LikedHeartColor = Color(0xFFFF4438)

@Composable
private fun SongActionsHeader(
    menu: SongMenu,
    isLiked: Boolean,
    showButtons: Boolean,
    onToggleLike: () -> Unit,
    onShare: () -> Unit
) {
    val thumbUrl = remember(menu.item.thumbnailUrl) {
        upscaleThumbnail(menu.item.thumbnailUrl)
    }
    val subtitle = remember(menu) { menu.displaySubtitle() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 12.dp, top = 16.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!thumbUrl.isNullOrBlank()) {
            AsyncImage(
                model = thumbUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(60.dp)
                    .clip(AppShapes.thumbnailLarge())
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(AppShapes.thumbnailLarge())
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = menu.item.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (showButtons) {
            Spacer(Modifier.width(8.dp))
            HapticIconButton(onClick = onToggleLike) {
                Icon(
                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (isLiked) "Remove from liked songs" else "Add to liked songs",
                    tint = if (isLiked) LikedHeartColor else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            HapticIconButton(onClick = onShare) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "Share",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SongActionItem(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean = true,
    supportingText: String? = null,
    leading: (@Composable () -> Unit)? = null
) {
    val alpha = if (enabled) 1f else 0.5f
    ListItem(
        headlineContent = {
            Text(
                text = label,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)
            )
        },
        supportingContent = supportingText?.takeIf { it.isNotBlank() }?.let {
            {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        leadingContent = {
            if (leading != null) {
                leading()
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha)
                )
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .hapticClickable(enabled = enabled, onClick = onClick)
    )
}
