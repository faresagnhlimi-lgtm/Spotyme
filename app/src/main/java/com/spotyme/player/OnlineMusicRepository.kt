package com.spotyme.player

import android.net.Uri
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object OnlineMusicRepository {
    fun search(query: String): List<Track> {
        if (query.isBlank()) return emptyList()
        val term = URLEncoder.encode(query, "UTF-8")
        val connection = (URL("https://itunes.apple.com/search?term=$term&entity=song&limit=25").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val results = json.optJSONArray("results") ?: return emptyList()
            buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val preview = item.optString("previewUrl")
                    val id = item.optLong("trackId")
                    if (preview.isBlank() || id <= 0L) continue
                    add(Track(
                        id = -id,
                        title = item.optString("trackName", "Unknown title"),
                        artist = item.optString("artistName", "Unknown artist"),
                        album = item.optString("collectionName", "Single"),
                        duration = item.optLong("trackTimeMillis"),
                        uri = Uri.parse(preview),
                        folder = "Online preview",
                        dateAdded = System.currentTimeMillis() / 1000L,
                        albumArtUri = item.optString("artworkUrl100").takeIf { it.isNotBlank() }?.let(Uri::parse)
                    ))
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
