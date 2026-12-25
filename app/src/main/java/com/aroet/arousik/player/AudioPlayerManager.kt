package com.aroet.arousik.player

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.PlaybackException
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import com.aroet.arousik.MainActivity
import com.aroet.arousik.model.Song
import com.aroet.arousik.service.ArousikMusicService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

@OptIn(UnstableApi::class)
@SuppressLint("StaticFieldLeak")
class AudioPlayerManager private constructor(private val context: Context) {

    companion object {
        @Volatile
        private var INSTANCE: AudioPlayerManager? = null

        fun getInstance(context: Context): AudioPlayerManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AudioPlayerManager(context.applicationContext).also { INSTANCE = it }
            }
        }

        var mediaSession: MediaSession? = null
            private set
    }

    val equalizerManager = EqualizerManager()

    private val player: ExoPlayer = ExoPlayer.Builder(context)
        .setHandleAudioBecomingNoisy(true)
        .build().apply {
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()
        setAudioAttributes(audioAttributes, true)
    }

    private val scope = CoroutineScope(Dispatchers.Main + Job())

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _currentSong = MutableStateFlow<Song?>(null)
    val currentSong: StateFlow<Song?> = _currentSong.asStateFlow()

    private val _currentPosition = MutableStateFlow(0L)
    val currentPosition: StateFlow<Long> = _currentPosition.asStateFlow()

    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration.asStateFlow()

    var onSongCompletionListener: (() -> Unit)? = null
    var onSkipToNext: (() -> Unit)? = null
    var onSkipToPrevious: (() -> Unit)? = null
    var onPlaybackReady: (() -> Unit)? = null
    var onPlaybackError: (() -> Unit)? = null

    /**
     * The player only holds the current song, so by default media3 hides Next/Previous in the
     * notification and lock screen. This wrapper exposes them and routes them to the app's queue.
     */
    private inner class QueueAwarePlayer(wrapped: Player) : ForwardingPlayer(wrapped) {
        override fun getAvailableCommands(): Player.Commands =
            super.getAvailableCommands().buildUpon()
                .add(Player.COMMAND_SEEK_TO_NEXT)
                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .build()

        override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)
        override fun hasNextMediaItem(): Boolean = true
        override fun hasPreviousMediaItem(): Boolean = true
        override fun seekToNext() { onSkipToNext?.invoke() }
        override fun seekToNextMediaItem() { onSkipToNext?.invoke() }
        override fun seekToPrevious() { onSkipToPrevious?.invoke() }
        override fun seekToPreviousMediaItem() { onSkipToPrevious?.invoke() }
    }

    private var updateJob: Job? = null

    init {
        try {
            val intent = Intent(context, MainActivity::class.java)
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            mediaSession?.release()
            mediaSession = MediaSession.Builder(context, QueueAwarePlayer(player))
                .setSessionActivity(pendingIntent)
                .build()
        } catch (e: Exception) {
            e.printStackTrace()
        }

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                _currentPosition.value = player.currentPosition.coerceAtLeast(0L)
                _isPlaying.value = playing
                if (playing) {
                    startPositionUpdates()
                } else {
                    stopPositionUpdates()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                _isPlaying.value = false
                stopPositionUpdates()
                onPlaybackError?.invoke()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                _currentPosition.value = newPosition.positionMs.coerceAtLeast(0L)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    onPlaybackReady?.invoke()
                    _duration.value = player.duration.coerceAtLeast(0L)
                    if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                        equalizerManager.initAudioEffects(player.audioSessionId)
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    _isPlaying.value = false
                    stopPositionUpdates()
                    onSongCompletionListener?.invoke()
                }
            }
        })
    }

    private fun resolveUri(song: Song): Uri? = when {
        song.id > 0L -> ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id)
        song.data.isNotBlank() && File(song.data).exists() -> Uri.fromFile(File(song.data))
        else -> null
    }

    fun playSong(song: Song) {
        _currentPosition.value = 0L
        _duration.value = song.duration.coerceAtLeast(0L)
        _currentSong.value = song
        val uri: Uri? = resolveUri(song)

        if (uri != null) {
            try {
                val serviceIntent = Intent(context, ArousikMusicService::class.java)
                try {
                    androidx.core.content.ContextCompat.startForegroundService(context, serviceIntent)
                } catch (e: Exception) {
                    e.printStackTrace()
                }

                player.stop()

                val artworkUri = if (song.albumArtUri.isNotBlank()) {
                    try { Uri.parse(song.albumArtUri) } catch (_: Exception) { null }
                } else null

                val mediaMetadata = MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.artist)
                    .setAlbumTitle(song.album)
                    .setArtworkUri(artworkUri)
                    .build()

                val mediaItem = MediaItem.Builder()
                    .setUri(uri)
                    .setMediaMetadata(mediaMetadata)
                    .build()

                player.setMediaItem(mediaItem)
                player.prepare()
                player.playWhenReady = true
                player.play()
                if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                    equalizerManager.initAudioEffects(player.audioSessionId)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun setCurrentSongWithoutPlaying(song: Song) {
        _currentPosition.value = 0L
        _duration.value = song.duration.coerceAtLeast(0L)
        _currentSong.value = song
        val uri: Uri? = resolveUri(song)

        if (uri != null) {
            try {
                val artworkUri = if (song.albumArtUri.isNotBlank()) {
                    try { Uri.parse(song.albumArtUri) } catch (_: Exception) { null }
                } else null

                val mediaMetadata = MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.artist)
                    .setAlbumTitle(song.album)
                    .setArtworkUri(artworkUri)
                    .build()

                val mediaItem = MediaItem.Builder()
                    .setUri(uri)
                    .setMediaMetadata(mediaMetadata)
                    .build()

                player.setMediaItem(mediaItem)
                player.prepare()
                player.playWhenReady = false
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun pause() {
        player.pause()
    }

    fun resume() {
        if (_currentSong.value != null && (player.mediaItemCount == 0 || player.playbackState == Player.STATE_IDLE)) {
            playSong(_currentSong.value!!)
            return
        }
        try {
            val serviceIntent = Intent(context, ArousikMusicService::class.java)
            try {
                androidx.core.content.ContextCompat.startForegroundService(context, serviceIntent)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0)
        }
        player.playWhenReady = true
        player.play()
    }

    fun togglePlayPause() {
        if (player.isPlaying) {
            pause()
        } else {
            resume()
        }
    }

    fun seekTo(positionMs: Long) {
        player.seekTo(positionMs)
        _currentPosition.value = positionMs
    }

    fun setPlaybackSpeed(speed: Float) {
        try {
            val param = PlaybackParameters(speed)
            player.playbackParameters = param
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun setVolume(volume: Float) {
        try {
            player.volume = volume.coerceIn(0f, 1f)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun startPositionUpdates() {
        updateJob?.cancel()
        updateJob = scope.launch {
            while (isActive) {
                if (player.isPlaying) {
                    _currentPosition.value = player.currentPosition.coerceAtLeast(0L)
                    _duration.value = player.duration.coerceAtLeast(0L)
                }
                delay(100)
            }
        }
    }

    private fun stopPositionUpdates() {
        updateJob?.cancel()
    }

    fun release() {
        updateJob?.cancel()
        equalizerManager.release()
        mediaSession?.release()
        mediaSession = null
        player.release()
    }
}
