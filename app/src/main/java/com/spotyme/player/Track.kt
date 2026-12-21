package com.spotyme.player

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import android.net.Uri

data class Track(val id: Long, val title: String, val artist: String, val album: String, val duration: Long, val uri: Uri, val folder: String, val dateAdded: Long, val albumArtUri: Uri? = null)

object MusicLibrary {
    fun read(context: Context): List<Track> {
        val result = mutableListOf<Track>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.ALBUM_ID
        )
        val sort = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, sort
        )?.use { cursor ->
            val id = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val title = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artist = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val album = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val duration = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val data = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val dateAdded = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val albumId = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            while (cursor.moveToNext()) {
                val mediaId = cursor.getLong(id)
                result += Track(mediaId, cursor.getString(title) ?: "Unknown title",
                    cursor.getString(artist)?.takeUnless { it == "<unknown>" } ?: "Unknown artist",
                    cursor.getString(album) ?: "Unknown album",
                    cursor.getLong(duration),
                    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId),
                    (cursor.getString(data) ?: "").substringBeforeLast("/", "Music"),
                    cursor.getLong(dateAdded),
                    ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), cursor.getLong(albumId)))
            }
        }
        return result
    }
}
