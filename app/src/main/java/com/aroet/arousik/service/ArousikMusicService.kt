package com.aroet.arousik.service

import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.aroet.arousik.player.AudioPlayerManager

class ArousikMusicService : MediaSessionService() {

    override fun onCreate() {
        super.onCreate()
        AudioPlayerManager.mediaSession?.let { session ->
            addSession(session)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AudioPlayerManager.mediaSession?.let { session ->
            if (!sessions.contains(session)) {
                addSession(session)
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return AudioPlayerManager.mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        try {
            AudioPlayerManager.getInstance(applicationContext).pause()
            AudioPlayerManager.mediaSession?.player?.stop()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        AudioPlayerManager.mediaSession?.let { session ->
            removeSession(session)
        }
        super.onDestroy()
    }
}
