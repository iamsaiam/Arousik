package com.aroet.arousik.ui.screen

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.CachePolicy
import com.aroet.arousik.data.LyricsStatus
import com.aroet.arousik.data.LyricsMode
import com.aroet.arousik.data.LyricsText
import com.aroet.arousik.model.AudioCategory
import com.aroet.arousik.model.Song
import com.aroet.arousik.ui.components.ArtworkAdView
import com.aroet.arousik.ui.components.AudioSpectrumVisualizer
import com.aroet.arousik.ui.components.EqualizerSheet
import com.aroet.arousik.ui.components.KaraokeLineText
import com.aroet.arousik.ui.components.SquigglySeekBar
import com.aroet.arousik.ui.theme.LocalArousikGradientTop
import com.aroet.arousik.viewmodel.MusicViewModel
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    viewModel: MusicViewModel,
    onBack: () -> Unit
) {
    val currentSong by viewModel.currentSong.collectAsState()
    val songs by viewModel.songs.collectAsState()
    val playbackQueue by viewModel.playbackQueue.collectAsState()
    val currentIsFavorite = songs.firstOrNull { it.id == currentSong?.id }?.isFavorite
        ?: (currentSong?.isFavorite == true)
    val isPlaying by viewModel.isPlaying.collectAsState()
    val isShuffle by viewModel.isShuffle.collectAsState()
    val repeatMode by viewModel.repeatMode.collectAsState()
    val playbackSpeed by viewModel.playbackSpeed.collectAsState()
    val lyricsState by viewModel.lyricsState.collectAsState()
    val lyricsDocument = lyricsState.document
    val uriHandler = LocalUriHandler.current
    val lyricsContext = LocalContext.current
    val lyricsList = lyricsDocument?.lines.orEmpty()
    val hasSyncedLyrics = lyricsDocument?.isSynced == true

    val currentPosition by viewModel.currentPosition.collectAsState()
    val currentDuration by viewModel.currentDuration.collectAsState()
    val lyricsOffsetMs by viewModel.lyricsOffsetMs.collectAsState()

    val sleepTimerMillis by viewModel.sleepTimerMillis.collectAsState()
    val sleepTimerTracks by viewModel.sleepTimerTracks.collectAsState()
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }

    var showEqualizer by remember { mutableStateOf(false) }

    var isQueueView by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showFullLyricsSheet by remember { mutableStateOf(false) }
    var showLyricsTools by remember { mutableStateOf(false) }
    var showLyricsOffsetDialog by remember(currentSong?.id) { mutableStateOf(false) }
    val importLyricsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::importLyricsOverride)
    }

    val playlists by viewModel.playlists.collectAsState()
    var showAddToPlaylistDialog by remember { mutableStateOf(false) }

    val queueListState = rememberLazyListState()
    val lyricsListState = rememberLazyListState()
    var lyricsFollowPlayback by remember(lyricsDocument) { mutableStateOf(true) }

    BackHandler(enabled = isQueueView) { isQueueView = false }

    LaunchedEffect(isQueueView) {
        if (isQueueView) {
            val currentIndex = playbackQueue.indexOfFirst { it.id == currentSong?.id }
            if (currentIndex >= 0) queueListState.scrollToItem(currentIndex)
        }
    }

    val activeLyricIndex = remember(lyricsDocument, currentPosition, lyricsOffsetMs) {
        LyricsText.activeIndex(lyricsDocument, currentPosition, lyricsOffsetMs)
    }
    val activeLyricIndices = remember(lyricsDocument, currentPosition, lyricsOffsetMs) {
        LyricsText.activeIndices(lyricsDocument, currentPosition, lyricsOffsetMs)
    }

    LaunchedEffect(lyricsListState) {
        lyricsListState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) lyricsFollowPlayback = false
        }
    }

    LaunchedEffect(activeLyricIndex, showFullLyricsSheet, lyricsDocument, lyricsFollowPlayback) {
        if (showFullLyricsSheet && lyricsFollowPlayback && hasSyncedLyrics && activeLyricIndex in lyricsList.indices) {
            lyricsListState.animateScrollToItem(activeLyricIndex, scrollOffset = -120)
        } else if (showFullLyricsSheet && lyricsFollowPlayback && !hasSyncedLyrics) {
            lyricsListState.scrollToItem(0)
        }
    }

    val lyricPreview = when {
        lyricsState.status == LyricsStatus.LOADING -> "Loading lyrics…"
        lyricsDocument?.isInstrumental == true -> "Instrumental"
        hasSyncedLyrics && activeLyricIndex >= 0 -> lyricsList[activeLyricIndex].text
        hasSyncedLyrics -> if (LyricsText.isBeforeFirstLine(lyricsDocument, currentPosition, lyricsOffsetMs)) {
            "Instrumental intro"
        } else "Instrumental"
        lyricsList.isNotEmpty() -> "Synced lyrics unavailable"
        lyricsState.status == LyricsStatus.NO_NETWORK -> "You are offline"
        lyricsState.status == LyricsStatus.RATE_LIMITED -> "Lyrics service is temporarily rate-limited"
        lyricsState.status == LyricsStatus.PROVIDER_UNAVAILABLE -> "Lyrics service is temporarily unavailable"
        lyricsState.status == LyricsStatus.PARSE_FAILED -> "Lyrics response couldn't be read"
        lyricsState.status == LyricsStatus.POLICY_UNAVAILABLE -> "This lyrics source is unavailable by policy"
        lyricsState.status == LyricsStatus.ERROR -> "Lyrics couldn't load"
        else -> "Lyrics aren't available for this track"
    }

    val sliderValue = if (currentDuration > 0) (currentPosition.toFloat() / currentDuration.toFloat()).coerceIn(0f, 1f) else 0f

    val posMins = (currentPosition / 1000) / 60
    val posSecs = (currentPosition / 1000) % 60
    val durMins = (currentDuration / 1000) / 60
    val durSecs = (currentDuration / 1000) % 60

    val posText = String.format(Locale.US, "%d:%02d", posMins, posSecs)
    val durText = String.format(Locale.US, "%d:%02d", durMins, durSecs)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        LocalArousikGradientTop.current,
                        MaterialTheme.colorScheme.surface,
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .statusBarsPadding()
    ) {
        if (!isQueueView && lyricsDocument?.trackingPixelUrl?.isNotBlank() == true) {
            val trackingRequest = remember(lyricsDocument) {
                ImageRequest.Builder(lyricsContext)
                    .data(lyricsDocument.trackingPixelUrl)
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .build()
            }
            AsyncImage(
                model = trackingRequest,
                contentDescription = null,
                modifier = Modifier.size(1.dp).alpha(0f)
            )
        }
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                // Top Bar
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { if (isQueueView) isQueueView = false else onBack() }) {
                        Icon(
                            imageVector = if (isQueueView) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (isQueueView) "Back to player" else "Close",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (isQueueView) "Queue" else "Playing from library",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            letterSpacing = 0.2.sp
                        )
                        Text(
                            text = if (isQueueView) {
                                "${playbackQueue.size} " + if (playbackQueue.size == 1) "song" else "songs"
                            } else currentSong?.artist ?: currentSong?.album ?: "Arousik",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { showMoreMenu = true }) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "More",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Center Content: Artwork vs Queue
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    if (isQueueView) {
                        LazyColumn(
                            state = queueListState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            if (playbackQueue.isEmpty()) {
                                item {
                                    Text(
                                        text = "Your queue is empty",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                            items(playbackQueue, key = { it.id }) { song ->
                                QueueItemCard(
                                    song = song,
                                    isPlayingCurrent = (song.id == currentSong?.id),
                                    onClick = { viewModel.playSong(song) },
                                    onDelete = { viewModel.removeFromQueue(song) }
                                )
                            }
                        }
                    } else {
                        // Keep the cover square and inside the available space on compact screens.
                        val artworkSize = minOf(
                            (maxWidth - 48.dp).coerceAtLeast(0.dp),
                            (maxHeight - 16.dp).coerceAtLeast(0.dp)
                        )
                        ArtworkAdView(
                            modifier = Modifier
                                .size(artworkSize)
                                .offset(y = (-8).dp)
                                .clip(RoundedCornerShape(24.dp))
                        ) {
                            AnimatedAlbumArtwork(
                                song = currentSong,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                if (!isQueueView) {
                    AnimatedContent(
                        targetState = lyricPreview,
                        transitionSpec = { fadeIn(tween(80)) togetherWith fadeOut(tween(80)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .padding(horizontal = 24.dp),
                        label = "active-lyric-preview"
                    ) { line ->
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(24.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            if (hasSyncedLyrics && activeLyricIndex in lyricsList.indices && lyricsList[activeLyricIndex].text == line) {
                                KaraokeLineText(
                                    line = lyricsList[activeLyricIndex],
                                    positionMs = currentPosition,
                                    userOffsetMs = lyricsOffsetMs,
                                    fontSize = 17.sp,
                                    lineHeight = 21.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    activeColor = MaterialTheme.colorScheme.onSurface,
                                    activeLine = true,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    nextLineStartMs = lyricsList.getOrNull(activeLyricIndex + 1)?.timeMs
                                )
                            } else {
                                Text(
                                    text = line,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                if (!isQueueView) {
                    // Song Info & Right Icons
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = currentSong?.title ?: "No Audio Playing",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = currentSong?.artist ?: "Unknown Artist",
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    currentSong?.let { song ->
                                        viewModel.toggleFavorite(songs.firstOrNull { it.id == song.id } ?: song)
                                    }
                                },
                                enabled = currentSong != null
                            ) {
                                Icon(
                                    imageVector = if (currentIsFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    contentDescription = if (currentIsFavorite) "Remove from favorites" else "Add to favorites",
                                    tint = if (currentIsFavorite) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            IconButton(
                                onClick = { showAddToPlaylistDialog = true },
                                enabled = currentSong != null
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AddCircleOutline,
                                    contentDescription = "Add to playlist",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Real-Time Animated Snake/Wavy Progress Seek Bar
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                        SquigglySeekBar(
                            value = sliderValue,
                            onValueChange = { fraction ->
                                val targetMs = (fraction * currentDuration).toLong()
                                viewModel.seekTo(targetMs)
                            },
                            isPlaying = isPlaying,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                            thumbColor = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(posText, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(durText, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Playback Controls
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ModeToggleButton(
                            active = isShuffle,
                            icon = Icons.Default.Shuffle,
                            contentDescription = if (isShuffle) "Shuffle on" else "Shuffle off",
                            onClick = { viewModel.toggleShuffle() }
                        )
                        IconButton(onClick = { viewModel.prevSong() }) {
                            Icon(
                                imageVector = Icons.Default.SkipPrevious,
                                contentDescription = "Previous",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable { viewModel.togglePlayPause() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        IconButton(onClick = { viewModel.nextSong() }) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = "Next",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        ModeToggleButton(
                            active = repeatMode > 0,
                            icon = if (repeatMode == 2) Icons.Default.RepeatOne else Icons.Default.Repeat,
                            contentDescription = when (repeatMode) {
                                1 -> "Repeat all"
                                2 -> "Repeat one"
                                else -> "Repeat off"
                            },
                            onClick = { viewModel.cycleRepeatMode() }
                        )
                    }

                    // Bottom Action Bar (Equalizer, Spectrum, Speed, Sleep timer)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { showEqualizer = true }) {
                            Icon(
                                imageVector = Icons.Default.Equalizer,
                                contentDescription = "Equalizer",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        // Audio Spectrum Rhythm Visualizer
                        AudioSpectrumVisualizer(
                            isPlaying = isPlaying,
                            barCount = 5,
                            barWidth = 3.dp,
                            barSpacing = 3.dp,
                            activeColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.height(20.dp).width(32.dp)
                        )

                        // Playback Speed Selector Button
                        TextButton(
                            onClick = { showSpeedDialog = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (playbackSpeed == 1.0f) "1.0x" else "${playbackSpeed}x",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (playbackSpeed != 1.0f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(onClick = { showSleepTimerDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = "Sleep timer",
                                tint = if (sleepTimerMillis > 0 || sleepTimerTracks > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }

            // Queue view has no lyrics panel, so keep its list clear of the system navigation bar.
            if (isQueueView) {
                Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }

            // Full-width lyrics panel, flush with the bottom edge of the screen.
            if (!isQueueView) {
                Card(
                    onClick = { showFullLyricsSheet = true },
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            detectVerticalDragGestures { _, dragAmount ->
                                if (dragAmount < -12f) showFullLyricsSheet = true
                            }
                        }
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(top = 6.dp)
                                .width(36.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val previewLine = lyricsList.getOrNull(activeLyricIndex).takeIf { hasSyncedLyrics }
                            if (previewLine != null) {
                                KaraokeLineText(
                                    line = previewLine,
                                    positionMs = currentPosition,
                                    userOffsetMs = lyricsOffsetMs,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    activeColor = MaterialTheme.colorScheme.onSurface,
                                    activeLine = true,
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    maxLines = 1,
                                    nextLineStartMs = lyricsList.getOrNull(activeLyricIndex + 1)?.timeMs
                                )
                            } else {
                                if (lyricsState.status == LyricsStatus.NO_NETWORK) {
                                    Icon(
                                        imageVector = Icons.Default.WifiOff,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(
                                    text = lyricPreview,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = "Expand Lyrics",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                    }
                }
            }
        }

        // More Menu Bottom Sheet
        if (showMoreMenu) {
            ModalBottomSheet(
                onDismissRequest = { showMoreMenu = false },
                containerColor = MaterialTheme.colorScheme.surface,
                scrimColor = Color.Black.copy(alpha = 0.6f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    currentSong?.let { song ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                if (song.albumArtUri.isNotBlank()) {
                                    AsyncImage(
                                        model = song.albumArtUri,
                                        contentDescription = null,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(song.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                                Text(song.artist, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    }

                    val isFav = currentIsFavorite
                    val context = LocalContext.current

                    val isTimerActive = sleepTimerMillis > 0 || sleepTimerTracks > 0
                    val timerTitle = when {
                        sleepTimerMillis > 0 -> "Sleep timer (${(sleepTimerMillis / 1000 / 60) + 1}m remaining)"
                        sleepTimerTracks > 0 -> "Sleep timer ($sleepTimerTracks songs remaining)"
                        else -> "Sleep timer"
                    }
                    MenuItemRow(
                        icon = Icons.Default.Timer,
                        title = timerTitle,
                        iconTint = if (isTimerActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    ) {
                        showMoreMenu = false
                        showSleepTimerDialog = true
                    }
                    MenuItemRow(icon = Icons.Default.Share, title = "Share") {
                        showMoreMenu = false
                        currentSong?.let { song ->
                            val sendIntent = android.content.Intent().apply {
                                action = android.content.Intent.ACTION_SEND
                                putExtra(android.content.Intent.EXTRA_TEXT, "Listening to \"${song.title}\" by ${song.artist} on Arousik!")
                                type = "text/plain"
                            }
                            context.startActivity(android.content.Intent.createChooser(sendIntent, "Share Song"))
                        }
                    }
                    MenuItemRow(icon = Icons.Default.Subtitles, title = "Lyrics") {
                        showMoreMenu = false
                        showFullLyricsSheet = true
                    }
                    if (hasSyncedLyrics) {
                        MenuItemRow(icon = Icons.Default.Tune, title = "Lyrics timing") {
                            showMoreMenu = false
                            showLyricsOffsetDialog = true
                        }
                    }
                    MenuItemRow(
                        icon = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        title = if (isFav) "Remove from Liked Songs" else "Add to Liked Songs",
                        iconTint = if (isFav) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface
                    ) {
                        showMoreMenu = false
                        currentSong?.let { viewModel.toggleFavorite(it) }
                    }
                    MenuItemRow(icon = Icons.AutoMirrored.Filled.PlaylistAdd, title = "Add to playlist") {
                        showMoreMenu = false
                        showAddToPlaylistDialog = true
                    }
                    MenuItemRow(icon = Icons.Default.Close, title = "Remove from queue") {
                        showMoreMenu = false
                        currentSong?.let { viewModel.removeFromQueue(it) }
                    }
                    MenuItemRow(icon = Icons.AutoMirrored.Filled.QueueMusic, title = "Queue") {
                        showMoreMenu = false
                        isQueueView = true
                    }
                    MenuItemRow(icon = Icons.Default.Album, title = "Go to album") {
                        showMoreMenu = false
                        viewModel.openCurrentAlbum()
                        onBack()
                    }
                }
            }
        }

        // Full lyrics use the same timestamp selection as the artwork preview.
        if (showFullLyricsSheet) {
            ModalBottomSheet(
                onDismissRequest = { showFullLyricsSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = MaterialTheme.colorScheme.surface,
                scrimColor = Color.Black.copy(alpha = 0.6f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.88f)
                        .padding(horizontal = 24.dp)
                        .navigationBarsPadding()
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Lyrics", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text(
                                currentSong?.title.orEmpty(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box {
                            IconButton(onClick = { showLyricsTools = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Lyrics options")
                            }
                            DropdownMenu(expanded = showLyricsTools, onDismissRequest = { showLyricsTools = false }) {
                                DropdownMenuItem(
                                    text = { Text("Import / correct lyrics") },
                                    onClick = {
                                        showLyricsTools = false
                                        importLyricsLauncher.launch(arrayOf("*/*"))
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Lyrics timing") },
                                    enabled = hasSyncedLyrics,
                                    onClick = {
                                        showLyricsTools = false
                                        showLyricsOffsetDialog = true
                                    }
                                )
                                if (lyricsDocument?.source == "Manual lyrics") {
                                    DropdownMenuItem(
                                        text = { Text("Remove manual lyrics") },
                                        onClick = {
                                            showLyricsTools = false
                                            viewModel.removeLyricsOverride()
                                        }
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { showFullLyricsSheet = false }) {
                            Icon(Icons.Default.Close, contentDescription = "Close lyrics")
                        }
                    }
                    if (lyricsList.isNotEmpty()) {
                        val timingLabel = when (lyricsDocument?.mode) {
                            LyricsMode.WORD_SYNC -> "Word-synced karaoke"
                            LyricsMode.LINE_SYNC -> "Synced to playback"
                            else -> "Not time-synced"
                        }
                        val scriptLabel = if (lyricsDocument?.romanized == true) " · Romanized" else ""
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = timingLabel + scriptLabel,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            if (hasSyncedLyrics && !lyricsFollowPlayback) {
                                TextButton(
                                    onClick = { lyricsFollowPlayback = true },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text("Jump to current", fontSize = 12.sp)
                                }
                            }
                        }
                        if (hasSyncedLyrics) {
                            Text(
                                text = "Offset " + if (lyricsOffsetMs >= 0L) "+" + lyricsOffsetMs + " ms · later" else lyricsOffsetMs.toString() + " ms · earlier",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                        if (lyricsDocument?.copyright?.isNotBlank() == true) {
                            Text(
                                lyricsDocument.copyright,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 12.dp)
                            )
                        }
                        LazyColumn(
                            state = lyricsListState,
                            contentPadding = PaddingValues(top = 16.dp, bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        ) {
                            itemsIndexed(lyricsList, key = { idx, line -> line.stableId.ifBlank { idx.toString() } }) { idx, line ->
                                val isCurrentLine = idx in activeLyricIndices
                                KaraokeLineText(
                                    line = line,
                                    positionMs = currentPosition,
                                    userOffsetMs = lyricsOffsetMs,
                                    fontSize = if (line.isInstrumental) 14.sp else 22.sp,
                                    lineHeight = if (line.isInstrumental) 22.sp else 32.sp,
                                    fontWeight = if (line.isInstrumental) FontWeight.Medium else FontWeight.Bold,
                                    inactiveColor = when {
                                        !hasSyncedLyrics -> MaterialTheme.colorScheme.onSurface
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    activeColor = MaterialTheme.colorScheme.primary,
                                    activeLine = isCurrentLine,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    nextLineStartMs = lyricsList.getOrNull(idx + 1)?.timeMs,
                                    onSeek = if (hasSyncedLyrics && !line.isInstrumental) ({ position -> viewModel.seekTo(position) }) else null
                                )
                            }
                            if (lyricsDocument?.sourceProvider != "local" && lyricsDocument?.source?.isNotBlank() == true) {
                                item {
                                    Text(
                                        lyricsDocument.source,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 24.dp)
                                            .clickable(enabled = lyricsDocument.sourceUrl.isNotBlank()) {
                                                uriHandler.openUri(lyricsDocument.sourceUrl)
                                            }
                                    )
                                }
                            }
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (lyricsState.status == LyricsStatus.LOADING) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.height(16.dp))
                                }
                                if (lyricsState.status == LyricsStatus.NO_NETWORK) {
                                    Icon(
                                        imageVector = Icons.Default.WifiOff,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                }
                                Text(
                                    text = when {
                                        lyricsDocument?.isInstrumental == true -> "This track is instrumental."
                                        lyricsState.status == LyricsStatus.LOADING -> "Finding lyrics…"
                                        lyricsState.status == LyricsStatus.NO_NETWORK -> "You are offline\nConnect to the internet to load lyrics for this song."
                                        lyricsState.status == LyricsStatus.RATE_LIMITED -> "Lyrics lookup is temporarily rate-limited. Try again later."
                                        lyricsState.status == LyricsStatus.PROVIDER_UNAVAILABLE -> "The lyrics provider is temporarily unavailable."
                                        lyricsState.status == LyricsStatus.PARSE_FAILED -> "The lyrics response could not be read."
                                        lyricsState.status == LyricsStatus.POLICY_UNAVAILABLE -> "This lyrics source is unavailable under its current usage policy."
                                        lyricsState.status == LyricsStatus.ERROR -> "Couldn't load lyrics. Check your connection and try again."
                                        else -> "Lyrics aren't available for this track yet."
                                    },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                if (lyricsState.status != LyricsStatus.LOADING && lyricsDocument?.isInstrumental != true) {
                                    TextButton(onClick = { viewModel.retryLyrics() }, modifier = Modifier.padding(top = 12.dp)) {
                                        Text("Try again")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showLyricsOffsetDialog) {
            AlertDialog(
                onDismissRequest = { showLyricsOffsetDialog = false },
                title = { Text("Lyrics timing") },
                text = {
                    Column {
                        Text("Lyrics ahead of the voice? Choose Later. If they appear after the voice, choose Earlier.")
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            "Saved for this song · " + String.format(Locale.US, "%+.1f s", lyricsOffsetMs / 1000.0),
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            TextButton(onClick = { viewModel.adjustLyricsOffset(-500L) }) { Text("Earlier 0.5 s") }
                            TextButton(onClick = { viewModel.adjustLyricsOffset(500L) }) { Text("Later 0.5 s") }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            TextButton(onClick = { viewModel.adjustLyricsOffset(-1000L) }) { Text("Earlier 1 s") }
                            TextButton(onClick = { viewModel.adjustLyricsOffset(1000L) }) { Text("Later 1 s") }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            TextButton(onClick = { viewModel.adjustLyricsOffset(-100L) }) { Text("Earlier 0.1 s") }
                            TextButton(onClick = { viewModel.adjustLyricsOffset(100L) }) { Text("Later 0.1 s") }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showLyricsOffsetDialog = false }) { Text("Done") }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.resetLyricsOffset() }) { Text("Reset") }
                }
            )
        }

        // Equalizer Sheet
        if (showEqualizer) {
            EqualizerSheet(
                viewModel = viewModel,
                onDismiss = { showEqualizer = false }
            )
        }

        // Playback Speed Selector Dialog
        if (showSpeedDialog) {
            AlertDialog(
                onDismissRequest = { showSpeedDialog = false },
                title = { Text("Playback speed", fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { speed ->
                            val isSelected = playbackSpeed == speed
                            TextButton(
                                onClick = {
                                    viewModel.setPlaybackSpeed(speed)
                                    showSpeedDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (speed == 1.0f) "1.0x (Normal)" else "${speed}x",
                                    fontSize = 16.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSpeedDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showSleepTimerDialog) {
            ModalBottomSheet(
                onDismissRequest = { showSleepTimerDialog = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    item {
                        Text(
                            "Sleep timer",
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 24.dp)
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    }
                    items(listOf(5, 10, 15, 30, 45, 60)) { minutes ->
                        Text(
                            text = if (minutes == 60) "1 hour" else "$minutes minutes",
                            fontSize = 16.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setSleepTimer(minutes)
                                    showSleepTimerDialog = false
                                }
                                .padding(horizontal = 24.dp, vertical = 18.dp)
                        )
                    }
                    item {
                        Text(
                            "End of track",
                            fontSize = 16.sp,
                            color = if (sleepTimerTracks > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().clickable {
                                viewModel.setSleepTimerTracks(1)
                                showSleepTimerDialog = false
                            }.padding(horizontal = 24.dp, vertical = 18.dp)
                        )
                    }
                    if (sleepTimerMillis > 0 || sleepTimerTracks > 0) {
                        item {
                            Text(
                                "Turn off timer",
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    viewModel.cancelSleepTimer()
                                    showSleepTimerDialog = false
                                }.padding(horizontal = 24.dp, vertical = 18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Add To Playlist Dialog
        if (showAddToPlaylistDialog) {
            AlertDialog(
                onDismissRequest = { showAddToPlaylistDialog = false },
                title = { Text("Add to Playlist") },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        if (playlists.isEmpty()) {
                            Text("No custom playlists created yet.")
                        } else {
                            playlists.forEach { p ->
                                TextButton(
                                    onClick = {
                                        currentSong?.let { song ->
                                            viewModel.addSongToPlaylist(song.id.toString(), p.id)
                                        }
                                        showAddToPlaylistDialog = false
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(p.name, fontSize = 16.sp)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showAddToPlaylistDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun ModeToggleButton(
    active: Boolean,
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (active) primary.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp)
        )
        if (active) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 5.dp)
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(primary)
            )
        }
    }
}

@Composable
fun AnimatedAlbumArtwork(
    song: Song?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var imageLoadFailed by remember(song?.id) { mutableStateOf(false) }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        if (song != null && song.albumArtUri.isNotBlank() && !imageLoadFailed) {
            val imageRequest = remember(song.albumArtUri, context) {
                ImageRequest.Builder(context)
                    .data(song.albumArtUri)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = "Album Artwork",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onError = { imageLoadFailed = true }
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.surfaceVariant,
                                MaterialTheme.colorScheme.surface
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(96.dp)
                )
            }
        }
    }
}

@Composable
fun QueueItemCard(
    song: Song,
    isPlayingCurrent: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isPlayingCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                if (song.albumArtUri.isNotBlank()) {
                    AsyncImage(
                        model = song.albumArtUri,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        imageVector = if (isPlayingCurrent) Icons.Default.GraphicEq else Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    fontSize = 14.sp,
                    fontWeight = if (isPlayingCurrent) FontWeight.Bold else FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = song.artist,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }

            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Remove",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun MenuItemRow(
    icon: ImageVector,
    title: String,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
