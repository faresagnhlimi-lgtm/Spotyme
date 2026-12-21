package com.spotyme.player;

import android.net.Uri;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Fetches lyric text from LRCLIB; it does not store or redistribute lyric files. */
public final class LyricsClient {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private LyricsClient() {}

    public interface Callback {
        void onLyrics(String lyrics);
        void onError(String message);
    }

    public static void lookup(String artist, String title, Callback callback) {
        IO.execute(() -> {
            HttpURLConnection connection = null;
            try {
                String query = "https://lrclib.net/api/get?artist_name=" + Uri.encode(artist == null ? "" : artist)
                        + "&track_name=" + Uri.encode(title == null ? "" : title);
                connection = (HttpURLConnection) new URL(query).openConnection();
                connection.setConnectTimeout(9000);
                connection.setReadTimeout(10000);
                connection.setRequestProperty("User-Agent", "Spotyme/2.0 (Android music player)");
                int code = connection.getResponseCode();
                if (code == 404) throw new IllegalStateException("Lyrics are not available for this track.");
                if (code < 200 || code >= 300) throw new IllegalStateException("Lyrics service unavailable (" + code + ").");
                StringBuilder body = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) body.append(line);
                }
                JSONObject json = new JSONObject(body.toString());
                String lyrics = json.optString("syncedLyrics", "");
                if (lyrics.isEmpty()) lyrics = json.optString("plainLyrics", "");
                if (lyrics.trim().isEmpty()) throw new IllegalStateException("Lyrics are not available for this track.");
                callback.onLyrics(lyrics);
            } catch (Exception error) {
                callback.onError(error.getMessage() == null ? "Unable to load lyrics." : error.getMessage());
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }
}
