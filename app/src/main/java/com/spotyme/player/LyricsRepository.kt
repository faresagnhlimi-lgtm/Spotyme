package com.spotyme.player

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject

object LyricsRepository {
    fun fetch(track: Track): String? {
        val artist = URLEncoder.encode(track.artist, "UTF-8")
        val title = URLEncoder.encode(track.title, "UTF-8")
        val connection = (URL("https://api.lyrics.ovh/v1/$artist/$title").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 7000
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            JSONObject(body).optString("lyrics").takeIf { it.isNotBlank() && it != "null" }
        } finally {
            connection.disconnect()
        }
    }
}
