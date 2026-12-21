package com.spotyme.player;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Small in-memory artwork loader with URL tagging to avoid recycled-view mixups. */
public final class ArtworkLoader {
    private static final ExecutorService IO = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int CACHE_KB = (int) (Runtime.getRuntime().maxMemory() / 1024 / 12);
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(CACHE_KB) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount() / 1024;
        }
    };

    private ArtworkLoader() {}

    public static void load(String url, ImageView target) {
        if (url == null || url.trim().isEmpty()) return;
        target.setTag(url);
        Bitmap cached = CACHE.get(url);
        if (cached != null) {
            target.setImageBitmap(cached);
            return;
        }
        IO.execute(() -> {
            HttpURLConnection connection = null;
            Bitmap bitmap = null;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setConnectTimeout(7000);
                connection.setReadTimeout(9000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "Spotyme-Android/2.0");
                connection.connect();
                if (connection.getResponseCode() == 200) {
                    try (java.io.InputStream stream = connection.getInputStream()) {
                        bitmap = BitmapFactory.decodeStream(stream);
                    }
                }
                if (bitmap != null) CACHE.put(url, bitmap);
            } catch (Exception ignored) {
            } finally {
                if (connection != null) connection.disconnect();
            }
            Bitmap result = bitmap;
            if (result != null) MAIN.post(() -> {
                if (url.equals(target.getTag())) target.setImageBitmap(result);
            });
        });
    }
}
