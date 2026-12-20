package com.spotyme.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Color;

import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.graphics.drawable.GradientDrawable;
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
    private WindowManager.LayoutParams overlayParams;
    private TextView overlayTitle, overlayArtist, overlayPlay, overlayFavorite;
    private String title = "spotyme", artist = "Your music";
    private boolean playing = false, favorite = false;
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
            favorite = intent.getBooleanExtra("favorite", false);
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
        i.setPackage(getPackageName());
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
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.HORIZONTAL);
        shell.setPadding(dp(8), dp(7), dp(8), dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(13, 24, 16));
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), Color.rgb(48, 91, 58));
        shell.setBackground(bg);
        shell.setElevation(dp(12));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView mark = new TextView(this);
        mark.setText("♫");
        mark.setTextColor(Color.rgb(30, 215, 96));
        mark.setTextSize(25);
        mark.setGravity(Gravity.CENTER);
        GradientDrawable cover = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(44, 244, 112), Color.rgb(12, 76, 37)});
        cover.setCornerRadius(dp(13));
        mark.setBackground(cover);
        row.addView(mark, new LinearLayout.LayoutParams(dp(36), dp(36)));

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setPadding(dp(7), 0, dp(5), 0);
        overlayTitle = new TextView(this);
        overlayTitle.setText(title == null ? "spotyme" : title);
        overlayTitle.setTextColor(Color.WHITE);
        overlayTitle.setTextSize(11);
        overlayTitle.setSingleLine(true);
        overlayTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        overlayArtist = new TextView(this);
        overlayArtist.setText(artist == null ? "Your music" : artist);
        overlayArtist.setTextColor(Color.rgb(155, 177, 160));
        overlayArtist.setTextSize(9);
        overlayArtist.setSingleLine(true);
        overlayArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(overlayTitle);
        labels.addView(overlayArtist);
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        shell.addView(row, new LinearLayout.LayoutParams(0, dp(48), 1));

        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        addOverlayButton(controls, "⏮", "prev", false);
        overlayPlay = makeOverlayButton(playing ? "Ⅱ" : "▶", true);
        overlayPlay.setTextSize(14);
        overlayPlay.setOnClickListener(v -> sendCommand(playing ? "pause" : "play"));
        LinearLayout.LayoutParams playParams = new LinearLayout.LayoutParams(dp(32), dp(32));
        playParams.setMargins(dp(3), 0, dp(3), 0);
        controls.addView(overlayPlay, playParams);
        addOverlayButton(controls, "⏭", "next", false);
        overlayFavorite = makeOverlayButton(favorite ? "♥" : "♡", false);
        overlayFavorite.setTextSize(15);
        overlayFavorite.setTextColor(favorite ? Color.rgb(30,215,96) : Color.rgb(190,210,195));
        GradientDrawable heartBg = new GradientDrawable(); heartBg.setColor(Color.rgb(20,37,26)); heartBg.setCornerRadius(dp(24)); heartBg.setStroke(dp(1), Color.rgb(41,70,50)); overlayFavorite.setBackground(heartBg);
        overlayFavorite.setOnClickListener(v -> sendCommand("favorite"));
        LinearLayout.LayoutParams favParams = new LinearLayout.LayoutParams(dp(30), dp(30)); favParams.setMargins(dp(3),0,dp(3),0); controls.addView(overlayFavorite,favParams);
        TextView close = makeOverlayButton("×", false);
        close.setTextSize(16);
        close.setTextColor(Color.rgb(160, 181, 165));
        close.setOnClickListener(v -> removeOverlay());
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(dp(27), dp(27));
        closeParams.setMargins(dp(3), 0, 0, 0);
        controls.addView(close, closeParams);
        shell.addView(controls, new LinearLayout.LayoutParams(-2, dp(48)));

        int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY :
                WindowManager.LayoutParams.TYPE_PHONE;
        overlayParams = new WindowManager.LayoutParams(
                dp(326), dp(64),
                type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        overlayParams.gravity = Gravity.TOP | Gravity.START;
        overlayParams.x = dp(16);
        overlayParams.y = dp(90);
        final float[] dragStart = new float[2];
        final int[] windowStart = new int[2];
        row.setOnTouchListener((view, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    dragStart[0] = event.getRawX();
                    dragStart[1] = event.getRawY();
                    windowStart[0] = overlayParams.x;
                    windowStart[1] = overlayParams.y;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int screenW = getResources().getDisplayMetrics().widthPixels;
                    int screenH = getResources().getDisplayMetrics().heightPixels;
                    int maxX = Math.max(0, screenW - shell.getWidth());
                    int maxY = Math.max(dp(24), screenH - shell.getHeight() - dp(32));
                    overlayParams.x = Math.max(0, Math.min(maxX,
                            windowStart[0] + Math.round(event.getRawX() - dragStart[0])));
                    overlayParams.y = Math.max(dp(24), Math.min(maxY,
                            windowStart[1] + Math.round(event.getRawY() - dragStart[1])));
                    try { windowManager.updateViewLayout(shell, overlayParams); } catch (Exception ignored) {}
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    return true;
            }
            return false;
        });
        overlay = shell;
        try { windowManager.addView(overlay, overlayParams); } catch (Exception e) { overlay = null; overlayParams = null; }
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView makeOverlayButton(String text, boolean primary) {
        TextView button = new TextView(this);
        button.setText(text);
        button.setTextSize(primary ? 17 : 18);
        button.setGravity(Gravity.CENTER);
        button.setTextColor(primary ? Color.rgb(5, 22, 10) : Color.WHITE);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(primary ? Color.rgb(30, 215, 96) : Color.rgb(29, 47, 34));
        shape.setCornerRadius(dp(50));
        if (!primary) shape.setStroke(dp(1), Color.rgb(49, 75, 55));
        button.setBackground(shape);
        return button;
    }

    private void addOverlayButton(LinearLayout parent, String symbol, String command, boolean primary) {
        TextView button = makeOverlayButton(symbol, primary);
        button.setOnClickListener(v -> sendCommand(command));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(28), dp(28));
        params.setMargins(dp(2), 0, dp(2), 0);
        parent.addView(button, params);
    }

    private void updateOverlayText() {
        if (overlayTitle != null) overlayTitle.setText(title == null ? "spotyme" : title);
        if (overlayArtist != null) overlayArtist.setText(artist == null ? "Your music" : artist);
        if (overlayPlay != null) {
            overlayPlay.setText(playing ? "Ⅱ" : "▶");
            overlayPlay.setOnClickListener(v -> sendCommand(playing ? "pause" : "play"));
        }
        if (overlayFavorite != null) {
            overlayFavorite.setText(favorite ? "♥" : "♡");
            overlayFavorite.setTextColor(favorite ? Color.rgb(30,215,96) : Color.rgb(190,210,195));
        }
    }

    private void removeOverlay() {
        if (overlay != null && windowManager != null) {
            try { windowManager.removeView(overlay); } catch (Exception ignored) {}
            overlay = null;
            overlayParams = null;
        }
    }

    @Override public void onDestroy() {
        removeOverlay();
        if (session != null) { session.setActive(false); session.release(); }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}