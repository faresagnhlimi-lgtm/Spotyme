package com.spotyme.player;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Online discovery metadata and preview lookup.
 * Preview URLs are short samples supplied by the catalog provider; this client
 * deliberately does not download or save copyrighted audio files.
 */
public final class OnlineCatalogClient {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private OnlineCatalogClient() {}

    public static final class Result {
        public final String title, artist, album, artworkUrl, previewUrl, pageUrl;
        public Result(String title, String artist, String album, String artworkUrl, String previewUrl, String pageUrl) {
            this.title = title; this.artist = artist; this.album = album;
            this.artworkUrl = artworkUrl; this.previewUrl = previewUrl; this.pageUrl = pageUrl;
        }
    }

    public interface Callback {
        void onSuccess(List<Result> results);
        void onError(String message);
    }

    public static void search(String query, Callback callback) {
        if (query == null || query.trim().isEmpty()) {
            callback.onSuccess(new ArrayList<>());
            return;
        }
        IO.execute(() -> {
            HttpURLConnection connection = null;
            try {
                String endpoint = "https://itunes.apple.com/search?media=music&entity=song&limit=30&term="
                        + Uri.encode(query.trim());
                connection = (HttpURLConnection) new URL(endpoint).openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(12000);
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("User-Agent", "Spotyme-Android/2.0");
                int status = connection.getResponseCode();
                if (status < 200 || status >= 300) throw new IllegalStateException("Catalog request failed (" + status + ")");
                StringBuilder body = new StringBuilder();
                try (InputStream stream = connection.getInputStream();
                     BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) body.append(line);
                }
                JSONObject root = new JSONObject(body.toString());
                JSONArray rows = root.optJSONArray("results");
                ArrayList<Result> results = new ArrayList<>();
                if (rows != null) for (int i = 0; i < rows.length(); i++) {
                    JSONObject item = rows.optJSONObject(i);
                    if (item == null) continue;
                    String title = item.optString("trackName", "");
                    String artist = item.optString("artistName", "");
                    if (title.isEmpty()) continue;
                    results.add(new Result(title, artist, item.optString("collectionName", ""),
                            item.optString("artworkUrl100", "").replace("100x100bb", "600x600bb"),
                            item.optString("previewUrl", ""), item.optString("trackViewUrl", "")));
                }
                callback.onSuccess(results);
            } catch (Exception error) {
                callback.onError(error.getMessage() == null ? "Unable to search online catalog." : error.getMessage());
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }
}
