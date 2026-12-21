package com.spotyme.player;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;

import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutionException;

public final class MainActivity extends Activity {
    private static final int REQ_AUDIO = 101;
    private static final int BG = Color.rgb(10, 13, 12);
    private static final int PANEL = Color.rgb(25, 30, 27);
    private static final int GREEN = Color.rgb(35, 220, 112);
    private static final int MUTED = Color.rgb(157, 166, 160);
    private final ArrayList<Track> tracks = new ArrayList<>();
    private final ArrayList<Track> visible = new ArrayList<>();
    private MediaController controller;
    private ListenableFuture<MediaController> controllerFuture;
    private LinearLayout root, listContainer, miniPlayer, contentArea;
    private String currentPage = "home";
    private TextView titleNow, artistNow, playMini;
    private ImageView miniArtwork;
    private EditText search;
    private String activeFilter = "all";
    private final Set<String> likedIds = new HashSet<>();
    private Track currentTrack;
    private boolean restoredLastTrack;
    private String selectedFolder = "";
    private String selectedCollection = "";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        loadFavorites();
        buildInterface();
        connectPlayback();
        requestLibraryPermission();
    }

    private void buildInterface() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(isArabic() ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(0, bars.top, 0, bars.bottom);
            return insets;
        });

        contentArea = new LinearLayout(this);
        contentArea.setOrientation(LinearLayout.VERTICAL);
        contentArea.setPadding(dp(18), dp(10), dp(18), 0);
        root.addView(contentArea, new LinearLayout.LayoutParams(-1, 0, 1));

        miniPlayer = new LinearLayout(this);
        miniPlayer.setGravity(Gravity.CENTER_VERTICAL);
        miniPlayer.setPadding(dp(12), dp(8), dp(12), dp(8));
        miniPlayer.setBackground(round(Color.rgb(36, 48, 41), 12));
        miniPlayer.setOnClickListener(v -> openNowPlaying());
        miniArtwork = new ImageView(this);
        miniArtwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        miniArtwork.setImageResource(android.R.drawable.ic_media_play);
        miniArtwork.setColorFilter(GREEN);
        miniArtwork.setBackground(round(PANEL, 8));
        miniPlayer.addView(miniArtwork, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(11), 0, dp(8), 0);
        titleNow = text(local("Choose something to play", "اختر شيئاً لتشغيله"), 13, Color.WHITE, true);
        artistNow = text(local("Your music", "موسيقاك"), 11, MUTED, false);
        info.addView(titleNow);
        info.addView(artistNow);
        miniPlayer.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        playMini = text("▶", 22, Color.WHITE, true);
        playMini.setPadding(dp(12), dp(5), dp(5), dp(5));
        playMini.setOnClickListener(v -> togglePlayback());
        miniPlayer.addView(playMini);
        LinearLayout.LayoutParams miniParams = new LinearLayout.LayoutParams(-1, dp(62));
        miniParams.setMargins(dp(10), dp(7), dp(10), dp(7));
        root.addView(miniPlayer, miniParams);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER);
        bottom.setBackgroundColor(Color.rgb(8, 10, 9));
        bottom.addView(navItem("⌂", local("Home", "الرئيسية"), "home"), new LinearLayout.LayoutParams(0, dp(62), 1));
        bottom.addView(navItem("⌕", local("Search", "بحث"), "search"), new LinearLayout.LayoutParams(0, dp(62), 1));
        bottom.addView(navItem("▤", local("Your Library", "مكتبتك"), "library"), new LinearLayout.LayoutParams(0, dp(62), 1));
        root.addView(bottom);
        showPage("home");
    }

    private View navItem(String symbol, String label, String page) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        TextView icon = text(symbol, 23, currentPage.equals(page) ? Color.WHITE : MUTED, true);
        TextView caption = text(label, 10, currentPage.equals(page) ? Color.WHITE : MUTED, true);
        item.addView(icon);
        item.addView(caption);
        item.setOnClickListener(v -> showPage(page));
        return item;
    }

    private void showPage(String page) {
        currentPage = page;
        contentArea.removeAllViews();
        listContainer = null;
        search = null;
        if ("home".equals(page)) buildHomePage();
        else if ("search".equals(page)) buildSearchPage();
        else buildLibraryPage();
        // Refresh selected state in the persistent navigation bar.
        View bottom = root.getChildAt(root.getChildCount() - 1);
        if (bottom instanceof LinearLayout) {
            LinearLayout nav = (LinearLayout) bottom;
            String[] pages = {"home", "search", "library"};
            String[] symbols = {"⌂", "⌕", "▤"};
            String[] labels = {local("Home", "الرئيسية"), local("Search", "بحث"), local("Your Library", "مكتبتك")};
            nav.removeAllViews();
            for (int i = 0; i < pages.length; i++)
                nav.addView(navItem(symbols[i], labels[i], pages[i]), new LinearLayout.LayoutParams(0, dp(62), 1));
        }
    }

    private void buildHomePage() {
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView logo = text("spotyme", 26, Color.WHITE, true);
        TextView dot = text(" ●", 12, GREEN, true);
        header.addView(logo); header.addView(dot);
        View spacer = new View(this);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        TextView avatar = text("◉", 22, Color.WHITE, true);
        header.addView(avatar);
        contentArea.addView(header, new LinearLayout.LayoutParams(-1, dp(48)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        TextView greeting = text(local("Good evening", "مساء الموسيقى"), 25, Color.WHITE, true);
        greeting.setPadding(0, dp(20), 0, dp(14));
        body.addView(greeting);

        LinearLayout quickGrid = new LinearLayout(this);
        quickGrid.setOrientation(LinearLayout.VERTICAL);
        ArrayList<Track> quick = new ArrayList<>(tracks);
        for (int i = 0; i < Math.min(4, quick.size()); i += 2) {
            LinearLayout line = new LinearLayout(this);
            for (int j = i; j < Math.min(i + 2, quick.size()); j++) {
                Track t = quick.get(j);
                TextView tile = text("♫   " + t.title, 12, Color.WHITE, true);
                tile.setMaxLines(2);
                tile.setGravity(Gravity.CENTER_VERTICAL);
                tile.setPadding(dp(10), dp(8), dp(8), dp(8));
                tile.setBackground(round(Color.rgb(39, 47, 42), 7));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(58), 1);
                p.setMargins(0, 0, dp(6), dp(6));
                line.addView(tile, p);
                tile.setOnClickListener(v -> playTrack(t));
            }
            quickGrid.addView(line);
        }
        body.addView(quickGrid);

        TextView made = text(local("Made for your music", "مختارة من مكتبتك"), 20, Color.WHITE, true);
        made.setPadding(0, dp(22), 0, dp(12));
        body.addView(made);
        TextView subtitle = text(local("Pick up where you left off", "واصل الاستماع من حيث توقفت"), 12, MUTED, false);
        body.addView(subtitle);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(listContainer);
        for (int i = 0; i < Math.min(8, tracks.size()); i++) addTrackRow(tracks.get(i), i + 1);

        TextView online = text(local("Discover music online  →", "اكتشف الموسيقى عبر الإنترنت  ←"), 14, GREEN, true);
        online.setPadding(0, dp(20), 0, dp(24));
        body.addView(online);
        online.setOnClickListener(v -> openOnlineSearch());
        contentArea.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void buildSearchPage() {
        TextView heading = text(local("Search", "بحث"), 27, Color.WHITE, true);
        heading.setPadding(0, dp(12), 0, dp(16));
        contentArea.addView(heading);
        search = new EditText(this);
        search.setSingleLine(true);
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(MUTED);
        search.setHint(local("What do you want to play?", "ماذا تريد أن تستمع إليه؟"));
        search.setTextSize(14);
        search.setPadding(dp(16), 0, dp(16), 0);
        search.setBackground(round(Color.WHITE, 9));
        search.setHintTextColor(Color.rgb(90, 90, 90));
        search.setTextColor(Color.BLACK);
        contentArea.addView(search, new LinearLayout.LayoutParams(-1, dp(50)));
        TextView online = text(local("Browse music online  ·  previews", "تصفح الموسيقى عبر الإنترنت  ·  معاينات"), 13, Color.WHITE, true);
        online.setGravity(Gravity.CENTER_VERTICAL);
        online.setPadding(dp(14), 0, dp(14), 0);
        online.setBackground(round(Color.rgb(33, 88, 54), 10));
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(-1, dp(44));
        op.setMargins(0, dp(14), 0, dp(8));
        contentArea.addView(online, op);
        online.setOnClickListener(v -> openOnlineSearch());
        TextView localTitle = text(local("Your music", "موسيقاك"), 18, Color.WHITE, true);
        localTitle.setPadding(0, dp(14), 0, dp(8));
        contentArea.addView(localTitle);
        ScrollView scroll = new ScrollView(this);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listContainer);
        contentArea.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int st, int before, int count) { renderTracks(); }
            @Override public void afterTextChanged(Editable e) {}
        });
        activeFilter = "all";
        renderTracks();
    }

    private void buildLibraryPage() {
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(local("Your Library", "مكتبتك"), 26, Color.WHITE, true);
        heading.addView(title, new LinearLayout.LayoutParams(0, dp(52), 1));
        TextView add = text("+", 27, Color.WHITE, true);
        heading.addView(add);
        add.setOnClickListener(v -> openPlaylists(null));
        contentArea.addView(heading);
        HorizontalScrollView chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(0, dp(5), 0, dp(12));
        addFilter(chips, local("Playlists", "قوائم التشغيل"), "all");
        addFilter(chips, local("Artists", "الفنانون"), "artists");
        addFilter(chips, local("Albums", "الألبومات"), "albums");
        addFilter(chips, local("Liked", "المفضلة"), "liked");
        addFilter(chips, local("Folders", "المجلدات"), "folders");
        chipsScroll.addView(chips);
        contentArea.addView(chipsScroll);
        TextView playlist = text(local("Your playlists  →", "قوائم التشغيل  ←"), 13, GREEN, true);
        playlist.setPadding(0, 0, 0, dp(8));
        contentArea.addView(playlist);
        playlist.setOnClickListener(v -> openPlaylists(null));
        ScrollView scroll = new ScrollView(this);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listContainer);
        contentArea.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        if ("all".equals(activeFilter)) activeFilter = "songs";
        renderTracks();
    }

    private void addFilter(LinearLayout row, String label, String value) {
        TextView chip = text(label, 12, activeFilter.equals(value) ? BG : Color.WHITE, true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(14), dp(9), dp(14), dp(9));
        chip.setBackground(round(activeFilter.equals(value) ? GREEN : PANEL, 24));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(36));
        p.setMargins(0, 0, dp(8), 0);
        row.addView(chip, p);
        chip.setOnClickListener(v -> {
            activeFilter = value;
            for (int i = 0; i < row.getChildCount(); i++) {
                View child = row.getChildAt(i);
                if (child instanceof TextView) {
                    TextView t = (TextView) child;
                    boolean selected = t == chip;
                    t.setTextColor(selected ? BG : Color.WHITE);
                    t.setBackground(round(selected ? GREEN : PANEL, 24));
                }
            }
            renderTracks();
        });
    }

    private void connectPlayback() {
        SessionToken token = new SessionToken(this, new ComponentName(this, SpotymeMediaService.class));
        controllerFuture = new MediaController.Builder(this, token).buildAsync();
        controllerFuture.addListener(() -> {
            try {
                controller = controllerFuture.get();
                controller.addListener(new Player.Listener() {
                    @Override public void onEvents(Player player, Player.Events events) {
                        updateMiniPlayer();
                        savePlaybackState();
                    }
                });
                restoreLastTrackIfReady();
                updateMiniPlayer();
            } catch (ExecutionException | InterruptedException e) {
                Toast.makeText(this, "Player service could not start", Toast.LENGTH_LONG).show();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void requestLibraryPermission() {
        String permission = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
            scanLibrary();
        } else {
            ActivityCompat.requestPermissions(this, new String[]{permission}, REQ_AUDIO);
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_AUDIO && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) scanLibrary();
        else showEmpty("Allow music access to build your library.");
    }

    private void scanLibrary() {
        tracks.clear();
        Uri collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] projection = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DATA};
        String selection = MediaStore.Audio.Media.IS_MUSIC + " != 0";
        try (Cursor c = getContentResolver().query(collection, projection, selection, null,
                MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC")) {
            if (c != null) while (c.moveToNext()) {
                long id = c.getLong(0);
                String name = c.getString(1);
                String artist = c.getString(2);
                String album = c.getString(3);
                long duration = c.getLong(4);
                Uri uri = Uri.withAppendedPath(collection, String.valueOf(id));
                long albumId = c.getLong(5);
                String path = c.getString(6);
                String folder = path == null ? "Unknown folder" : new java.io.File(path).getParent();
                if (folder == null) folder = "Unknown folder";
                Uri artworkUri = Uri.parse("content://media/external/audio/albumart/" + albumId);
                tracks.add(new Track(id, name == null ? "Unknown title" : name,
                        artist == null || artist.equals("<unknown>") ? "Unknown artist" : artist,
                        album == null ? "Unknown album" : album, duration, uri, artworkUri, folder));
            }
        } catch (SecurityException e) {
            showEmpty("Music library permission is required.");
        }
        renderTracks();
        restoreLastTrackIfReady();
    }

    private void restoreLastTrackIfReady() {
        if (restoredLastTrack || controller == null || tracks.isEmpty()) return;
        String savedId = getSharedPreferences("spotyme_library", MODE_PRIVATE).getString("last_track_id", "");
        if (savedId.isEmpty()) return;
        for (Track track : tracks) {
            if (!savedId.equals(String.valueOf(track.id))) continue;
            currentTrack = track;
            MediaMetadata metadata = new MediaMetadata.Builder().setTitle(track.title)
                    .setArtist(track.artist).setAlbumTitle(track.album).setArtworkUri(track.artworkUri).build();
            MediaItem item = new MediaItem.Builder().setUri(track.uri).setMediaId(savedId)
                    .setMediaMetadata(metadata).build();
            controller.setMediaItem(item);
            controller.prepare();
            long position = getSharedPreferences("spotyme_library", MODE_PRIVATE).getLong("last_position", 0L);
            if (position > 0 && position < track.duration) controller.seekTo(position);
            restoredLastTrack = true;
            updateMiniPlayer();
            break;
        }
    }

    private void savePlaybackState() {
        if (controller == null || controller.getCurrentMediaItem() == null) return;
        String id = controller.getCurrentMediaItem().mediaId;
        for (Track track : tracks) {
            if (String.valueOf(track.id).equals(id)) {
                getSharedPreferences("spotyme_library", MODE_PRIVATE).edit()
                        .putString("last_track_id", id)
                        .putLong("last_position", Math.max(0, controller.getCurrentPosition())).apply();
                currentTrack = track;
                return;
            }
        }
    }

    private void renderTracks() {
        if (listContainer == null) return;
        listContainer.removeAllViews();
        String query = search == null ? "" : search.getText().toString().toLowerCase(Locale.ROOT).trim();
        ArrayList<Track> filtered = new ArrayList<>();
        for (Track t : tracks) {
            boolean matches = (t.title + " " + t.artist + " " + t.album).toLowerCase(Locale.ROOT).contains(query);
            if (!matches) continue;
            if (activeFilter.equals("liked") && !likedIds.contains(String.valueOf(t.id))) continue;
            if (activeFilter.equals("folder_songs") && !selectedFolder.equals(t.folder)) continue;
            if (activeFilter.equals("artist_tracks") && !selectedCollection.equals(t.artist)) continue;
            if (activeFilter.equals("album_tracks") && !selectedCollection.equals(t.album)) continue;
            if (activeFilter.equals("artists") && filtered.stream().anyMatch(x -> x.artist.equals(t.artist))) continue;
            if (activeFilter.equals("albums") && filtered.stream().anyMatch(x -> x.album.equals(t.album))) continue;
            filtered.add(t);
        }
        if (activeFilter.equals("folder_songs") || activeFilter.equals("artist_tracks") || activeFilter.equals("album_tracks")) {
            String backLabel = activeFilter.equals("folder_songs")
                    ? local("‹  All folders", "‹  كل المجلدات")
                    : local("‹  Back to collections", "‹  العودة للقوائم");
            TextView back = text(backLabel, 13, GREEN, true);
            back.setPadding(dp(8), dp(12), dp(8), dp(12));
            listContainer.addView(back);
            back.setOnClickListener(v -> {
                if (activeFilter.equals("folder_songs")) {
                    activeFilter = "folders";
                    selectedFolder = "";
                } else {
                    activeFilter = activeFilter.equals("artist_tracks") ? "artists" : "albums";
                }
                selectedCollection = "";
                renderTracks();
            });
        }
        if (activeFilter.equals("folders")) {
            Set<String> folders = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            for (Track t : filtered) folders.add(t.folder);
            for (String folder : folders) addFolderRow(folder);
        } else if (activeFilter.equals("artists") || activeFilter.equals("albums")) {
            for (Track t : filtered) addCollectionRow(t, activeFilter.equals("artists") ? t.artist : t.album);
        } else {
            for (int i = 0; i < filtered.size(); i++) addTrackRow(filtered.get(i), i + 1);
        }
        if (filtered.isEmpty()) showEmpty(tracks.isEmpty()
                ? "Your music will appear here automatically after scanning your device."
                : "No results. Try another search.");
    }

    private void addFolderRow(String folder) {
        TextView row = text("▰   " + new java.io.File(folder).getName() + "\n      " + folder, 14, Color.WHITE, true);
        row.setPadding(dp(14), dp(14), dp(10), dp(14));
        listContainer.addView(row);
        row.setOnClickListener(v -> { selectedFolder = folder; activeFilter = "folder_songs"; renderTracks(); });
    }

    private void addCollectionRow(Track track, String heading) {
        TextView row = text("▦   " + heading + "\n      " + track.artist + "  ·  " + track.album, 14, Color.WHITE, true);
        row.setPadding(dp(14), dp(14), dp(10), dp(14));
        listContainer.addView(row);
        row.setOnClickListener(v -> {
            selectedCollection = heading;
            activeFilter = activeFilter.equals("artists") ? "artist_tracks" : "album_tracks";
            renderTracks();
        });
        row.setOnLongClickListener(v -> { openPlaylists(track); return true; });
    }

    private void addTrackRow(Track track, int number) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(9), dp(4), dp(9));
        ImageView art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackground(round(Color.rgb(24, 44, 32), 10));
        art.setImageResource(android.R.drawable.ic_media_play);
        art.setColorFilter(GREEN);
        art.setImageURI(track.artworkUri);
        if (art.getDrawable() == null) art.setImageResource(android.R.drawable.ic_media_play);
        row.addView(art, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.VERTICAL);
        meta.setPadding(dp(12), 0, dp(8), 0);
        TextView name = text(track.title, 14, Color.WHITE, true);
        TextView sub = text(track.artist + "  ·  " + format(track.duration), 11, MUTED, false);
        meta.addView(name);
        meta.addView(sub);
        row.addView(meta, new LinearLayout.LayoutParams(0, -2, 1));
        TextView more = text(likedIds.contains(String.valueOf(track.id)) ? "♥" : "♡", 22, likedIds.contains(String.valueOf(track.id)) ? GREEN : MUTED, true);
        more.setPadding(dp(10), dp(8), dp(8), dp(8));
        more.setOnClickListener(v -> toggleFavorite(track));
        row.addView(more);
        listContainer.addView(row, new LinearLayout.LayoutParams(-1, dp(68)));
        View divider = new View(this);
        divider.setBackgroundColor(Color.rgb(35, 42, 38));
        listContainer.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
        row.setOnClickListener(v -> playTrack(track));
    }

    private void showEmpty(String message) {
        if (listContainer.getChildCount() == 0) {
            TextView empty = text("♫\n\n" + message, 14, MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(20), dp(48), dp(20), dp(48));
            listContainer.addView(empty);
        }
    }

    private void openPlaylists(Track trackToAdd) {
        android.app.Dialog dialog = new android.app.Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(20), dp(18), dp(18));
        panel.setBackground(round(BG, 22));
        panel.addView(text(trackToAdd == null ? "Your playlists" : "Add to playlist", 21, Color.WHITE, true));
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("New playlist name");
        name.setTextColor(Color.WHITE);
        name.setHintTextColor(MUTED);
        name.setPadding(dp(12), 0, dp(12), 0);
        name.setBackground(round(PANEL, 12));
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-1, dp(46));
        nameParams.setMargins(0, dp(14), 0, dp(8));
        panel.addView(name, nameParams);
        TextView create = text("＋  Create playlist", 13, BG, true);
        create.setGravity(Gravity.CENTER);
        create.setBackground(round(GREEN, 12));
        panel.addView(create, new LinearLayout.LayoutParams(-1, dp(42)));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        create.setOnClickListener(v -> {
            String value = name.getText().toString().trim();
            if (PlaylistStore.create(this, value)) {
                if (trackToAdd != null) PlaylistStore.add(this, value, trackToAdd.id);
                dialog.dismiss();
                if (trackToAdd == null) openPlaylists(null);
                else Toast.makeText(this, "Playlist created and song added", Toast.LENGTH_SHORT).show();
            } else Toast.makeText(this, "Enter a unique playlist name", Toast.LENGTH_SHORT).show();
        });
        for (String playlist : PlaylistStore.names(this)) {
            TextView item = text("♫   " + playlist + "   ·   " + PlaylistStore.trackIds(this, playlist).size() + " tracks", 14, Color.WHITE, true);
            item.setPadding(dp(10), dp(14), dp(10), dp(14));
            list.addView(item);
            item.setOnClickListener(v -> {
                if (trackToAdd != null) {
                    PlaylistStore.add(this, playlist, trackToAdd.id);
                    dialog.dismiss();
                    Toast.makeText(this, "Added to " + playlist, Toast.LENGTH_SHORT).show();
                } else {
                    dialog.dismiss();
                    showPlaylist(playlist);
                }
            });
        }
        dialog.setContentView(panel);
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setLayout(-1, dp(560));
    }

    private void showPlaylist(String playlist) {
        android.app.Dialog dialog = new android.app.Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(20), dp(18), dp(18));
        panel.setBackground(round(BG, 22));
        panel.addView(text(playlist, 21, Color.WHITE, true));
        TextView playAll = text("▶  Play playlist", 13, BG, true);
        playAll.setGravity(Gravity.CENTER);
        playAll.setBackground(round(GREEN, 12));
        LinearLayout.LayoutParams playAllParams = new LinearLayout.LayoutParams(-1, dp(42));
        playAllParams.setMargins(0, dp(12), 0, dp(10));
        panel.addView(playAll, playAllParams);
        playAll.setOnClickListener(v -> { playPlaylist(playlist); dialog.dismiss(); });
        ScrollView scroll = new ScrollView(this);
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        for (String id : PlaylistStore.trackIds(this, playlist)) {
            for (Track track : tracks) {
                if (!id.equals(String.valueOf(track.id))) continue;
                TextView item = text(track.title + "\n" + track.artist, 14, Color.WHITE, true);
                item.setPadding(dp(10), dp(14), dp(10), dp(14));
                rows.addView(item);
                item.setOnClickListener(v -> { dialog.dismiss(); playTrack(track); });
                break;
            }
        }
        if (rows.getChildCount() == 0) rows.addView(text("This playlist is empty. Long-press a song to add it.", 13, MUTED, false));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        dialog.setContentView(panel);
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setLayout(-1, dp(560));
    }

    private void playPlaylist(String playlist) {
        if (controller == null) return;
        ArrayList<MediaItem> queue = new ArrayList<>();
        Track first = null;
        for (String id : PlaylistStore.trackIds(this, playlist)) {
            for (Track track : tracks) {
                if (!id.equals(String.valueOf(track.id))) continue;
                if (first == null) first = track;
                MediaMetadata metadata = new MediaMetadata.Builder().setTitle(track.title)
                        .setArtist(track.artist).setAlbumTitle(track.album).build();
                queue.add(new MediaItem.Builder().setUri(track.uri).setMediaId(String.valueOf(track.id))
                        .setMediaMetadata(metadata).build());
                break;
            }
        }
        if (queue.isEmpty()) {
            Toast.makeText(this, "No available songs in this playlist.", Toast.LENGTH_SHORT).show();
            return;
        }
        currentTrack = first;
        controller.setMediaItems(queue, 0, 0);
        controller.prepare();
        controller.play();
        updateMiniPlayer();
    }

    private void openOnlineSearch() {
        android.app.Dialog dialog = new android.app.Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(22), dp(18), dp(18));
        panel.setBackground(round(BG, 22));
        TextView heading = text("Discover music", 22, Color.WHITE, true);
        panel.addView(heading);
        TextView note = text("Search artists and tracks. Online results play short previews and are not added to your device library.", 12, MUTED, false);
        note.setPadding(0, dp(6), 0, dp(14));
        panel.addView(note);
        EditText query = new EditText(this);
        query.setSingleLine(true);
        query.setTextColor(Color.WHITE);
        query.setHintTextColor(MUTED);
        query.setHint("Song or artist name");
        query.setBackground(round(PANEL, 14));
        query.setPadding(dp(12), 0, dp(12), 0);
        panel.addView(query, new LinearLayout.LayoutParams(-1, dp(48)));
        TextView searchButton = text("SEARCH", 13, BG, true);
        searchButton.setGravity(Gravity.CENTER);
        searchButton.setBackground(round(GREEN, 14));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, dp(42));
        searchParams.setMargins(0, dp(10), 0, dp(12));
        panel.addView(searchButton, searchParams);
        ScrollView resultsScroll = new ScrollView(this);
        LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        resultsScroll.addView(results);
        panel.addView(resultsScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        searchButton.setOnClickListener(v -> {
            String term = query.getText().toString().trim();
            if (term.isEmpty()) return;
            results.removeAllViews();
            results.addView(text("Searching…", 13, MUTED, false));
            OnlineCatalogClient.search(term, new OnlineCatalogClient.Callback() {
                @Override public void onSuccess(List<OnlineCatalogClient.Result> found) {
                    runOnUiThread(() -> {
                        results.removeAllViews();
                        if (found.isEmpty()) {
                            results.addView(text("No results found. Try another search.", 13, MUTED, false));
                            return;
                        }
                        for (OnlineCatalogClient.Result result : found) {
                            LinearLayout item = new LinearLayout(MainActivity.this);
                            item.setGravity(Gravity.CENTER_VERTICAL);
                            item.setPadding(dp(8), dp(10), dp(8), dp(10));
                            ImageView cover = new ImageView(MainActivity.this);
                            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
                            cover.setBackground(round(PANEL, 10));
                            cover.setImageResource(android.R.drawable.ic_media_play);
                            cover.setColorFilter(GREEN);
                            item.addView(cover, new LinearLayout.LayoutParams(dp(48), dp(48)));
                            ArtworkLoader.load(result.artworkUrl, cover);
                            LinearLayout labels = new LinearLayout(MainActivity.this);
                            labels.setOrientation(LinearLayout.VERTICAL);
                            labels.setPadding(dp(10), 0, 0, 0);
                            labels.addView(text(result.title, 14, Color.WHITE, true));
                            labels.addView(text(result.artist + "  ·  " + result.album, 11, MUTED, false));
                            item.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
                            TextView play = text(result.previewUrl.isEmpty() ? "—" : "▶", 19,
                                    result.previewUrl.isEmpty() ? MUTED : GREEN, true);
                            item.addView(play);
                            item.setOnClickListener(view -> {
                                if (result.previewUrl.isEmpty()) {
                                    Toast.makeText(MainActivity.this, "No preview is available for this track.", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                if (controller == null) return;
                                MediaMetadata.Builder metadataBuilder = new MediaMetadata.Builder().setTitle(result.title)
                                        .setArtist(result.artist).setAlbumTitle(result.album);
                                if (!result.artworkUrl.isEmpty()) metadataBuilder.setArtworkUri(Uri.parse(result.artworkUrl));
                                MediaMetadata metadata = metadataBuilder.build();
                                MediaItem mediaItem = new MediaItem.Builder().setUri(result.previewUrl)
                                        .setMediaId(result.pageUrl).setMediaMetadata(metadata).build();
                                controller.setMediaItem(mediaItem);
                                controller.prepare();
                                controller.play();
                                updateMiniPlayer();
                                dialog.dismiss();
                            });
                            results.addView(item);
                            View divider = new View(MainActivity.this);
                            divider.setBackgroundColor(Color.rgb(35, 42, 38));
                            results.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
                        }
                    });
                }
                @Override public void onError(String message) {
                    runOnUiThread(() -> {
                        results.removeAllViews();
                        results.addView(text("Search failed: " + message, 13, MUTED, false));
                    });
                }
            });
        });
        dialog.setContentView(panel);
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setLayout(-1, dp(620));
    }

    private void toggleFavorite(Track track) {
        String id = String.valueOf(track.id);
        if (likedIds.contains(id)) likedIds.remove(id); else likedIds.add(id);
        getSharedPreferences("spotyme_library", MODE_PRIVATE).edit()
                .putStringSet("liked_ids", new HashSet<>(likedIds)).apply();
        renderTracks();
        Toast.makeText(this, likedIds.contains(id) ? "Added to Liked Songs" : "Removed from Liked Songs", Toast.LENGTH_SHORT).show();
    }

    private void loadFavorites() {
        Set<String> saved = getSharedPreferences("spotyme_library", MODE_PRIVATE)
                .getStringSet("liked_ids", Collections.emptySet());
        likedIds.clear();
        if (saved != null) likedIds.addAll(saved);
    }

    private void playTrack(Track track) {
        if (controller == null) {
            Toast.makeText(this, "Player is starting. Try again in a moment.", Toast.LENGTH_SHORT).show();
            return;
        }
        currentTrack = track;
        getSharedPreferences("spotyme_library", MODE_PRIVATE).edit().putString("last_track_id", String.valueOf(track.id)).putLong("last_position", 0L).apply();
        MediaMetadata metadata = new MediaMetadata.Builder()
                .setTitle(track.title).setArtist(track.artist).setAlbumTitle(track.album)
                .setArtworkUri(track.artworkUri).build();
        MediaItem item = new MediaItem.Builder().setUri(track.uri).setMediaId(String.valueOf(track.id))
                .setMediaMetadata(metadata).build();
        ArrayList<MediaItem> queue = new ArrayList<>();
        int start = tracks.indexOf(track);
        if (start < 0) start = 0;
        for (int i = start; i < tracks.size(); i++) {
            Track queued = tracks.get(i);
            MediaMetadata queuedMetadata = new MediaMetadata.Builder().setTitle(queued.title)
                    .setArtist(queued.artist).setAlbumTitle(queued.album).setArtworkUri(queued.artworkUri).build();
            queue.add(new MediaItem.Builder().setUri(queued.uri).setMediaId(String.valueOf(queued.id))
                    .setMediaMetadata(queuedMetadata).build());
        }
        controller.setMediaItems(queue, 0, 0);
        controller.prepare();
        controller.play();
        updateMiniPlayer();
    }

    private void togglePlayback() {
        if (controller == null) return;
        if (controller.isPlaying()) controller.pause();
        else if (controller.getMediaItemCount() > 0) controller.play();
        else if (!tracks.isEmpty()) playTrack(tracks.get(0));
        updateMiniPlayer();
    }

    private void updateMiniPlayer() {
        if (controller != null && controller.getCurrentMediaItem() != null) {
            String playingId = controller.getCurrentMediaItem().mediaId;
            currentTrack = null;
            for (Track track : tracks) if (String.valueOf(track.id).equals(playingId)) { currentTrack = track; break; }
            MediaMetadata m = controller.getMediaMetadata();
            titleNow.setText(m.title == null ? "Now playing" : m.title.toString());
            artistNow.setText(m.artist == null ? "Spotyme" : m.artist.toString());
            miniArtwork.setImageResource(android.R.drawable.ic_media_play);
            miniArtwork.setColorFilter(GREEN);
            Uri art = m.artworkUri;
            if (currentTrack != null) art = currentTrack.artworkUri;
            if (art != null) {
                miniArtwork.setColorFilter(null);
                miniArtwork.setImageURI(art);
                if (miniArtwork.getDrawable() == null) miniArtwork.setColorFilter(GREEN);
            }
            playMini.setText(controller.isPlaying() ? "Ⅱ" : "▶");
        } else if (playMini != null) {
            titleNow.setText("Choose something to play");
            artistNow.setText("Your local music library");
            miniArtwork.setImageResource(android.R.drawable.ic_media_play);
            miniArtwork.setColorFilter(GREEN);
            playMini.setText("▶");
        }
    }

    private void openNowPlaying() {
        if (controller == null || controller.getCurrentMediaItem() == null) return;
        android.app.Dialog dialog = new android.app.Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setPadding(dp(24), dp(30), dp(24), dp(24));
        panel.setBackgroundColor(BG);
        ImageView artwork = new ImageView(this);
        artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artwork.setBackground(round(PANEL, 24));
        artwork.setImageResource(android.R.drawable.ic_media_play);
        artwork.setColorFilter(GREEN);
        if (currentTrack != null) artwork.setImageURI(currentTrack.artworkUri);
        else if (controller.getMediaMetadata().artworkUri != null) ArtworkLoader.load(controller.getMediaMetadata().artworkUri.toString(), artwork);
        if (artwork.getDrawable() == null) artwork.setImageResource(android.R.drawable.ic_media_play);
        panel.addView(artwork, new LinearLayout.LayoutParams(dp(230), dp(230)));
        TextView title = text(controller.getMediaMetadata().title == null ? "Now playing" : controller.getMediaMetadata().title.toString(), 20, Color.WHITE, true);
        title.setPadding(0, dp(24), 0, dp(5));
        panel.addView(title);
        TextView artist = text(controller.getMediaMetadata().artist == null ? "" : controller.getMediaMetadata().artist.toString(), 14, MUTED, false);
        panel.addView(artist);
        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER);
        controls.setPadding(0, dp(24), 0, dp(10));
        TextView previous = text("⏮", 25, Color.WHITE, true);
        TextView playPause = text(controller.isPlaying() ? "Ⅱ" : "▶", 32, GREEN, true);
        TextView next = text("⏭", 25, Color.WHITE, true);
        previous.setPadding(dp(20), dp(8), dp(20), dp(8));
        playPause.setPadding(dp(20), dp(8), dp(20), dp(8));
        next.setPadding(dp(20), dp(8), dp(20), dp(8));
        controls.addView(previous); controls.addView(playPause); controls.addView(next);
        panel.addView(controls);

        LinearLayout extraControls = new LinearLayout(this);
        extraControls.setGravity(Gravity.CENTER);
        TextView shuffle = text(controller.getShuffleModeEnabled() ? "⤨  Shuffle on" : "⤨  Shuffle", 12,
                controller.getShuffleModeEnabled() ? GREEN : MUTED, true);
        TextView repeat = text(controller.getRepeatMode() == Player.REPEAT_MODE_ONE ? "↻  Repeat one" :
                controller.getRepeatMode() == Player.REPEAT_MODE_ALL ? "↻  Repeat all" : "↻  Repeat off", 12, MUTED, true);
        shuffle.setPadding(dp(16), dp(10), dp(16), dp(10));
        repeat.setPadding(dp(16), dp(10), dp(16), dp(10));
        extraControls.addView(shuffle); extraControls.addView(repeat);
        panel.addView(extraControls);
        shuffle.setOnClickListener(v -> {
            boolean enabled = !controller.getShuffleModeEnabled();
            controller.setShuffleModeEnabled(enabled);
            shuffle.setText(enabled ? "⤨  Shuffle on" : "⤨  Shuffle");
            shuffle.setTextColor(enabled ? GREEN : MUTED);
        });
        repeat.setOnClickListener(v -> {
            int mode = controller.getRepeatMode() == Player.REPEAT_MODE_OFF ? Player.REPEAT_MODE_ALL :
                    controller.getRepeatMode() == Player.REPEAT_MODE_ALL ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF;
            controller.setRepeatMode(mode);
            repeat.setText(mode == Player.REPEAT_MODE_ONE ? "↻  Repeat one" :
                    mode == Player.REPEAT_MODE_ALL ? "↻  Repeat all" : "↻  Repeat off");
            repeat.setTextColor(mode == Player.REPEAT_MODE_OFF ? MUTED : GREEN);
        });
        TextView lyricsButton = text("♪  View lyrics", 13, GREEN, true);
        lyricsButton.setGravity(Gravity.CENTER);
        lyricsButton.setPadding(0, dp(16), 0, dp(8));
        panel.addView(lyricsButton);
        TextView queueButton = text("☷  Up next · " + controller.getMediaItemCount(), 13, Color.WHITE, true);
        queueButton.setGravity(Gravity.CENTER);
        queueButton.setPadding(0, dp(12), 0, dp(8));
        panel.addView(queueButton);
        queueButton.setOnClickListener(v -> showQueueDialog());
        lyricsButton.setOnClickListener(v -> {
            MediaMetadata metadata = controller.getMediaMetadata();
            String song = metadata.title == null ? "" : metadata.title.toString();
            String singer = metadata.artist == null ? "" : metadata.artist.toString();
            lyricsButton.setText("Loading lyrics…");
            LyricsClient.lookup(singer, song, new LyricsClient.Callback() {
                @Override public void onLyrics(String lyrics) {
                    runOnUiThread(() -> {
                        android.widget.ScrollView lyricScroll = new android.widget.ScrollView(MainActivity.this);
                        TextView lyricText = text(lyrics, 14, Color.WHITE, false);
                        lyricText.setPadding(dp(20), dp(18), dp(20), dp(18));
                        lyricScroll.addView(lyricText);
                        new android.app.AlertDialog.Builder(MainActivity.this).setTitle(song)
                                .setView(lyricScroll).setPositiveButton("Close", null).show();
                        lyricsButton.setText("♪  View lyrics");
                    });
                }
                @Override public void onError(String message) {
                    runOnUiThread(() -> {
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                        lyricsButton.setText("♪  View lyrics");
                    });
                }
            });
        });
        previous.setOnClickListener(v -> { if (controller.hasPreviousMediaItem()) controller.seekToPreviousMediaItem(); updateMiniPlayer(); });
        next.setOnClickListener(v -> { if (controller.hasNextMediaItem()) controller.seekToNextMediaItem(); updateMiniPlayer(); });
        playPause.setOnClickListener(v -> { togglePlayback(); playPause.setText(controller.isPlaying() ? "Ⅱ" : "▶"); });
        SeekBar seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        panel.addView(seekBar, new LinearLayout.LayoutParams(-1, dp(34)));
        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView elapsed = text("0:00", 11, MUTED, false);
        TextView total = text("0:00", 11, MUTED, false);
        timeRow.addView(elapsed, new LinearLayout.LayoutParams(0, -2, 1));
        timeRow.addView(total);
        panel.addView(timeRow);
        Handler progressHandler = new Handler(Looper.getMainLooper());
        boolean[] userSeeking = {false};
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { userSeeking[0] = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                long duration = controller.getDuration();
                if (duration > 0 && duration != C.TIME_UNSET) controller.seekTo(duration * bar.getProgress() / 1000L);
                userSeeking[0] = false;
            }
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {}
        });
        Runnable progressUpdate = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing() || controller == null) return;
                long duration = controller.getDuration();
                long position = controller.getCurrentPosition();
                if (duration > 0 && duration != C.TIME_UNSET) {
                    if (!userSeeking[0]) seekBar.setProgress((int) Math.min(1000, position * 1000L / duration));
                    elapsed.setText(format(position));
                    total.setText(format(duration));
                }
                progressHandler.postDelayed(this, 500);
            }
        };
        dialog.setOnDismissListener(d -> progressHandler.removeCallbacksAndMessages(null));
        dialog.setContentView(panel);
        dialog.show();
        dialog.getWindow().setLayout(-1, -1);
        progressHandler.post(progressUpdate);
    }

    private void showQueueDialog() {
        if (controller == null || controller.getMediaItemCount() == 0) return;
        android.app.Dialog dialog = new android.app.Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(20), dp(18), dp(16));
        panel.setBackground(round(BG, 20));
        panel.addView(text("Up next", 22, Color.WHITE, true));
        ScrollView scroll = new ScrollView(this);
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        int current = controller.getCurrentMediaItemIndex();
        for (int i = 0; i < controller.getMediaItemCount(); i++) {
            final int index = i;
            MediaItem item = controller.getMediaItemAt(i);
            MediaMetadata metadata = item.mediaMetadata;
            String name = metadata.title == null ? "Unknown track" : metadata.title.toString();
            String artist = metadata.artist == null ? "" : metadata.artist.toString();
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(12), dp(8), dp(12));
            TextView number = text(i == current ? "♫" : String.valueOf(i + 1), 13,
                    i == current ? GREEN : MUTED, true);
            row.addView(number, new LinearLayout.LayoutParams(dp(30), -2));
            LinearLayout labels = new LinearLayout(this);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.addView(text(name, 14, Color.WHITE, true));
            labels.addView(text(artist, 11, MUTED, false));
            row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
            if (i == current) row.addView(text("PLAYING", 9, GREEN, true));
            row.setOnClickListener(v -> {
                controller.seekToDefaultPosition(index);
                controller.play();
                dialog.dismiss();
                updateMiniPlayer();
            });
            rows.addView(row);
        }
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        dialog.setContentView(panel);
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setLayout(-1, dp(560));
    }

    private boolean isArabic() {
        return "ar".equalsIgnoreCase(Locale.getDefault().getLanguage());
    }

    private String local(String english, String arabic) {
        return isArabic() ? arabic : english;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }

    private android.graphics.drawable.GradientDrawable round(int color, int radius) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private int dp(int value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }
    private String format(long ms) {
        long seconds = Math.max(0, ms / 1000);
        return String.format(Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60);
    }

    @Override protected void onDestroy() {
        savePlaybackState();
        if (controllerFuture != null) MediaController.releaseFuture(controllerFuture);
        super.onDestroy();
    }

    private static final class Track {
        final long id, duration;
        final String title, artist, album;
        final Uri uri, artworkUri;
        final String folder;
        Track(long id, String title, String artist, String album, long duration, Uri uri, Uri artworkUri, String folder) {
            this.id = id; this.title = title; this.artist = artist; this.album = album;
            this.duration = duration; this.uri = uri; this.artworkUri = artworkUri; this.folder = folder;
        }
    }
}
