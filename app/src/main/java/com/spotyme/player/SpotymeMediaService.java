package com.spotyme.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.app.NotificationCompat;
import androidx.media.session.MediaButtonReceiver;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;

public class SpotymeMediaService extends Service {
    public static final String ACTION_UPDATE = "com.spotyme.player.UPDATE";
    public static final String ACTION_SHOW_OVERLAY = "com.spotyme.player.SHOW_OVERLAY";
    public static final String ACTION_HIDE_OVERLAY = "com.spotyme.player.HIDE_OVERLAY";
    public static final String ACTION_MEDIA_CONTROL = "com.spotyme.player.MEDIA_CONTROL";
    private static final String CHANNEL_ID = "spotyme_playback";
    private static final int NOTIFICATION_ID = 7;

    private MediaSessionCompat session;
    private WindowManager windowManager;
    private View overlay;
    private String title = "spotyme", artist = "Your music";
    private boolean playing = false;
    private long duration = 0, position = 0;

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        session = new MediaSessionCompat(this, "spotyme");
        session.setCallback(new MediaSessionCompat.Callback() {
            @Override public void onPlay() { sendCommand("play"); }
            @Override public void onPause() { sendCommand("pause"); }
            @Override public void onSkipToNext() { sendCommand("next"); }
            @Override public void onSkipToPrevious() { sendCommand("prev"); }
            @Override public void onSeekTo(long pos) {
                Intent i = new Intent(ACTION_MEDIA_CONTROL);
                i.putExtra("command", "seek");
                i.putExtra("position", pos);
                sendBroadcast(i);
            }
        });
        session.setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS | MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setActive(true);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String action = intent.getAction();
        if (ACTION_UPDATE.equals(action)) {
            title = intent.getStringExtra("title");
            artist = intent.getStringExtra("artist");
            playing = intent.getBooleanExtra("playing", false);
            duration = intent.getLongExtra("duration", 0);
            position = intent.getLongExtra("position", 0);
            updateSession();
            startForeground(NOTIFICATION_ID, buildNotification());
            updateOverlayText();
        } else if (ACTION_SHOW_OVERLAY.equals(action)) {
            if (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)) showOverlay();
        } else if (ACTION_HIDE_OVERLAY.equals(action)) {
            removeOverlay();
        }
        return START_STICKY;
    }

    private void updateSession() {
        session.setMetadata(new MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title == null ? "spotyme" : title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist == null ? "" : artist)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration).build());
        long actions = PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PAUSE |
                PlaybackStateCompat.ACTION_PLAY_PAUSE | PlaybackStateCompat.ACTION_SKIP_TO_NEXT |
                PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS | PlaybackStateCompat.ACTION_SEEK_TO;
        session.setPlaybackState(new PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(playing ? PlaybackStateCompat.STATE_PLAYING : PlaybackStateCompat.STATE_PAUSED,
                        position, playing ? 1f : 0f).build());
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent content = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_music)
                .setContentTitle(title == null ? "spotyme" : title)
                .setContentText(artist == null ? "Your music" : artist)
                .setContentIntent(content)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setOngoing(playing)
                .addAction(android.R.drawable.ic_media_previous, "Previous", controlPending("prev", 2))
                .addAction(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        playing ? "Pause" : "Play", controlPending(playing ? "pause" : "play", 3))
                .addAction(android.R.drawable.ic_media_next, "Next", controlPending("next", 4))
                .setStyle(new androidx.media.app.NotificationCompat.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2))
                .build();
    }

    private PendingIntent controlPending(String command, int request) {
        Intent i = new Intent(ACTION_MEDIA_CONTROL);
        i.setPackage(getPackageName());
        i.putExtra("command", command);
        return PendingIntent.getBroadcast(this, request, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void sendCommand(String command) {
        Intent i = new Intent(ACTION_MEDIA_CONTROL);
        i.putExtra("command", command);
        sendBroadcast(i);
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Music playback",
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("spotyme playback controls");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private void showOverlay() {
        if (overlay != null || windowManager == null) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(14, 8, 14, 8);
        box.setBackgroundColor(0xEE121821);
        TextView label = new TextView(this);
        label.setText("♫  " + (title == null ? "spotyme" : title));
        label.setTextColor(0xFFFFFFFF);
        label.setMaxWidth(230);
        box.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        addButton(box, "‹", "prev");
        addButton(box, playing ? "Ⅱ" : "▶", playing ? "pause" : "play");
        addButton(box, "›", "next");
        Button close = new Button(this);
        close.setText("×");
        close.setOnClickListener(v -> removeOverlay());
        box.addView(close);
        int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY :
                WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        params.y = 90;
        overlay = box;
        try { windowManager.addView(overlay, params); } catch (Exception e) { overlay = null; }
    }

    private void addButton(LinearLayout parent, String text, String command) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(v -> sendCommand(command));
        parent.addView(b);
    }

    private void updateOverlayText() {
        if (overlay instanceof LinearLayout) {
            LinearLayout row = (LinearLayout) overlay;
            if (row.getChildAt(0) instanceof TextView) {
                ((TextView) row.getChildAt(0)).setText("♫  " + (title == null ? "spotyme" : title));
            }
            if (row.getChildAt(2) instanceof Button) {
                ((Button) row.getChildAt(2)).setText(playing ? "Ⅱ" : "▶");
            }
        }
    }

    private void removeOverlay() {
        if (overlay != null && windowManager != null) {
            try { windowManager.removeView(overlay); } catch (Exception ignored) {}
            overlay = null;
        }
    }

    @Override public void onDestroy() {
        removeOverlay();
        if (session != null) { session.setActive(false); session.release(); }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}