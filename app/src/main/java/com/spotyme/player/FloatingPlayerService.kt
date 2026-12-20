package com.spotyme.player

import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import coil.ImageLoader
import coil.request.ImageRequest
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlin.math.abs

class FloatingPlayerService : Service() {
    private var wm: WindowManager? = null
    private var panel: LinearLayout? = null
    private var title: TextView? = null
    private var artist: TextView? = null
    private var artwork: ImageView? = null
    private var playButton: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var controller: MediaController? = null
    private val imageLoader by lazy { ImageLoader(this) }
    private var future: ListenableFuture<MediaController>? = null
    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refresh()
        override fun onIsPlayingChanged(isPlaying: Boolean) = refresh()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences("spotyme_playback", MODE_PRIVATE).edit().putBoolean("floating_enabled", false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        if (Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.canDrawOverlays(this)) {
            stopSelf(); return START_NOT_STICKY
        }
        if (panel == null) showPanel()
        connectPlayer()
        return START_NOT_STICKY
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, radius: Float, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius.toInt()).toFloat()
        if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
    }

    private fun showPanel() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(7), dp(8))
            background = rounded(Color.rgb(10, 16, 12), 20f, Color.rgb(42, 112, 65))
            elevation = dp(12).toFloat()
        }
        artwork = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(Color.rgb(25, 54, 34), 13f, Color.rgb(38, 112, 63))
            clipToOutline = true
            setImageResource(android.R.drawable.ic_media_play)
        }
        panel?.addView(artwork, LinearLayout.LayoutParams(dp(54), dp(54)).apply { marginEnd = dp(8) })
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        title = TextView(this).apply {
            text = "Spotyme  •  اختر أغنية"
            setTextColor(Color.WHITE); textSize = 12f; setTypeface(typeface, android.graphics.Typeface.BOLD)
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        artist = TextView(this).apply {
            text = "Your music"
            setTextColor(Color.rgb(155, 177, 160)); textSize = 10f
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        labels.addView(title); labels.addView(artist)
        panel?.addView(labels, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginEnd = dp(3) })
        addControl("⏮") { controller?.seekToPreviousMediaItem() }
        addControl("▶", true) { controller?.let { if (it.isPlaying) it.pause() else it.play() } }
        addControl("⏭") { controller?.seekToNextMediaItem() }
        addControl("×", false, true) {
            getSharedPreferences("spotyme_playback", MODE_PRIVATE).edit().putBoolean("floating_enabled", false).apply()
            stopSelf()
        }
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        params = WindowManager.LayoutParams(dp(300), dp(82), type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.END; x = dp(12); y = dp(150)
        }
        attachDrag()
        runCatching { wm?.addView(panel, params) }.onFailure { stopSelf() }
    }

    private fun addControl(label: String, primary: Boolean = false, close: Boolean = false, action: () -> Unit) {
        val v = TextView(this).apply {
            text = label; textSize = if (primary) 19f else 17f
            gravity = Gravity.CENTER
            setTextColor(if (primary) Color.BLACK else if (close) Color.rgb(255,130,130) else Color.WHITE)
            background = rounded(if (primary) Color.rgb(30,215,96) else Color.TRANSPARENT, 14f)
            setOnClickListener { action() }
        }
        panel?.addView(v, LinearLayout.LayoutParams(dp(if (primary) 40 else 32), dp(40)).apply {
            marginStart = dp(1); marginEnd = dp(1)
        })
        if (primary) playButton = v
    }

    private fun attachDrag() {
        var startX = 0; var startY = 0; var downX = 0f; var downY = 0f; var moved = false
        panel?.setOnTouchListener { view, event ->
            val lp = params ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x; startY = lp.y; downX = event.rawX; downY = event.rawY; moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt(); val dy = (event.rawY - downY).toInt()
                    if (abs(dx) + abs(dy) > dp(5)) moved = true
                    lp.x = (startX - dx).coerceAtLeast(0)
                    lp.y = (startY + dy).coerceAtLeast(0)
                    runCatching { wm?.updateViewLayout(view, lp) }; true
                }
                MotionEvent.ACTION_UP -> moved
                else -> true
            }
        }
    }

    private fun connectPlayer() {
        if (future != null) return
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        future = MediaController.Builder(this, token).buildAsync()
        future?.addListener({
            runCatching { controller = future?.get(); controller?.addListener(listener); refresh() }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun refresh() {
        val metadata = controller?.currentMediaItem?.mediaMetadata
        title?.text = metadata?.title?.toString() ?: "Spotyme  •  اختر أغنية"
        artist?.text = metadata?.artist?.toString() ?: "Your music"
        val artUri = metadata?.artworkUri
        if (artUri != null) {
            val imageView = artwork ?: return
            val request = ImageRequest.Builder(this)
                .data(artUri)
                .placeholder(android.R.drawable.ic_media_play)
                .error(android.R.drawable.ic_media_play)
                .target(imageView)
                .build()
            imageLoader.enqueue(request)
        } else artwork?.setImageResource(android.R.drawable.ic_media_play)
        playButton?.text = if (controller?.isPlaying == true) "Ⅱ" else "▶"
    }

    override fun onDestroy() {
        controller?.removeListener(listener); future?.let { MediaController.releaseFuture(it) }
        future = null; controller = null
        runCatching { panel?.let { wm?.removeView(it) } }
        panel = null; super.onDestroy()
    }

    companion object { const val ACTION_STOP = "com.spotyme.player.FLOATING_STOP" }
}