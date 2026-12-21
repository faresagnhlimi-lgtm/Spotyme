package com.spotyme.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.MediaStyleNotificationHelper

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private val notificationManager by lazy { getSystemService(NOTIFICATION_SERVICE) as NotificationManager }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            setHandleAudioBecomingNoisy(true)
        }
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this, 100, openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    /** Use Spotyme's own notification UI while keeping the standard MediaSession for Android integration. */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val player = session.player
        if (player.currentMediaItem == null) {
            notificationManager.cancel(NOTIFICATION_ID)
            removeForegroundNotification()
            return
        }

        val notification = buildSpotymeNotification(session)
        if (startInForegroundRequired) {
            startForeground(NOTIFICATION_ID, notification)
        } else {
            detachForegroundNotification()
            notificationManager.notify(NOTIFICATION_ID, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val player = mediaSession?.player
        when (intent?.action) {
            ACTION_PREVIOUS -> player?.seekToPreviousMediaItem()
            ACTION_PLAY_PAUSE -> player?.let { if (it.isPlaying) it.pause() else it.play() }
            ACTION_NEXT -> player?.seekToNextMediaItem()
            else -> return super.onStartCommand(intent, flags, startId)
        }
        return START_NOT_STICKY
    }

    private fun buildSpotymeNotification(session: MediaSession): Notification {
        val player = session.player
        val metadata = player.mediaMetadata
        val title = metadata.title?.toString()?.takeIf { it.isNotBlank() } ?: "Spotyme"
        val artist = metadata.artist?.toString()?.takeIf { it.isNotBlank() } ?: "استمتع بموسيقاك"

        val openApp = PendingIntent.getActivity(
            this, 100, Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val views = android.widget.RemoteViews(packageName, R.layout.notification_spotyme).apply {
            setTextViewText(R.id.notification_app_name, "SPOTYME")
            setTextViewText(R.id.notification_track_title, title)
            setTextViewText(R.id.notification_track_artist, artist)
            setTextViewText(R.id.notification_play_pause, if (player.isPlaying) "Ⅱ" else "▶")
            setImageViewResource(R.id.notification_artwork, R.drawable.ic_notification)
            metadata.artworkUri?.let { setImageViewUri(R.id.notification_artwork, it) }
            metadata.artworkData?.let { bytes ->
                runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()?.let {
                    setImageViewBitmap(R.id.notification_artwork, it)
                }
            }
            setOnClickPendingIntent(R.id.notification_previous, serviceAction(ACTION_PREVIOUS, 201))
            setOnClickPendingIntent(R.id.notification_play_pause, serviceAction(ACTION_PLAY_PAUSE, 202))
            setOnClickPendingIntent(R.id.notification_next, serviceAction(ACTION_NEXT, 203))
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .addAction(NotificationCompat.Action.Builder(
                android.R.drawable.ic_media_previous, "Previous",
                serviceAction(ACTION_PREVIOUS, 201)
            ).build())
            .addAction(NotificationCompat.Action.Builder(
                if (player.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (player.isPlaying) "Pause" else "Play",
                serviceAction(ACTION_PLAY_PAUSE, 202)
            ).build())
            .addAction(NotificationCompat.Action.Builder(
                android.R.drawable.ic_media_next, "Next",
                serviceAction(ACTION_NEXT, 203)
            ).build())
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(artist)
            .setContentIntent(openApp)
            .setCustomContentView(views)
            .setCustomBigContentView(views)
            .setStyle(
                MediaStyleNotificationHelper.MediaStyle(session)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .setColor(0xFF1ED760.toInt())
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(player.isPlaying)
            .build()
    }

    private fun serviceAction(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).setAction(action)
        return PendingIntent.getService(
            this, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Spotyme playback", NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Custom Spotyme music controls"
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    @Suppress("DEPRECATION")
    private fun detachForegroundNotification() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_DETACH) else stopForeground(false)
    }

    @Suppress("DEPRECATION")
    private fun removeForegroundNotification() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else stopForeground(true)
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        notificationManager.cancel(NOTIFICATION_ID)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "spotyme_playback_custom"
        private const val NOTIFICATION_ID = 7301
        const val ACTION_PREVIOUS = "com.spotyme.player.NOTIFICATION_PREVIOUS"
        const val ACTION_PLAY_PAUSE = "com.spotyme.player.NOTIFICATION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.spotyme.player.NOTIFICATION_NEXT"
    }
}
