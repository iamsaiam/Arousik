package com.aroet.arousik.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.aroet.arousik.model.AudioCategory
import com.aroet.arousik.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class MusicRepository(private val context: Context) {

    suspend fun getLocalSongs(): List<Song> = withContext(Dispatchers.IO) {
        val songs = ArrayList<Song>(2000)
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.IS_PODCAST,
            MediaStore.Audio.Media.DATE_ADDED
        )

        val selection = "${MediaStore.Audio.Media.DURATION} >= 2000"
        // Newest files first, so freshly added songs always appear at the top of the library.
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC, ${MediaStore.Audio.Media.TITLE} ASC"

        try {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val albumIdColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val isPodcastColumn = cursor.getColumnIndex(MediaStore.Audio.Media.IS_PODCAST)
                val dateAddedColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)

                val baseUri = Uri.parse("content://media/external/audio/albumart")

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val title = cursor.getString(titleColumn) ?: "Unknown Title"
                    val artist = cursor.getString(artistColumn) ?: "Unknown Artist"
                    val album = cursor.getString(albumColumn) ?: "Unknown Album"
                    val duration = cursor.getLong(durationColumn)
                    val dateAdded = cursor.getLong(dateAddedColumn)
                    val data = cursor.getString(dataColumn) ?: ""
                    val albumId = cursor.getLong(albumIdColumn)
                    val isPodcast = if (isPodcastColumn != -1) cursor.getInt(isPodcastColumn) != 0 else false

                    // Skip songs whose files no longer exist or are 0-byte empty files
                    if (data.isNotBlank()) {
                        val file = File(data)
                        if (!file.exists() || file.length() <= 0L) {
                            continue
                        }
                    }

                    val albumArtUri = ContentUris.withAppendedId(baseUri, albumId).toString()
                    val category = detectCategory(data, title, artist, album, isPodcast)

                    songs.add(
                        Song(
                            id = id,
                            title = title,
                            artist = artist,
                            album = album,
                            duration = duration,
                            data = data,
                            albumId = albumId,
                            albumArtUri = albumArtUri,
                            category = category,
                            dateAdded = dateAdded
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        songs
    }

    private fun detectCategory(
        data: String,
        title: String,
        artist: String,
        album: String,
        isPodcast: Boolean
    ): AudioCategory {
        val lowerData = data.lowercase(Locale.ROOT)
        val lowerTitle = title.lowercase(Locale.ROOT)
        val lowerArtist = artist.lowercase(Locale.ROOT)
        val lowerAlbum = album.lowercase(Locale.ROOT)

        if (lowerData.contains("/call") || lowerData.contains("call_") || lowerData.contains("callrec") ||
            lowerData.contains("record") || lowerData.contains("voice") || lowerData.contains("sound_recorder") ||
            lowerData.contains("audiorecord") || lowerData.contains("whatsapp audio") || lowerData.contains("telegram audio") ||
            lowerTitle.startsWith("rec_") || lowerTitle.startsWith("voice_") || lowerTitle.startsWith("call_") ||
            lowerArtist.contains("recorder")
        ) {
            return AudioCategory.VOICE_RECORDING
        }

        if (isPodcast || lowerData.contains("podcast") || lowerAlbum.contains("podcast") ||
            lowerArtist.contains("podcast") || lowerTitle.contains("podcast")
        ) {
            return AudioCategory.PODCAST
        }

        if (lowerData.contains("audiobook") || lowerAlbum.contains("audiobook")) {
            return AudioCategory.AUDIOBOOK
        }

        return AudioCategory.MUSIC
    }
}
