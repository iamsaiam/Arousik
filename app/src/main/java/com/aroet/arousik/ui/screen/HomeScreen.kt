package com.aroet.arousik.ui.screen

import android.app.Activity
import android.content.ContentUris
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.aroet.arousik.model.AudioCategory
import com.aroet.arousik.model.Playlist
import com.aroet.arousik.model.Song
import androidx.activity.compose.BackHandler
import com.aroet.arousik.ui.components.EqualizerSheet
import com.aroet.arousik.ui.components.NativeAdViewComposable
import com.aroet.arousik.ui.components.RecycleBinSheet
import com.aroet.arousik.ui.theme.ArousikTheme
import com.aroet.arousik.ui.theme.LocalArousikTokens
import com.aroet.arousik.viewmodel.LibraryTab
import com.aroet.arousik.viewmodel.MusicViewModel
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: MusicViewModel,
    hasAudioPermission: Boolean,
    onRequestPermission: () -> Unit,
    onSongClick: (Song, List<Song>) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalArousikTokens.current

    val isLoading by viewModel.isLoading.collectAsState()
    val songs by viewModel.songs.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val selectedTab by viewModel.selectedTab.collectAsState()
    val selectedFilter by viewModel.selectedCategoryFilter.collectAsState()
    val sleepTimerMillis by viewModel.sleepTimerMillis.collectAsState()
    val sleepTimerTracks by viewModel.sleepTimerTracks.collectAsState()
    val currentSong by viewModel.currentSong.collectAsState()
    val currentAppTheme by viewModel.appTheme.collectAsState()
    var isSearchActive by rememberSaveable { mutableStateOf(searchQuery.isNotEmpty()) }
    val searchFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var playlistToDelete by remember { mutableStateOf<Playlist?>(null) }
    var newPlaylistName by remember { mutableStateOf("") }

    var pendingPermanentDeleteSongs by remember { mutableStateOf<List<Song>?>(null) }

    val deleteIntentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            pendingPermanentDeleteSongs?.let { songs ->
                viewModel.onPermanentDeleteSuccess(songs)
                pendingPermanentDeleteSongs = null
            }
        }
    }

    fun executePermanentStorageDelete(songsToDelete: List<Song>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && songsToDelete.isNotEmpty()) {
            val uris = songsToDelete.map { song ->
                ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id)
            }
            try {
                val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, uris)
                pendingPermanentDeleteSongs = songsToDelete
                deleteIntentLauncher.launch(
                    IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                )
            } catch (e: Exception) {
                viewModel.deleteSongsBatchPermanently(songsToDelete, context)
            }
        } else {
            viewModel.deleteSongsBatchPermanently(songsToDelete, context)
        }
    }

    val trashedSongs by viewModel.trashedSongs.collectAsState()
    var showRecycleBinSheet by remember { mutableStateOf(false) }
    var showSettingsScreen by remember { mutableStateOf(false) }
    var showEqualizerSheet by remember { mutableStateOf(false) }

    BackHandler(enabled = showSettingsScreen) {
        showSettingsScreen = false
    }
    BackHandler(enabled = isSearchActive && !showSettingsScreen) {
        viewModel.setSearchQuery("")
        isSearchActive = false
        focusManager.clearFocus()
    }
    LaunchedEffect(isSearchActive) {
        if (isSearchActive) searchFocusRequester.requestFocus()
    }

    var selectedSongForMenu by remember { mutableStateOf<Song?>(null) }
    var songToDeletePermanently by remember { mutableStateOf<Song?>(null) }

    // Multi-Select State
    var selectedSongIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    val isSelectionMode = selectedSongIds.isNotEmpty()

    val tabFilteredSongs = remember(songs, selectedTab, selectedFilter, playlists) {
        when (selectedTab) {
            LibraryTab.ALL_AUDIO -> songs
            LibraryTab.MUSIC -> songs.filter { it.category == AudioCategory.MUSIC }
            LibraryTab.FAVORITES -> songs.filter { it.isFavorite }
            LibraryTab.PLAYLISTS -> {
                if (selectedFilter != null) {
                    val target = playlists.find { it.name == selectedFilter }
                    val songIds = target?.songIds ?: emptyList()
                    songs.filter { songIds.contains(it.id.toString()) }
                } else songs
            }
            LibraryTab.ALBUMS -> if (selectedFilter != null) songs.filter { it.album == selectedFilter } else songs
            LibraryTab.ARTISTS -> if (selectedFilter != null) songs.filter { it.artist == selectedFilter } else songs
            LibraryTab.FOLDERS -> if (selectedFilter != null) songs.filter { it.folderName == selectedFilter } else songs
        }
    }

    val isShowingCategoryOverview = selectedFilter == null && when (selectedTab) {
        LibraryTab.PLAYLISTS, LibraryTab.ALBUMS, LibraryTab.ARTISTS, LibraryTab.FOLDERS -> true
        else -> false
    }
    // The library scan already returns newest files first, so new songs appear at the top automatically.
    val finalSongs = remember(tabFilteredSongs, searchQuery) {
        if (searchQuery.isBlank()) tabFilteredSongs
        else tabFilteredSongs.filter {
            it.title.contains(searchQuery, true) ||
            it.artist.contains(searchQuery, true) ||
            it.album.contains(searchQuery, true) ||
            it.folderName.contains(searchQuery, true)
        }
    }

    val albums = remember(songs) { songs.map { it.album }.distinct().sortedBy { it.lowercase(Locale.ROOT) } }
    val artists = remember(songs) { songs.map { it.artist }.distinct().sortedBy { it.lowercase(Locale.ROOT) } }
    val folders = remember(songs) { songs.map { it.folderName }.distinct().sortedBy { it.lowercase(Locale.ROOT) } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        tokens.backgroundGradientStart,
                        tokens.surface1,
                        tokens.backgroundGradientEnd
                    )
                )
            )
    ) {
        // Sticky Multi-Select Action Bar
        AnimatedVisibility(
            visible = isSelectionMode,
            enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .zIndex(10f)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = tokens.surface2,
                border = BorderStroke(1.dp, tokens.outline.copy(alpha = 0.4f)),
                tonalElevation = 8.dp,
                shadowElevation = 10.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selectedSongIds = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = "Close Selection", tint = tokens.textPrimary)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${selectedSongIds.size} Selected",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = tokens.primaryLight
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            selectedSongIds = if (selectedSongIds.size == finalSongs.size) emptySet() else finalSongs.map { it.id }.toSet()
                        }) {
                            Icon(
                                imageVector = if (selectedSongIds.size == finalSongs.size) Icons.Default.Deselect else Icons.Default.SelectAll,
                                contentDescription = "Select All",
                                tint = tokens.primaryLight,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (selectedSongIds.size == finalSongs.size) "Deselect" else "Select All",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.primaryLight
                            )
                        }

                        Spacer(modifier = Modifier.width(4.dp))

                        IconButton(
                            onClick = { showBatchDeleteDialog = true },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(tokens.error.copy(alpha = 0.2f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteForever,
                                contentDescription = "Delete Selected",
                                tint = tokens.error,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = isLoading,
            onRefresh = { viewModel.loadSongs() },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                contentPadding = PaddingValues(top = if (isSelectionMode) 76.dp else 8.dp, bottom = 120.dp)
            ) {
            // Header: only track count + offline library, search opens in place
            item {
                if (!isSelectionMode) {
                    if (isSearchActive) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = {
                                viewModel.setSearchQuery("")
                                isSearchActive = false
                                focusManager.clearFocus()
                            }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Close search",
                                    tint = tokens.textPrimary
                                )
                            }
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { viewModel.setSearchQuery(it) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 52.dp)
                                    .focusRequester(searchFocusRequester),
                                placeholder = {
                                    Text("Search songs, artists, albums", fontSize = 14.sp, color = tokens.textMuted)
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = "Clear",
                                                tint = tokens.textSecondary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(26.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = tokens.primary.copy(alpha = 0.6f),
                                    unfocusedBorderColor = Color.Transparent,
                                    focusedContainerColor = tokens.surface2,
                                    unfocusedContainerColor = tokens.surface2,
                                    focusedTextColor = tokens.textPrimary,
                                    unfocusedTextColor = tokens.textPrimary,
                                    cursorColor = tokens.primary
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                                singleLine = true
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (songs.isEmpty() && isLoading) "Scanning…"
                                else "${songs.size} ${if (songs.size == 1) "track" else "tracks"}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Normal,
                                fontFamily = FontFamily.SansSerif,
                                color = tokens.primaryLight
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { isSearchActive = true }) {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = "Search",
                                        tint = tokens.textPrimary,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                IconButton(onClick = { showSettingsScreen = true }) {
                                    BadgedBox(
                                        badge = {
                                            if (trashedSongs.isNotEmpty()) {
                                                Badge { Text("${trashedSongs.size}") }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Settings,
                                            contentDescription = "Settings",
                                            tint = tokens.textPrimary,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            // Sleep Timer Active Banner
            if (sleepTimerMillis > 0 || sleepTimerTracks > 0) {
                item {
                    val timerText = if (sleepTimerMillis > 0) {
                        val minutesLeft = ((sleepTimerMillis / 1000) / 60).toInt()
                        val secondsLeft = ((sleepTimerMillis / 1000) % 60).toInt()
                        "Sleep Timer: ${String.format(Locale.getDefault(), "%02d:%02d", minutesLeft, secondsLeft)}"
                    } else {
                        "Sleep Mode: Stops after $sleepTimerTracks Track(s)"
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 16.dp),
                        colors = CardDefaults.cardColors(containerColor = tokens.surface2),
                        border = BorderStroke(1.dp, tokens.outline.copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Timer, contentDescription = null, tint = tokens.primaryLight)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = timerText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = tokens.primaryLight
                                )
                            }
                            TextButton(onClick = { viewModel.cancelSleepTimer() }) {
                                Text("Cancel", color = tokens.accentRose)
                            }
                        }
                    }
                }
            }

            // Category Rectangular Tabs
            item {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val tabs = listOf(
                        LibraryTab.ALL_AUDIO to "All",
                        LibraryTab.FAVORITES to "Favorites",
                        LibraryTab.PLAYLISTS to "Playlists (${playlists.size})",
                        LibraryTab.ALBUMS to "Albums",
                        LibraryTab.ARTISTS to "Artists",
                        LibraryTab.FOLDERS to "Folders"
                    )
                    items(tabs) { (tab, label) ->
                        val isSelected = selectedTab == tab
                        Surface(
                            onClick = { viewModel.setLibraryTab(tab) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) tokens.primary else tokens.surface2,
                            border = if (isSelected) null else BorderStroke(1.dp, tokens.outline.copy(alpha = 0.45f)),
                            modifier = Modifier.height(36.dp)
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) tokens.background else tokens.textSecondary
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            // Active Category Filter Indicator
            if (selectedFilter != null) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Filter: $selectedFilter",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = tokens.primaryLight
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        IconButton(
                            onClick = { viewModel.setCategoryFilter(null) },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Clear Filter", tint = tokens.accentRose)
                        }
                    }
                }
            }

            // Render PLAYLISTS
            if (selectedTab == LibraryTab.PLAYLISTS && selectedFilter == null) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("My Playlists (${playlists.size})", modifier = Modifier.padding(horizontal = 16.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                        TextButton(onClick = { showCreatePlaylistDialog = true }) {
                            Text("+ New Playlist", fontWeight = FontWeight.Bold, color = tokens.primaryLight)
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
                items(playlists, key = { it.id }) { playlist ->
                    CategoryItemCard(
                        title = playlist.name,
                        subtitle = "${playlist.songIds.size} Audios",
                        icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                        onClick = { viewModel.setCategoryFilter(playlist.name) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                        onDelete = { playlistToDelete = playlist }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
            // Render ALBUMS
            else if (selectedTab == LibraryTab.ALBUMS && selectedFilter == null) {
                item {
                    Text("Albums (${albums.size})", modifier = Modifier.padding(horizontal = 16.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                    Spacer(modifier = Modifier.height(12.dp))
                }
                items(albums, key = { it }) { albumName ->
                    CategoryItemCard(
                        title = albumName,
                        subtitle = "${songs.count { it.album == albumName }} Audios",
                        icon = Icons.Default.Album,
                        onClick = { viewModel.setCategoryFilter(albumName) },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
            // Render ARTISTS
            else if (selectedTab == LibraryTab.ARTISTS && selectedFilter == null) {
                item {
                    Text("Artists (${artists.size})", modifier = Modifier.padding(horizontal = 16.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                    Spacer(modifier = Modifier.height(12.dp))
                }
                items(artists, key = { it }) { artistName ->
                    CategoryItemCard(
                        title = artistName,
                        subtitle = "${songs.count { it.artist == artistName }} Audio Tracks",
                        icon = Icons.Default.Person,
                        onClick = { viewModel.setCategoryFilter(artistName) },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
            // Render FOLDERS
            else if (selectedTab == LibraryTab.FOLDERS && selectedFilter == null) {
                item {
                    Text("Folders (${folders.size})", modifier = Modifier.padding(horizontal = 16.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                    Spacer(modifier = Modifier.height(12.dp))
                }
                items(folders, key = { it }) { folderName ->
                    CategoryItemCard(
                        title = folderName,
                        subtitle = "${songs.count { it.folderName == folderName }} Local Audios",
                        icon = Icons.Default.Folder,
                        onClick = { viewModel.setCategoryFilter(folderName) },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
            else if (finalSongs.isEmpty() && isLoading) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(vertical = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = tokens.primary,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Scanning your music library…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textSecondary
                        )
                    }
                }
            }
            else if (finalSongs.isEmpty() && !isLoading) {
                item {
                    LibraryEmptyState(
                        hasAudioPermission = hasAudioPermission,
                        hasSongsInLibrary = songs.isNotEmpty(),
                        isSearch = searchQuery.isNotBlank(),
                        isFavorites = selectedTab == LibraryTab.FAVORITES,
                        onRequestPermission = onRequestPermission,
                        onRetry = { viewModel.loadSongs() },
                        onClearSearch = { viewModel.setSearchQuery("") }
                    )
                }
            } else {
                itemsIndexed(finalSongs, key = { _, song -> song.id }) { index, song ->
                    if (index > 0 && index % 10 == 0 && !isSelectionMode) {
                        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            NativeAdViewComposable()
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    val isSelected = selectedSongIds.contains(song.id)
                    SongItem(
                        song = song,
                        isPlayingCurrent = (song.id == currentSong?.id),
                        isSelectionMode = isSelectionMode,
                        isSelected = isSelected,
                        onClick = {
                            if (isSelectionMode) {
                                selectedSongIds = if (isSelected) selectedSongIds - song.id else selectedSongIds + song.id
                            } else {
                                onSongClick(song, finalSongs)
                            }
                        },
                        onLongClick = {
                            if (!isSelectionMode) {
                                selectedSongIds = setOf(song.id)
                            }
                        },
                        onFavoriteClick = { viewModel.toggleFavorite(song) },
                        onOptionsClick = if (!isSelectionMode) { { selectedSongForMenu = song } } else null
                    )
                }
            }
        }
    }

    // Dedicated Full-Screen Settings Screen
    AnimatedVisibility(
        visible = showSettingsScreen,
        enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
        exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
        modifier = Modifier.zIndex(20f)
    ) {
        SettingsScreen(
            trashedCount = trashedSongs.size,
            onBack = { showSettingsScreen = false },
            onOpenRecycleBin = { showRecycleBinSheet = true },
            onOpenEqualizer = { showEqualizerSheet = true },
            onRescanLibrary = { viewModel.loadSongs() },
            currentTheme = currentAppTheme,
            onThemeSelected = { viewModel.setAppTheme(it) }
        )
    }

    // Equalizer Sheet from Settings
    if (showEqualizerSheet) {
        EqualizerSheet(
            viewModel = viewModel,
            onDismiss = { showEqualizerSheet = false }
        )
    }

    // Create Playlist Dialog
    if (showCreatePlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            containerColor = tokens.surface2,
            title = { Text("Create New Playlist", color = tokens.textPrimary) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text("Playlist Name", color = tokens.textSecondary) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = tokens.primary,
                        unfocusedBorderColor = tokens.outline,
                        focusedTextColor = tokens.textPrimary,
                        unfocusedTextColor = tokens.textPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPlaylistName.isNotBlank()) {
                            viewModel.createPlaylist(newPlaylistName)
                            newPlaylistName = ""
                            showCreatePlaylistDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.primary, contentColor = tokens.background)
                ) {
                    Text("Create", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) {
                    Text("Cancel", color = tokens.textSecondary)
                }
            }
        )
    }

    playlistToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { playlistToDelete = null },
            containerColor = tokens.surface2,
            title = { Text("Delete playlist?", color = tokens.textPrimary) },
            text = {
                Text(
                    "\"${target.name}\" will be removed. Your songs stay on your device.",
                    color = tokens.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deletePlaylist(target.id)
                    playlistToDelete = null
                }) { Text("Delete", color = tokens.error, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { playlistToDelete = null }) {
                    Text("Cancel", color = tokens.textSecondary)
                }
            }
        )
    }

    // Song Options BottomSheet
    if (selectedSongForMenu != null) {
        val targetSong = selectedSongForMenu!!
        SongOptionsMenuSheet(
            song = targetSong,
            playlists = playlists,
            onPlay = { onSongClick(targetSong, finalSongs) },
            onPlayNext = { viewModel.playNext(targetSong) },
            onToggleFavorite = { viewModel.toggleFavorite(targetSong) },
            onAddToPlaylist = { pId -> viewModel.addSongToPlaylist(targetSong.id.toString(), pId) },
            onEditTag = { title, artist, album -> viewModel.updateSongMetadata(targetSong.id, title, artist, album) },
            onDeletePermanently = {
                songToDeletePermanently = targetSong
                selectedSongForMenu = null
            },
            onDismiss = { selectedSongForMenu = null }
        )
    }

    // Single Item Deletion Options Dialog
    if (songToDeletePermanently != null) {
        val target = songToDeletePermanently!!
        DeleteOptionsDialog(
            itemCount = 1,
            itemTitle = target.title,
            onMoveToRecycleBin = {
                viewModel.moveToRecycleBin(listOf(target))
                songToDeletePermanently = null
            },
            onDeletePermanently = {
                executePermanentStorageDelete(listOf(target))
                songToDeletePermanently = null
            },
            onDismiss = { songToDeletePermanently = null }
        )
    }

    // Batch Multi-Select Deletion Options Dialog
    if (showBatchDeleteDialog) {
        val selectedSongs = songs.filter { selectedSongIds.contains(it.id) }
        DeleteOptionsDialog(
            itemCount = selectedSongs.size,
            onMoveToRecycleBin = {
                viewModel.moveToRecycleBin(selectedSongs)
                selectedSongIds = emptySet()
                showBatchDeleteDialog = false
            },
            onDeletePermanently = {
                executePermanentStorageDelete(selectedSongs)
                selectedSongIds = emptySet()
                showBatchDeleteDialog = false
            },
            onDismiss = { showBatchDeleteDialog = false }
        )
    }

    // Recycle Bin Bottom Sheet
    if (showRecycleBinSheet) {
        RecycleBinSheet(
            trashedSongs = trashedSongs,
            onRestoreSong = { song -> viewModel.restoreFromRecycleBin(listOf(song)) },
            onDeletePermanently = { song -> executePermanentStorageDelete(listOf(song)) },
            onRestoreAll = { viewModel.restoreAllFromRecycleBin() },
            onEmptyTrash = { executePermanentStorageDelete(trashedSongs) },
            onDismiss = { showRecycleBinSheet = false }
        )
    }
}
}

@Composable
private fun LibraryEmptyState(
    hasAudioPermission: Boolean,
    hasSongsInLibrary: Boolean,
    isSearch: Boolean,
    isFavorites: Boolean,
    onRequestPermission: () -> Unit,
    onRetry: () -> Unit,
    onClearSearch: () -> Unit
) {
    val tokens = LocalArousikTokens.current
    val needsPermission = !hasAudioPermission && !hasSongsInLibrary
    val title = when {
        isSearch -> "No matches found"
        needsPermission -> "Let Arousik find your music"
        isFavorites -> "No favorites yet"
        !hasSongsInLibrary -> "Your library is empty"
        else -> "Nothing here yet"
    }
    val description = when {
        isSearch -> "Try a different title, artist, album, or folder name."
        needsPermission -> "Allow audio access to build your offline music library."
        isFavorites -> "Tap the heart on any track to save it here."
        !hasSongsInLibrary -> "Add audio files to your device, then scan your library again."
        else -> "There are no tracks in this section yet."
    }
    val actionLabel = when {
        isSearch -> "Clear search"
        needsPermission -> "Allow audio access"
        else -> "Scan again"
    }
    val onAction = when {
        isSearch -> onClearSearch
        needsPermission -> onRequestPermission
        else -> onRetry
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(vertical = 24.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = tokens.surface2),
        border = BorderStroke(1.dp, tokens.outline.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(tokens.primary.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (needsPermission) Icons.Default.LibraryMusic else Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = tokens.primaryLight,
                    modifier = Modifier.size(32.dp)
                )
            }
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = tokens.textPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textSecondary,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = tokens.primary, contentColor = tokens.background)
            ) {
                Text(actionLabel, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongOptionsMenuSheet(
    song: Song,
    playlists: List<Playlist>,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: (String) -> Unit,
    onEditTag: (newTitle: String, newArtist: String, newAlbum: String) -> Unit,
    onDeletePermanently: () -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalArousikTokens.current
    var showAddToPlaylistSubmenu by remember { mutableStateOf(false) }
    var showAudioInfoDialog by remember { mutableStateOf(false) }
    var showEditTagDialog by remember { mutableStateOf(false) }

    var editTitleInput by remember(song) { mutableStateOf(song.title) }
    var editArtistInput by remember(song) { mutableStateOf(song.artist) }
    var editAlbumInput by remember(song) { mutableStateOf(song.album) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = tokens.surface1,
        scrimColor = Color.Black.copy(alpha = 0.65f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = tokens.primaryLight,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = tokens.textPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = "${song.artist} • ${song.album}",
                        fontSize = 12.sp,
                        color = tokens.textSecondary,
                        maxLines = 1
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp), color = tokens.outline.copy(alpha = 0.3f))

            ListItemOption(
                icon = Icons.Default.PlayArrow,
                title = "Play Now",
                onClick = onPlay
            )
            ListItemOption(
                icon = Icons.AutoMirrored.Filled.QueueMusic,
                title = "Play Next",
                onClick = onPlayNext
            )
            ListItemOption(
                icon = if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                title = if (song.isFavorite) "Remove from Favorites" else "Add to Favorites",
                onClick = onToggleFavorite
            )
            ListItemOption(
                icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                title = "Add to Playlist",
                onClick = { showAddToPlaylistSubmenu = true }
            )
            ListItemOption(
                icon = Icons.Default.Edit,
                title = "Edit Audio Tags / Details",
                onClick = { showEditTagDialog = true }
            )
            ListItemOption(
                icon = Icons.Default.Info,
                title = "Audio Details / Info",
                onClick = { showAudioInfoDialog = true }
            )
            ListItemOption(
                icon = Icons.Default.DeleteForever,
                title = "Delete Permanently from Device",
                textColor = tokens.error,
                iconColor = tokens.error,
                onClick = onDeletePermanently
            )

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showEditTagDialog) {
        AlertDialog(
            onDismissRequest = { showEditTagDialog = false },
            containerColor = tokens.surface2,
            title = { Text("Edit Audio Details", color = tokens.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editTitleInput,
                        onValueChange = { editTitleInput = it },
                        label = { Text("Song Title", color = tokens.textSecondary) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = tokens.primary,
                            unfocusedBorderColor = tokens.outline,
                            focusedTextColor = tokens.textPrimary,
                            unfocusedTextColor = tokens.textPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editArtistInput,
                        onValueChange = { editArtistInput = it },
                        label = { Text("Artist Name", color = tokens.textSecondary) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = tokens.primary,
                            unfocusedBorderColor = tokens.outline,
                            focusedTextColor = tokens.textPrimary,
                            unfocusedTextColor = tokens.textPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editAlbumInput,
                        onValueChange = { editAlbumInput = it },
                        label = { Text("Album Name", color = tokens.textSecondary) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = tokens.primary,
                            unfocusedBorderColor = tokens.outline,
                            focusedTextColor = tokens.textPrimary,
                            unfocusedTextColor = tokens.textPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onEditTag(editTitleInput, editArtistInput, editAlbumInput)
                        showEditTagDialog = false
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.primary, contentColor = tokens.background)
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditTagDialog = false }) {
                    Text("Cancel", color = tokens.textSecondary)
                }
            }
        )
    }

    if (showAddToPlaylistSubmenu) {
        AlertDialog(
            onDismissRequest = { showAddToPlaylistSubmenu = false },
            containerColor = tokens.surface2,
            title = { Text("Add to Playlist", color = tokens.textPrimary) },
            text = {
                Column {
                    if (playlists.isEmpty()) {
                        Text("No custom playlists created yet.", color = tokens.textSecondary)
                    } else {
                        playlists.forEach { p ->
                            TextButton(
                                onClick = {
                                    onAddToPlaylist(p.id)
                                    showAddToPlaylistSubmenu = false
                                    onDismiss()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(p.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = tokens.primaryLight)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddToPlaylistSubmenu = false }) {
                    Text("Cancel", color = tokens.textSecondary)
                }
            }
        )
    }

    if (showAudioInfoDialog) {
        AlertDialog(
            onDismissRequest = { showAudioInfoDialog = false },
            containerColor = tokens.surface2,
            title = { Text("Audio File Details", color = tokens.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Title: ${song.title}", fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                    Text("Artist: ${song.artist}", color = tokens.textSecondary)
                    Text("Album: ${song.album}", color = tokens.textSecondary)
                    Text("Category: ${song.category.displayName}", color = tokens.textSecondary)
                    Text("Folder: ${song.folderName}", color = tokens.textSecondary)
                    Text("Path: ${song.data}", color = tokens.textMuted)
                }
            },
            confirmButton = {
                TextButton(onClick = { showAudioInfoDialog = false }) {
                    Text("Close", color = tokens.primaryLight)
                }
            }
        )
    }
}

@Composable
fun ListItemOption(
    icon: ImageVector,
    title: String,
    textColor: Color = LocalArousikTokens.current.textPrimary,
    iconColor: Color = LocalArousikTokens.current.primaryLight,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(16.dp))
        Text(text = title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = textColor)
    }
}

@Composable
fun DeleteOptionsDialog(
    itemCount: Int,
    itemTitle: String? = null,
    onMoveToRecycleBin: () -> Unit,
    onDeletePermanently: () -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalArousikTokens.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface2,
        title = {
            Text(
                text = "Delete Audio Tracks 🗑️",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = tokens.textPrimary
            )
        },
        text = {
            Column {
                val description = if (itemCount == 1 && !itemTitle.isNullOrBlank()) {
                    "What would you like to do with \"$itemTitle\"?"
                } else {
                    "What would you like to do with $itemCount selected item(s)?"
                }
                Text(
                    text = description,
                    color = tokens.textSecondary,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        onMoveToRecycleBin()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.primary, contentColor = tokens.background)
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Move to Recycle Bin", fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = {
                        onDeletePermanently()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = tokens.error),
                    border = BorderStroke(1.dp, tokens.error.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Delete Permanently from Storage")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = tokens.textSecondary)
            }
        }
    )
}

@Composable
fun CategoryItemCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onDelete: (() -> Unit)? = null
) {
    val tokens = LocalArousikTokens.current

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = tokens.surface2)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tokens.primary.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = tokens.primaryLight)
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                Spacer(modifier = Modifier.height(2.dp))
                Text(text = subtitle, fontSize = 13.sp, color = tokens.textSecondary)
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Delete playlist",
                        tint = tokens.textMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = tokens.textMuted)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongItem(
    song: Song,
    isPlayingCurrent: Boolean,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onFavoriteClick: () -> Unit,
    onOptionsClick: (() -> Unit)? = null
) {
    val tokens = LocalArousikTokens.current
    val durationText = remember(song.duration) {
        val mins = (song.duration / 1000) / 60
        val secs = (song.duration / 1000) % 60
        String.format(Locale.getDefault(), "%02d:%02d", mins, secs)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(16.dp),
        color = when {
            isSelected -> tokens.primary.copy(alpha = 0.22f)
            isPlayingCurrent -> tokens.primary.copy(alpha = 0.13f)
            else -> Color.Transparent
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                Icon(
                    imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (isSelected) tokens.primary else tokens.textMuted,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
            }

            // Thumbnail Artwork
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(tokens.surface3),
                contentAlignment = Alignment.Center
            ) {
                var imageLoadFailed by remember(song.id) { mutableStateOf(false) }

                if (song.albumArtUri.isNotBlank() && !imageLoadFailed) {
                    val context = LocalContext.current
                    val imageRequest = remember(song.albumArtUri, context) {
                        ImageRequest.Builder(context)
                            .data(song.albumArtUri)
                            .crossfade(true)
                            .build()
                    }
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = "Album Art",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        onError = { imageLoadFailed = true }
                    )
                } else {
                    Icon(
                        imageVector = when {
                            isPlayingCurrent -> Icons.Default.GraphicEq
                            song.category == AudioCategory.PODCAST -> Icons.Default.Podcasts
                            song.category == AudioCategory.VOICE_RECORDING -> Icons.Default.Mic
                            else -> Icons.Default.MusicNote
                        },
                        contentDescription = "Music Placeholder",
                        tint = tokens.primaryLight,
                        modifier = Modifier.size(22.dp)
                    )
                }

                if (isPlayingCurrent) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(tokens.background.copy(alpha = 0.72f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = "Now Playing",
                            tint = tokens.primaryLight,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Details
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = song.title,
                    fontSize = 15.sp,
                    fontWeight = if (isPlayingCurrent || isSelected) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isPlayingCurrent) tokens.primaryLight else tokens.textPrimary,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(2.dp))
                val categoryPrefix = when (song.category) {
                    AudioCategory.PODCAST -> "Podcast"
                    AudioCategory.VOICE_RECORDING -> "Voice Note"
                    AudioCategory.AUDIOBOOK -> "Audiobook"
                    else -> null
                }
                val subtitleText = if (categoryPrefix != null) {
                    "$categoryPrefix • ${song.artist} • $durationText"
                } else {
                    "${song.artist} • $durationText"
                }
                Text(
                    text = subtitleText,
                    fontSize = 12.sp,
                    color = tokens.textSecondary,
                    maxLines = 1
                )
            }

            if (!isSelectionMode) {
                IconButton(
                    onClick = onFavoriteClick,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (song.isFavorite) tokens.accentRose else tokens.textMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (onOptionsClick != null) {
                    IconButton(
                        onClick = onOptionsClick,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Options",
                            tint = tokens.textMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun SongItemPreview() {
    ArousikTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            SongItem(
                song = Song(
                    id = 1L,
                    title = "Arousik Night Dream",
                    artist = "Aroet Beats",
                    album = "Arousik Sessions Vol. 1",
                    duration = 215000L,
                    data = "",
                    albumId = 1L,
                    albumArtUri = "",
                    isFavorite = true,
                    category = AudioCategory.MUSIC
                ),
                isPlayingCurrent = true,
                onClick = {},
                onFavoriteClick = {},
                onOptionsClick = {}
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
fun CategoryCardPreview() {
    ArousikTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            CategoryItemCard(
                title = "Arousik Sessions",
                subtitle = "12 Audios",
                icon = Icons.Default.Album,
                onClick = {}
            )
        }
    }
}
