package com.aroet.arousik.model

enum class AudioCategory(val displayName: String, val iconEmoji: String) {
    MUSIC("Music", "🎵"),
    PODCAST("Podcast", "🎙️"),
    VOICE_RECORDING("Voice Note", "🎙️"),
    AUDIOBOOK("Audiobook", "📚"),
    OTHER("Audio", "🎧")
}

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val duration: Long,
    val data: String,
    val albumId: Long,
    val albumArtUri: String,
    var isFavorite: Boolean = false,
    var playCount: Int = 0,
    val category: AudioCategory = AudioCategory.MUSIC,
    val dateAdded: Long = 0L
) {
    val folderPath: String
        get() = if (data.contains('/')) data.substringBeforeLast('/') else "Internal"

    val folderName: String
        get() = if (folderPath.contains('/')) folderPath.substringAfterLast('/') else folderPath
}
