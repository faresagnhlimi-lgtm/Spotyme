package com.spotyme.player

import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

class FloatingPlayerService : Service() {
    private var windowManager: WindowManager? = null
    private var panel: LinearLayout? = null
    private var title: TextView? = null
    private var playButton: Button? = null
    private var controller: MediaController? = null
    private var future: ListenableFuture<MediaController>? = null
    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refresh()
        override fun onIsPlayingChanged(isPlaying: Boolean) = refresh()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (panel == null) showPanel()
        connectPlayer()
        return START_NOT_STICKY
    }

    private fun showPanel() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(6), dp(6))
            setBackgroundColor(Color.rgb(19, 28, 22))
        }
        title = TextView(this).apply {
            text = "Spotyme"
            setTextColor(Color.WHITE)
            textSize = 12f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        panel?.addView(title, LinearLayout.LayoutParams(0, dp(42), 1f))
        addButton("‹") { controller?.seekToPreviousMediaItem() }
        addButton("▶", true) { controller?.let { if (it.isPlaying) it.pause() else it.play() } }
        addButton("›") { controller?.seekToNextMediaItem() }
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            dp(270), dp(58), type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(12)
            y = dp(120)
        }
        runCatching { windowManager?.addView(panel, params) }.onFailure { stopSelf() }
    }

    private fun addButton(label: String, isPlay: Boolean = false, action: () -> Unit) {
        val density = resources.displayMetrics.density
        val button = Button(this).apply {
            text = label
            textSize = 17f
            setTextColor(Color.rgb(30, 215, 96))
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { action() }
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            setPadding(0, 0, 0, 0)
        }
        if (isPlay) playButton = button
        panel?.addView(button, LinearLayout.LayoutParams((42 * density).toInt(), (44 * density).toInt()))
    }

    private fun connectPlayer() {
        if (future != null) return
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        future = MediaController.Builder(this, token).buildAsync()
        future?.addListener({
            runCatching {
                controller = future?.get()
                controller?.addListener(listener)
                refresh()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun refresh() {
        val current = controller?.currentMediaItem
        val name = current?.mediaMetadata?.title?.toString() ?: "Spotyme"
        val state = if (controller?.isPlaying == true) "Ⅱ" else "▶"
        title?.text = "$name   $state"
        playButton?.text = state
    }

    override fun onDestroy() {
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
        runCatching { panel?.let { windowManager?.removeView(it) } }
        panel = null
        playButton = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.spotyme.player.FLOATING_STOP"
    }
}
