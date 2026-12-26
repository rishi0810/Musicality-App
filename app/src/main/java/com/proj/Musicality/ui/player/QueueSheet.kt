package com.proj.Musicality.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.proj.Musicality.data.model.MediaItem
import com.proj.Musicality.data.model.PlaybackQueue
import com.proj.Musicality.ui.components.hapticClickable
import com.proj.Musicality.ui.components.hapticCombinedClickable
import com.proj.Musicality.ui.theme.LocalPlaybackBackdropPalette
import com.proj.Musicality.ui.theme.LocalPlaybackUiPalette
import com.proj.Musicality.util.toCompactSongTitle
import com.proj.Musicality.ui.components.SongActionsSheet
import com.proj.Musicality.ui.components.SongMenu
import kotlinx.coroutines.launch

private fun queueItemStableKey(index: Int, item: MediaItem): String = item.videoId
private val QueueCurrentItemColor = Color(0xFF3A2A30)
private val QueueCurrentAccentColor = Color(0xFFF0B6BF)
private val QueueCurrentSecondaryColor = Color(0xFFD7A8AF)

/**
 * Reusable queue list content – embedded inside the player's queue sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueContent(
    queue: PlaybackQueue,
    onSkipToIndex: (Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onMoveInQueue: (Int, Int) -> Unit = { _, _ -> },
    onArtistTap: ((String, String, String?) -> Unit)? = null,
    onAlbumTap: ((String, String, String?) -> Unit)? = null,
    onPlayNext: ((MediaItem) -> Unit)? = null,
    onAddToQueue: ((MediaItem) -> Unit)? = null,
    onQueueActionConsumed: (() -> Unit)? = null,
    crossfadeEnabled: Boolean = false,
    crossfadeLockActive: Boolean = false,
    nestedScrollConnection: NestedScrollConnection? = null,
    headerContent: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val playbackUiPalette = LocalPlaybackUiPalette.current
    val backdropPalette = LocalPlaybackBackdropPalette.current
    val queueOnSurface = backdropPalette?.title ?: Color.White
    val queueOnSurfaceVariant = backdropPalette?.body ?: Color.White.copy(alpha = 0.74f)
    val scope = rememberCoroutineScope()
    val latestItems by rememberUpdatedState(queue.items)
    val lockedNextIndex = remember(queue.currentIndex, queue.items.size, crossfadeEnabled, crossfadeLockActive) {
        if (crossfadeEnabled && crossfadeLockActive && queue.currentIndex + 1 in queue.items.indices) {
            queue.currentIndex + 1
        } else {
            -1
        }
    }
    var selectedMenu by remember { mutableStateOf<SongMenu?>(null) }
    var draggedItemKey by remember { mutableStateOf<String?>(null) }
    var draggedItemIndex by remember { mutableIntStateOf(-1) }
    var draggedOffsetY by remember { mutableFloatStateOf(0f) }
    var itemHeightPx by remember { mutableFloatStateOf(0f) }
    val currentItemContainerColor = playbackUiPalette?.currentItemContainer ?: QueueCurrentItemColor
    val currentItemAccentColor = playbackUiPalette?.accent ?: QueueCurrentAccentColor
    val currentItemSecondaryColor = playbackUiPalette?.currentItemSecondary ?: QueueCurrentSecondaryColor
    val scrollToTopContentColor = if (currentItemAccentColor.luminance() > 0.5f) Color.Black else Color.White
    val listState = rememberLazyListState()
    val showScrollToTopCta by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 80
        }
    }

    CompositionLocalProvider(LocalOverscrollFactory provides null) {
        Box(modifier = modifier.fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (nestedScrollConnection != null) {
                            Modifier.nestedScroll(nestedScrollConnection)
                        } else {
                            Modifier
                        }
                    )
                    .padding(bottom = 32.dp)
            ) {
                if (headerContent != null) {
                    item(key = "queue-header", contentType = "header") {
                        headerContent()
                    }
                }
                itemsIndexed(
                    items = queue.items,
                    key = { index, item -> queueItemStableKey(index, item) },
                    contentType = { _, _ -> "queue_item" }
                ) { index, item ->
                    val itemKey = item.videoId
                    val isCurrent = index == queue.currentIndex
                    val isLockedNext = index == lockedNextIndex
                    val isDragging = draggedItemKey == itemKey
                    val dismissState = rememberSwipeToDismissBoxState()
                    // Guard against double-removal: once dismissed, ignore subsequent LaunchedEffect runs
                    var dismissed by remember { mutableStateOf(false) }

                    LaunchedEffect(dismissState.currentValue) {
                        if (!dismissed && dismissState.currentValue != SwipeToDismissBoxValue.Settled) {
                            dismissed = true
                            val removeIndex = latestItems.indexOfFirst { it.videoId == itemKey }
                            if (removeIndex in latestItems.indices && latestItems.size > 1 && removeIndex != lockedNextIndex) {
                                onRemoveFromQueue(removeIndex)
                            }
                        }
                    }

                    Column {
                        SwipeToDismissBox(
                            modifier = Modifier.animateItem(),
                            state = dismissState,
                            backgroundContent = {
                                val color by animateColorAsState(
                                    targetValue = when (dismissState.targetValue) {
                                        SwipeToDismissBoxValue.Settled -> Color.Transparent
                                        else -> MaterialTheme.colorScheme.errorContainer
                                    },
                                    label = "swipe-bg"
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(64.dp)
                                        .background(color)
                                )
                            },
                            enableDismissFromStartToEnd = queue.items.size > 1 && draggedItemKey == null && !isLockedNext,
                            enableDismissFromEndToStart = queue.items.size > 1 && draggedItemKey == null && !isLockedNext
                        ) {
                            val bgColor = if (isCurrent) {
                                currentItemContainerColor
                            } else {
                                Color.Transparent
                            }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bgColor)
                                .graphicsLayer {
                                    translationY = if (isDragging) draggedOffsetY else 0f
                                    shadowElevation = if (isDragging) 12f else 0f
                                }
                                .zIndex(if (isDragging) 1f else 0f)
                                .onSizeChanged {
                                    if (it.height > 0) itemHeightPx = it.height.toFloat()
                                }
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .hapticCombinedClickable(
                                        enabled = draggedItemKey == null,
                                        onClick = { onSkipToIndex(index) },
                                        onLongClick = { selectedMenu = SongMenu(item) }
                                    )
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = item.thumbnailUrl,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title.toCompactSongTitle(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (isCurrent) {
                                            currentItemAccentColor
                                        } else {
                                            queueOnSurface
                                        }
                                    )
                                    Text(
                                        text = item.artistName,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (isCurrent) currentItemSecondaryColor else queueOnSurfaceVariant
                                    )
                                }
                                item.durationText?.let { dur ->
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = dur,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isCurrent) currentItemSecondaryColor else queueOnSurfaceVariant
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .size(width = 32.dp, height = 40.dp)
                                    .pointerInput(itemKey, latestItems.size, itemHeightPx) {
                                        detectDragGestures(
                                            onDragStart = {
                                                if (latestItems.size <= 1) return@detectDragGestures
                                                val startIndex = latestItems.indexOfFirst { it.videoId == itemKey }
                                                if (startIndex == -1 || startIndex == lockedNextIndex) return@detectDragGestures
                                                draggedItemKey = itemKey
                                                draggedItemIndex = startIndex
                                                draggedOffsetY = 0f
                                            },
                                            onDragEnd = {
                                                draggedItemKey = null
                                                draggedItemIndex = -1
                                                draggedOffsetY = 0f
                                            },
                                            onDragCancel = {
                                                draggedItemKey = null
                                                draggedItemIndex = -1
                                                draggedOffsetY = 0f
                                            },
                                            onDrag = { change, dragAmount ->
                                                if (draggedItemKey != itemKey || draggedItemIndex == -1) {
                                                    return@detectDragGestures
                                                }
                                                change.consume()
                                                val rowHeight = itemHeightPx
                                                if (rowHeight <= 0f) return@detectDragGestures

                                                draggedOffsetY += dragAmount.y
                                                val lastIndex = latestItems.lastIndex
                                                if (lastIndex < 0) return@detectDragGestures

                                                if (draggedItemIndex == 0 && draggedOffsetY < 0f) draggedOffsetY = 0f
                                                if (draggedItemIndex == lastIndex && draggedOffsetY > 0f) draggedOffsetY = 0f

                                                val threshold = rowHeight * 0.5f
                                                if (draggedOffsetY > threshold && draggedItemIndex < lastIndex) {
                                                    val targetIndex = draggedItemIndex + 1
                                                    if (targetIndex == lockedNextIndex) {
                                                        draggedOffsetY = threshold
                                                        return@detectDragGestures
                                                    }
                                                    onMoveInQueue(draggedItemIndex, targetIndex)
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    draggedItemIndex += 1
                                                    draggedOffsetY -= rowHeight
                                                } else if (draggedOffsetY < -threshold && draggedItemIndex > 0) {
                                                    val targetIndex = draggedItemIndex - 1
                                                    if (targetIndex == lockedNextIndex) {
                                                        draggedOffsetY = -threshold
                                                        return@detectDragGestures
                                                    }
                                                    onMoveInQueue(draggedItemIndex, targetIndex)
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    draggedItemIndex -= 1
                                                    draggedOffsetY += rowHeight
                                                }
                                            }
                                        )
                                    }
                                    .padding(start = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isLockedNext) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = "Next song locked for crossfade",
                                        tint = Color.White
                                    )
                                } else {
                                    ReorderHandle()
                                }
                            }
                        }
                    }
                    // ── Crossfade connector between current and next song ──
                    if (crossfadeEnabled && isCurrent && index + 1 < queue.items.size) {
                        CrossfadeConnector()
                    }
                }
            }
        }
                AnimatedVisibility(
                    visible = showScrollToTopCta,
                    enter = fadeIn() + scaleIn(initialScale = 0.88f),
                    exit = fadeOut() + scaleOut(targetScale = 0.88f),
                    modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 18.dp, bottom = 112.dp)
                    .zIndex(2f)
                ) {
                Surface(
                    shape = CircleShape,
                    color = currentItemAccentColor,
                    contentColor = scrollToTopContentColor,
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .size(44.dp)
                        .hapticClickable {
                            scope.launch {
                                listState.animateScrollToItem(0)
                            }
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ExpandLess,
                            contentDescription = "Scroll queue to top",
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }

    SongActionsSheet(
        menu = selectedMenu,
        onDismiss = { selectedMenu = null },
        onPlayNext = onPlayNext,
        onAddToQueue = onAddToQueue,
        onViewArtist = onArtistTap?.let { open ->
            {
                open(it.artistId.orEmpty(), it.artistName, null)
                onQueueActionConsumed?.invoke()
            }
        },
        onViewAlbum = onAlbumTap?.let { open ->
            {
                open(it.albumId.orEmpty(), it.albumName ?: it.title, null)
                onQueueActionConsumed?.invoke()
            }
        }
    )
}

/**
 * Standalone queue sheet – kept for backward compatibility but no longer
 * used from MusicApp. The queue now lives inside the player's tabbed sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    queue: PlaybackQueue,
    onDismiss: () -> Unit,
    onSkipToIndex: (Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onMoveInQueue: (Int, Int) -> Unit = { _, _ -> }
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = Color.Black.copy(alpha = 0.32f),
        tonalElevation = 4.dp,
        dragHandle = null
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(modifier = Modifier.weight(1f))
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close queue",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(32.dp)
                        .hapticClickable(onClick = onDismiss)
                        .padding(6.dp)
                )
            }
            QueueContent(
                queue = queue,
                onSkipToIndex = onSkipToIndex,
                onRemoveFromQueue = onRemoveFromQueue,
                onMoveInQueue = onMoveInQueue,
                modifier = Modifier.fillMaxHeight(0.96f)
            )
        }
    }
}

@Composable
private fun ReorderHandle() {
    val backdropPalette = LocalPlaybackBackdropPalette.current
    val lineColor = (backdropPalette?.body ?: Color.White.copy(alpha = 0.74f)).copy(alpha = 0.75f)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        repeat(3) {
            Box(
                modifier = Modifier
                    .width(14.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(lineColor)
            )
            if (it < 2) Spacer(Modifier.height(3.dp))
        }
    }
}

@Composable
private fun CrossfadeConnector() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp, horizontal = 48.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = Color.White.copy(alpha = 0.4f),
            thickness = 1.dp
        )
        Text(
            text = "crossfade",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.72f),
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = Color.White.copy(alpha = 0.4f),
            thickness = 1.dp
        )
    }
}
