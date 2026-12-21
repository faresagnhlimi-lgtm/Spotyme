package com.spotyme.player;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Small persistent playlist store backed by app-private preferences. */
public final class PlaylistStore {
    private static final String PREFS = "spotyme_library";
    private static final String KEY = "user_playlists";
    private PlaylistStore() {}

    private static JSONObject read(Context context) {
        String raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "{}");
        try { return new JSONObject(raw); } catch (JSONException ignored) { return new JSONObject(); }
    }

    private static void write(Context context, JSONObject playlists) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, playlists.toString()).apply();
    }

    public static List<String> names(Context context) {
        JSONObject data = read(context);
        ArrayList<String> names = new ArrayList<>();
        java.util.Iterator<String> keys = data.keys();
        while (keys.hasNext()) names.add(keys.next());
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    public static boolean create(Context context, String name) {
        String clean = name == null ? "" : name.trim();
        if (clean.isEmpty()) return false;
        JSONObject data = read(context);
        if (data.has(clean)) return false;
        try { data.put(clean, new JSONArray()); } catch (JSONException ignored) { return false; }
        write(context, data);
        return true;
    }

    public static boolean add(Context context, String name, long trackId) {
        JSONObject data = read(context);
        JSONArray ids = data.optJSONArray(name);
        if (ids == null) return false;
        String value = String.valueOf(trackId);
        for (int i = 0; i < ids.length(); i++) if (value.equals(ids.optString(i))) return true;
        ids.put(value);
        try { data.put(name, ids); } catch (JSONException ignored) { return false; }
        write(context, data);
        return true;
    }

    public static List<String> trackIds(Context context, String name) {
        JSONArray ids = read(context).optJSONArray(name);
        if (ids == null) return Collections.emptyList();
        ArrayList<String> result = new ArrayList<>();
        for (int i = 0; i < ids.length(); i++) result.add(ids.optString(i));
        return result;
    }
}
