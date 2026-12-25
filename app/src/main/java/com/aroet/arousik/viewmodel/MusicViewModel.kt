package com.aroet.arousik.viewmodel

import android.app.Application
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aroet.arousik.data.LyricsState
import com.aroet.arousik.data.LyricsStatus
import com.aroet.arousik.data.LyricsProvider
import kotlinx.coroutines.CancellationException
import com.aroet.arousik.data.LyricsHelper
import com.aroet.arousik.data.MusicRepository
import com.aroet.arousik.data.PreferencesManager
import com.aroet.arousik.model.Playlist
import com.aroet.arousik.model.Song
import com.aroet.arousik.player.AudioPlayerManager
import com.aroet.arousik.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

enum class LibraryTab {
    ALL_AUDIO, MUSIC, FAVORITES, PLAYLISTS, ALBUMS, ARTISTS, FOLDERS
}

class MusicViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = MusicRepository(application)
    private val prefs = PreferencesManager(application)
    val audioPlayer = AudioPlayerManager.getInstance(application)

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _allLoadedSongs = MutableStateFlow<List<Song>>(emptyList())
    private val _trashedSongIds = MutableStateFlow<Set<String>>(prefs.getTrashedSongIds())
    val trashedSongIds: StateFlow<Set<String>> = _trashedSongIds.asStateFlow()

    private val _trashedSongs = MutableStateFlow<List<Song>>(emptyList())
    val trashedSongs: StateFlow<List<Song>> = _trashedSongs.asStateFlow()

    private val _songs = MutableStateFlow<List<Song>>(emptyList())
    val songs: StateFlow<List<Song>> = _songs.asStateFlow()

    private val _playbackQueue = MutableStateFlow<List<Song>>(emptyList())
    val playbackQueue: StateFlow<List<Song>> = _playbackQueue.asStateFlow()

    val currentSong: StateFlow<Song?> = audioPlayer.currentSong

    val isPlaying: StateFlow<Boolean> = audioPlayer.isPlaying
    val currentPosition: StateFlow<Long> = audioPlayer.currentPosition
    val currentDuration: StateFlow<Long> = audioPlayer.duration

    private val _lyricsState = MutableStateFlow(LyricsState())
    val lyricsState: StateFlow<LyricsState> = _lyricsState.asStateFlow()
    private val _lyricsOffsetMs = MutableStateFlow(0L)
    val lyricsOffsetMs: StateFlow<Long> = _lyricsOffsetMs.asStateFlow()

    fun adjustLyricsOffset(deltaMs: Long) {
        val song = currentSong.value ?: return
        val next = (prefs.getLyricsOffset(song.id) + deltaMs).coerceIn(
            -com.aroet.arousik.data.LyricsText.MAX_USER_OFFSET_MS,
            com.aroet.arousik.data.LyricsText.MAX_USER_OFFSET_MS
        )
        prefs.saveLyricsOffset(song.id, next)
        _lyricsOffsetMs.value = next
    }

    fun resetLyricsOffset() {
        val song = currentSong.value ?: return
        prefs.saveLyricsOffset(song.id, 0L)
        _lyricsOffsetMs.value = 0L
    }

    fun importLyricsOverride(uri: Uri) {
        val song = currentSong.value ?: return
        viewModelScope.launch {
            _lyricsState.value = LyricsState(LyricsStatus.LOADING)
            try {
                val document = LyricsHelper.importManualOverride(song, uri, getApplication())
                if (currentSong.value?.id == song.id) {
                    _lyricsState.value = LyricsState(
                        if (document == null) LyricsStatus.NOT_FOUND else LyricsStatus.READY,
                        document,
                        if (document == null) "The selected file did not contain usable lyrics." else ""
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (currentSong.value?.id == song.id) {
                    _lyricsState.value = LyricsState(LyricsStatus.PARSE_FAILED, message = e.message.orEmpty())
                }
            }
        }
    }

    fun removeLyricsOverride() {
        val song = currentSong.value ?: return
        LyricsHelper.removeManualOverride(song, getApplication())
        loadLyricsForSong(song, forceRefresh = true)
    }

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isShuffle = MutableStateFlow(prefs.isShuffleEnabled())
    val isShuffle: StateFlow<Boolean> = _isShuffle.asStateFlow()
    private val shuffleQueue = mutableListOf<Long>()

    private val _repeatMode = MutableStateFlow(prefs.getRepeatMode()) // 0: Off, 1: All, 2: One
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    private val _selectedTab = MutableStateFlow(LibraryTab.ALL_AUDIO)
    val selectedTab: StateFlow<LibraryTab> = _selectedTab.asStateFlow()

    private val _selectedCategoryFilter = MutableStateFlow<String?>(null)
    val selectedCategoryFilter: StateFlow<String?> = _selectedCategoryFilter.asStateFlow()

    // Sleep Timer (Time-based & Track-count based)
    private val _sleepTimerMillis = MutableStateFlow(0L)
    val sleepTimerMillis: StateFlow<Long> = _sleepTimerMillis.asStateFlow()
    private var countDownTimer: CountDownTimer? = null

    private val _sleepTimerTracks = MutableStateFlow(0)
    val sleepTimerTracks: StateFlow<Int> = _sleepTimerTracks.asStateFlow()

    // Playback Speed
    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    // Custom Playlists
    private val _playlists = MutableStateFlow<List<Playlist>>(prefs.getPlaylists())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    // Equalizer
    private val _eqPreset = MutableStateFlow("Normal")
    val eqPreset: StateFlow<String> = _eqPreset.asStateFlow()

    private val _bassBoostLevel = MutableStateFlow(50)
    val bassBoostLevel: StateFlow<Int> = _bassBoostLevel.asStateFlow()

    private val _virtualizerLevel = MutableStateFlow(30)
    val virtualizerLevel: StateFlow<Int> = _virtualizerLevel.asStateFlow()

    // App Theme
    private val _appTheme = MutableStateFlow(AppTheme.fromKey(prefs.getAppTheme()))
    val appTheme: StateFlow<AppTheme> = _appTheme.asStateFlow()

    private var mediaObserver: ContentObserver? = null
    private var lyricsLoadJob: Job? = null

    private var consecutivePlaybackErrors = 0
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastLibraryRefreshAt = 0L

    init {
        audioPlayer.onSongCompletionListener = { handleSongCompletion() }
        // Lock-screen / notification / headset next & previous buttons use the same queue as the app.
        audioPlayer.onSkipToNext = { nextSong() }
        audioPlayer.onSkipToPrevious = { prevSong() }
        audioPlayer.onPlaybackReady = { consecutivePlaybackErrors = 0 }
        audioPlayer.onPlaybackError = { handlePlaybackError() }
        registerContentObserver()
        registerNetworkCallback()
    }

    fun isOnline(): Boolean {
        return try {
            val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (e: Exception) {
            true
        }
    }

    // When the connection comes back, quietly retry lyrics that failed only because we were offline.
    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        try {
            val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    Handler(Looper.getMainLooper()).post {
                        if (_lyricsState.value.status == LyricsStatus.NO_NETWORK) retryLyrics()
                    }
                }
            }
            cm.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun handlePlaybackError() {
        consecutivePlaybackErrors++
        val queueSize = _playbackQueue.value.size
        if (consecutivePlaybackErrors <= 3 && queueSize > 1) {
            android.widget.Toast.makeText(
                getApplication(), "Can't play this file, skipping", android.widget.Toast.LENGTH_SHORT
            ).show()
            nextSong()
        } else {
            android.widget.Toast.makeText(
                getApplication(), "This file can't be played", android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    /** Re-scan when the app comes back to the foreground, at most every few seconds. */
    fun refreshLibraryIfStale() {
        val now = System.currentTimeMillis()
        if (now - lastLibraryRefreshAt > 5_000L && !_isLoading.value) loadSongs()
    }

    private var scanDebounceJob: Job? = null

    private fun registerContentObserver() {
        if (mediaObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                super.onChange(selfChange, uri)
                // Debounce re-scanning when audio files are added, downloaded, or modified
                scanDebounceJob?.cancel()
                scanDebounceJob = viewModelScope.launch {
                    delay(300)
                    loadSongs()
                }
            }
        }
        try {
            val contentResolver = getApplication<Application>().contentResolver
            contentResolver.registerContentObserver(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    contentResolver.registerContentObserver(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        true,
                        observer
                    )
                } catch (ignored: Exception) {}
            }
            mediaObserver = observer
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onCleared() {
        super.onCleared()
        networkCallback?.let {
            try {
                (getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
                    ?.unregisterNetworkCallback(it)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        networkCallback = null
        mediaObserver?.let {
            try {
                getApplication<Application>().contentResolver.unregisterContentObserver(it)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private var loadJob: Job? = null

    fun loadSongs() {
        // Only the newest scan may publish results, so overlapping scans can't overwrite each other.
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            lastLibraryRefreshAt = System.currentTimeMillis()
            _isLoading.value = true
            try {
                val tagOverrides = prefs.getSongTagOverrides()
                val favoriteIds = prefs.getFavoriteIds()
                // The repository already skips missing/empty files off the main thread.
                val list = repository.getLocalSongs().map { song ->
                    val edited = tagOverrides[song.id]
                    val base = if (edited != null) {
                        song.copy(
                            title = edited.first.ifBlank { song.title },
                            artist = edited.second.ifBlank { song.artist },
                            album = edited.third.ifBlank { song.album }
                        )
                    } else song
                    if (favoriteIds.contains(base.id.toString())) base.copy(isFavorite = true) else base
                }

                _allLoadedSongs.value = list
                updateActiveAndTrashedSongs()

                val activeList = _songs.value
                // Keep the queue in sync with the library (new songs, removed songs) without
                // interrupting what is playing.
                val activeIds = activeList.mapTo(mutableSetOf()) { it.id }
                _playbackQueue.value = if (_playbackQueue.value.isEmpty()) {
                    activeList
                } else {
                    val kept = _playbackQueue.value.filter { it.id in activeIds }
                    kept.ifEmpty { activeList }
                }
                if (activeList.isNotEmpty() && audioPlayer.currentSong.value == null) {
                    playSong(activeList.first(), autoPlay = false)
                }
            } finally {
                if (loadJob == coroutineContext[Job]) _isLoading.value = false
            }
        }
    }

    private fun updateActiveAndTrashedSongs() {
        val currentTrashed = _trashedSongIds.value
        val all = _allLoadedSongs.value
        _songs.value = all.filter { !currentTrashed.contains(it.id.toString()) }
        _trashedSongs.value = all.filter { currentTrashed.contains(it.id.toString()) }
    }

    fun playSongFromList(song: Song, queue: List<Song>) {
        val activeIds = _songs.value.mapTo(mutableSetOf()) { it.id }
        val orderedQueue = queue.distinctBy { it.id }.filter { it.id in activeIds }.toMutableList()
        if (orderedQueue.none { it.id == song.id }) orderedQueue.add(0, song)
        _playbackQueue.value = orderedQueue
        shuffleQueue.clear()
        if (_isShuffle.value) {
            shuffleQueue.addAll(orderedQueue.filterNot { it.id == song.id }.shuffled().map { it.id })
        }
        playSong(song)
    }

    fun playSong(song: Song, autoPlay: Boolean = true) {
        song.playCount++
        _lyricsOffsetMs.value = prefs.getLyricsOffset(song.id)
        prefs.saveRecentlyPlayedId(song.id.toString())
        if (_isShuffle.value) shuffleQueue.remove(song.id)

        if (autoPlay) {
            audioPlayer.playSong(song)
            audioPlayer.setPlaybackSpeed(_playbackSpeed.value)
        } else {
            audioPlayer.setCurrentSongWithoutPlaying(song)
        }
        loadLyricsForSong(song)
    }

    private fun loadLyricsForSong(song: Song, forceRefresh: Boolean = false) {
        lyricsLoadJob?.cancel()
        _lyricsState.value = LyricsState(LyricsStatus.LOADING)
        lyricsLoadJob = viewModelScope.launch {
            try {
                val document = LyricsHelper.load(song, getApplication(), forceRefresh, LyricsProvider.AUTOMATIC)
                if (currentSong.value?.id != song.id) return@launch
                _lyricsState.value = LyricsState(
                    if (document == null) LyricsStatus.NOT_FOUND else LyricsStatus.READY,
                    document,
                    if (document == null) "Lyrics not found for this recording." else ""
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (currentSong.value?.id == song.id) {
                    Log.w("ArousikLyrics", "Lyrics lookup failed for media ${song.id}", e)
                    val issue = (e as? com.aroet.arousik.data.LyricsFailure)?.issue
                    val status = when (issue) {
                        com.aroet.arousik.data.LyricsIssue.NO_NETWORK ->
                            if (isOnline()) LyricsStatus.PROVIDER_UNAVAILABLE else LyricsStatus.NO_NETWORK
                        com.aroet.arousik.data.LyricsIssue.RATE_LIMITED -> LyricsStatus.RATE_LIMITED
                        com.aroet.arousik.data.LyricsIssue.PROVIDER_UNAVAILABLE -> LyricsStatus.PROVIDER_UNAVAILABLE
                        com.aroet.arousik.data.LyricsIssue.PARSE_FAILED -> LyricsStatus.PARSE_FAILED
                        com.aroet.arousik.data.LyricsIssue.POLICY_UNAVAILABLE -> LyricsStatus.POLICY_UNAVAILABLE
                        else -> LyricsStatus.ERROR
                    }
                    _lyricsState.value = LyricsState(status, message = e.message.orEmpty())
                }
            }
        }
    }

    fun retryLyrics() {
        currentSong.value?.let { loadLyricsForSong(it, forceRefresh = true) }
    }

    fun playNext(song: Song) {
        val currentList = _playbackQueue.value.toMutableList()
        val current = currentSong.value
        if (current == null) {
            playSong(song)
            return
        }
        currentList.remove(song)
        val currentIndex = currentList.indexOf(current)
        if (currentIndex != -1 && currentIndex + 1 <= currentList.size) {
            currentList.add(currentIndex + 1, song)
        } else {
            currentList.add(song)
        }
        _playbackQueue.value = currentList
    }

    fun removeFromQueue(song: Song) {
        val oldQueue = _playbackQueue.value
        val oldIndex = oldQueue.indexOfFirst { it.id == song.id }
        val remaining = oldQueue.filterNot { it.id == song.id }
        _playbackQueue.value = remaining
        shuffleQueue.remove(song.id)
        if (currentSong.value?.id == song.id) {
            val next = remaining.getOrNull(oldIndex.coerceAtLeast(0)) ?: remaining.firstOrNull()
            if (next != null) playSong(next) else audioPlayer.pause()
        }
    }

    fun openCurrentAlbum() {
        val album = currentSong.value?.album ?: return
        setLibraryTab(LibraryTab.ALBUMS)
        setCategoryFilter(album)
    }

    fun togglePlayPause() {
        audioPlayer.togglePlayPause()
    }

    fun seekTo(positionMs: Long) {
        audioPlayer.seekTo(positionMs)
    }

    fun nextSong() {
        val currentList = _playbackQueue.value
        if (currentList.isEmpty()) return

        val nextSong = if (_isShuffle.value) {
            takeShuffledSong(allowRefill = true)
        } else {
            val index = currentList.indexOfFirst { it.id == currentSong.value?.id }
            val nextIndex = if (index in 0 until currentList.lastIndex) index + 1 else 0
            currentList[nextIndex]
        }
        nextSong?.let { playSong(it) }
    }

    private fun takeShuffledSong(allowRefill: Boolean): Song? {
        val activeSongs = _playbackQueue.value
        if (activeSongs.isEmpty()) return null
        val activeIds = activeSongs.mapTo(mutableSetOf()) { it.id }
        shuffleQueue.removeAll { it !in activeIds }

        if (shuffleQueue.isEmpty() && allowRefill) {
            val currentId = currentSong.value?.id
            val nextIds = activeSongs.filterNot { it.id == currentId }.shuffled().map { it.id }
            shuffleQueue.addAll(if (nextIds.isNotEmpty()) nextIds else activeSongs.map { it.id })
        }

        while (shuffleQueue.isNotEmpty()) {
            val nextId = shuffleQueue.removeAt(0)
            activeSongs.firstOrNull { it.id == nextId }?.let { return it }
        }
        return null
    }

    private fun handleSongCompletion() {
        if (_sleepTimerTracks.value > 0) {
            _sleepTimerTracks.value -= 1
            if (_sleepTimerTracks.value <= 0) {
                _sleepTimerTracks.value = 0
                audioPlayer.pause()
                return
            }
        }

        val current = currentSong.value ?: return
        if (_repeatMode.value == 2) {
            audioPlayer.seekTo(0L)
            audioPlayer.resume()
            return
        }

        val next = if (_isShuffle.value) {
            takeShuffledSong(allowRefill = _repeatMode.value == 1)
        } else {
            val activeSongs = _playbackQueue.value
            val index = activeSongs.indexOfFirst { it.id == current.id }
            when {
                index >= 0 && index < activeSongs.lastIndex -> activeSongs[index + 1]
                _repeatMode.value == 1 -> activeSongs.firstOrNull()
                else -> null
            }
        }

        if (next != null) playSong(next) else audioPlayer.pause()
    }

    fun prevSong() {
        val currentList = _playbackQueue.value
        val current = currentSong.value
        if (currentList.isEmpty()) return
        // Standard player behaviour: first tap restarts the song, a second tap goes back.
        if (current != null && audioPlayer.currentPosition.value > 3_000L) {
            audioPlayer.seekTo(0L)
            return
        }
        val index = currentList.indexOfFirst { it.id == current?.id }
        val prevIndex = if (index > 0) index - 1 else currentList.size - 1
        playSong(currentList[prevIndex])
    }

    fun toggleFavorite(song: Song) {
        val savedSong = _allLoadedSongs.value.firstOrNull { it.id == song.id } ?: song
        val isFavorite = !savedSong.isFavorite
        val updatedSongs = _allLoadedSongs.value.map { current ->
            if (current.id == song.id) current.copy(isFavorite = isFavorite) else current
        }
        _allLoadedSongs.value = updatedSongs
        updateActiveAndTrashedSongs()
        prefs.saveFavoriteIds(
            updatedSongs.filter { it.isFavorite }.map { it.id.toString() }.toSet()
        )
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun toggleShuffle() {
        val enabled = !_isShuffle.value
        _isShuffle.value = enabled
        prefs.saveShuffleEnabled(enabled)
        shuffleQueue.clear()
        if (enabled) {
            val currentId = currentSong.value?.id
            shuffleQueue.addAll(
                _playbackQueue.value.filterNot { it.id == currentId }.shuffled().map { it.id }
            )
        }
    }

    fun cycleRepeatMode() {
        _repeatMode.value = (repeatMode.value + 1) % 3
        prefs.saveRepeatMode(_repeatMode.value)
    }

    fun setLibraryTab(tab: LibraryTab) {
        _selectedTab.value = tab
        _selectedCategoryFilter.value = null
    }

    fun setCategoryFilter(filter: String?) {
        _selectedCategoryFilter.value = filter
    }

    // Custom Playlists
    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        val newPlaylist = Playlist(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            songIds = emptyList()
        )
        val updated = _playlists.value.toMutableList().apply { add(newPlaylist) }
        _playlists.value = updated
        prefs.savePlaylists(updated)
    }

    fun deletePlaylist(playlistId: String) {
        val updated = _playlists.value.filter { it.id != playlistId }
        _playlists.value = updated
        prefs.savePlaylists(updated)
    }

    fun addSongToPlaylist(songId: String, playlistId: String) {
        val updated = _playlists.value.map { playlist ->
            if (playlist.id == playlistId) {
                if (!playlist.songIds.contains(songId)) {
                    playlist.copy(songIds = playlist.songIds + songId)
                } else playlist
            } else playlist
        }
        _playlists.value = updated
        prefs.savePlaylists(updated)
    }

    fun removeSongFromPlaylist(songId: String, playlistId: String) {
        val updated = _playlists.value.map { playlist ->
            if (playlist.id == playlistId) {
                playlist.copy(songIds = playlist.songIds.filter { it != songId })
            } else playlist
        }
        _playlists.value = updated
        prefs.savePlaylists(updated)
    }

    // Move songs to Recycle Bin (Trash)
    fun moveToRecycleBin(songsToTrash: List<Song>) {
        viewModelScope.launch {
            val updatedTrashed = _trashedSongIds.value.toMutableSet()
            val trashIdsSet = songsToTrash.map { it.id.toString() }.toSet()
            updatedTrashed.addAll(trashIdsSet)

            _trashedSongIds.value = updatedTrashed
            prefs.saveTrashedSongIds(updatedTrashed)

            updateActiveAndTrashedSongs()

            if (currentSong.value?.let { trashIdsSet.contains(it.id.toString()) } == true) {
                val activeList = _songs.value
                if (activeList.isNotEmpty()) {
                    playSong(activeList.first())
                } else {
                    audioPlayer.pause()
                }
            }
        }
    }

    // Restore songs from Recycle Bin
    fun restoreFromRecycleBin(songsToRestore: List<Song>) {
        viewModelScope.launch {
            val updatedTrashed = _trashedSongIds.value.toMutableSet()
            val restoreIdsSet = songsToRestore.map { it.id.toString() }.toSet()
            updatedTrashed.removeAll(restoreIdsSet)

            _trashedSongIds.value = updatedTrashed
            prefs.saveTrashedSongIds(updatedTrashed)

            updateActiveAndTrashedSongs()
        }
    }

    // Restore ALL songs from Recycle Bin
    fun restoreAllFromRecycleBin() {
        viewModelScope.launch {
            _trashedSongIds.value = emptySet()
            prefs.saveTrashedSongIds(emptySet())
            updateActiveAndTrashedSongs()
        }
    }



    fun deleteSongsBatchPermanently(songsToDelete: List<Song>, context: Context) {
        viewModelScope.launch {
            val deleteIdsSet = songsToDelete.map { it.id.toString() }.toSet()
            val deleteLongIds = songsToDelete.map { it.id }.toSet()

            for (song in songsToDelete) {
                try {
                    if (song.data.isNotBlank()) {
                        val file = File(song.data)
                        if (file.exists()) {
                            file.delete()
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                try {
                    if (song.id > 10L) {
                        val contentUri = ContentUris.withAppendedId(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            song.id
                        )
                        context.contentResolver.delete(contentUri, null, null)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            val updatedTrashed = _trashedSongIds.value.toMutableSet()
            updatedTrashed.removeAll(deleteIdsSet)
            _trashedSongIds.value = updatedTrashed
            prefs.saveTrashedSongIds(updatedTrashed)

            _allLoadedSongs.value = _allLoadedSongs.value.filter { !deleteLongIds.contains(it.id) }
            updateActiveAndTrashedSongs()

            if (currentSong.value?.let { deleteLongIds.contains(it.id) } == true) {
                val activeList = _songs.value
                if (activeList.isNotEmpty()) {
                    playSong(activeList.first())
                } else {
                    audioPlayer.pause()
                }
            }
        }
    }

    fun onPermanentDeleteSuccess(songsToDelete: List<Song>) {
        viewModelScope.launch {
            val deleteIdsSet = songsToDelete.map { it.id.toString() }.toSet()
            val deleteLongIds = songsToDelete.map { it.id }.toSet()

            val updatedTrashed = _trashedSongIds.value.toMutableSet()
            updatedTrashed.removeAll(deleteIdsSet)
            _trashedSongIds.value = updatedTrashed
            prefs.saveTrashedSongIds(updatedTrashed)

            _allLoadedSongs.value = _allLoadedSongs.value.filter { !deleteLongIds.contains(it.id) }
            updateActiveAndTrashedSongs()

            if (currentSong.value?.let { deleteLongIds.contains(it.id) } == true) {
                val activeList = _songs.value
                if (activeList.isNotEmpty()) {
                    playSong(activeList.first())
                } else {
                    audioPlayer.pause()
                }
            }
        }
    }


    fun setSleepTimer(minutes: Int) {
        countDownTimer?.cancel()
        _sleepTimerTracks.value = 0
        audioPlayer.setVolume(1.0f)
        if (minutes <= 0) {
            _sleepTimerMillis.value = 0L
            return
        }
        val millis = minutes * 60 * 1000L
        _sleepTimerMillis.value = millis
        countDownTimer = object : CountDownTimer(millis, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                _sleepTimerMillis.value = millisUntilFinished
                if (millisUntilFinished < 30000L) {
                    val fadeVolume = (millisUntilFinished.toFloat() / 30000f).coerceIn(0f, 1f)
                    audioPlayer.setVolume(fadeVolume)
                } else {
                    audioPlayer.setVolume(1.0f)
                }
            }

            override fun onFinish() {
                _sleepTimerMillis.value = 0L
                audioPlayer.pause()
                audioPlayer.setVolume(1.0f)
            }
        }.start()
    }

    fun setSleepTimerTracks(count: Int) {
        countDownTimer?.cancel()
        _sleepTimerMillis.value = 0L
        _sleepTimerTracks.value = count.coerceAtLeast(0)
        audioPlayer.setVolume(1.0f)
    }

    fun cancelSleepTimer() {
        countDownTimer?.cancel()
        _sleepTimerMillis.value = 0L
        _sleepTimerTracks.value = 0
        audioPlayer.setVolume(1.0f)
    }

    // Volume Boost / Loudness Gain
    private val _loudnessGain = MutableStateFlow(0)
    val loudnessGain: StateFlow<Int> = _loudnessGain.asStateFlow()

    fun setLoudnessGain(level: Int) {
        _loudnessGain.value = level
        audioPlayer.equalizerManager.setLoudnessGain(level * 10)
    }


    fun setPlaybackSpeed(speed: Float) {
        _playbackSpeed.value = speed
        audioPlayer.setPlaybackSpeed(speed)
    }

    private val _isEqEnabled = MutableStateFlow(true)
    val isEqEnabled: StateFlow<Boolean> = _isEqEnabled.asStateFlow()

    fun toggleEqEnabled() {
        val newState = !_isEqEnabled.value
        _isEqEnabled.value = newState
        audioPlayer.equalizerManager.setEnabled(newState)
    }

    fun setEqPreset(preset: String) {
        _eqPreset.value = preset
        val presets = audioPlayer.equalizerManager.getPresets()
        val index = presets.indexOfFirst { it.equals(preset, ignoreCase = true) }
        if (index != -1) {
            audioPlayer.equalizerManager.usePreset(index.toShort())
        }
    }

    fun setBassBoost(level: Int) {
        _bassBoostLevel.value = level
        audioPlayer.equalizerManager.setBassBoostStrength(level)
    }

    fun setVirtualizer(level: Int) {
        _virtualizerLevel.value = level
        audioPlayer.equalizerManager.setVirtualizerStrength(level)
    }

    fun setEqBandLevel(band: Short, levelMilliBel: Short) {
        _eqPreset.value = "Custom"
        audioPlayer.equalizerManager.setBandLevel(band, levelMilliBel)
    }

    fun setAppTheme(theme: AppTheme) {
        _appTheme.value = theme
        prefs.saveAppTheme(theme.key)
    }

    fun updateSongMetadata(songId: Long, newTitle: String, newArtist: String, newAlbum: String) {
        val old = _allLoadedSongs.value.firstOrNull { it.id == songId } ?: return
        val title = newTitle.trim().ifBlank { old.title }
        val artist = newArtist.trim().ifBlank { old.artist }
        val album = newAlbum.trim().ifBlank { old.album }
        prefs.saveSongTagOverride(songId, title, artist, album)
        _allLoadedSongs.value = _allLoadedSongs.value.map {
            if (it.id == songId) it.copy(title = title, artist = artist, album = album) else it
        }
        updateActiveAndTrashedSongs()
        _playbackQueue.value = _playbackQueue.value.map {
            if (it.id == songId) it.copy(title = title, artist = artist, album = album) else it
        }
    }
}
