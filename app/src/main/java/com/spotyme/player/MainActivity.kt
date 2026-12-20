package com.spotyme.player

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Neon = Color(0xFF1ED760)
private val Ink = Color(0xFF080D0A)
private val Panel = Color(0xFF131C16)
private val Muted = Color(0xFF9AA99E)

@Composable
private fun AlbumArtwork(track: Track, modifier: Modifier = Modifier, radius: Int = 12) {
    AndroidView(modifier = modifier, factory = { context -> ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; outlineProvider = android.view.ViewOutlineProvider.BACKGROUND; background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = radius * context.resources.displayMetrics.density } } }, update = { view -> view.setImageURI(track.albumArtUri); if (view.drawable == null) view.setImageResource(android.R.drawable.ic_media_play) })
}

class MainActivity : ComponentActivity() {
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) loadTracks()
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private var tracks by mutableStateOf<List<Track>>(emptyList())
    private var onlineTracks by mutableStateOf<List<Track>>(emptyList())
    private var onlineLoading by mutableStateOf(false)
    private var selected by mutableStateOf<Track?>(null)
    private var isPlaying by mutableStateOf(false)
    private var shuffleEnabled by mutableStateOf(false)
    private var repeatEnabled by mutableStateOf(false)
    private var lyricsText by mutableStateOf("")
    private var lyricsLoading by mutableStateOf(false)
    private var controller: MediaController? = null
    private var controllerFuture: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
    private var restoreAttempted = false

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            isPlaying = playing
            savePlaybackState()
        }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val id = mediaItem?.mediaId?.toLongOrNull()
            selected = (tracks + onlineTracks).firstOrNull { it.id == id } ?: selected
            savePlaybackState()
        }
        override fun onPlaybackStateChanged(playbackState: Int) {
            savePlaybackState()
        }
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { shuffleEnabled = shuffleModeEnabled }
        override fun onRepeatModeChanged(repeatMode: Int) { repeatEnabled = repeatMode == Player.REPEAT_MODE_ONE }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 13, 10)
        window.navigationBarColor = android.graphics.Color.rgb(8, 13, 10)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Neon, background = Ink, surface = Panel,
                onPrimary = Color.Black, onBackground = Color.White, onSurface = Color.White
            )) {
                SpotymeHome(
                    tracks = tracks, selected = selected, playing = isPlaying,
                    shuffleEnabled = shuffleEnabled, repeatEnabled = repeatEnabled,
                    onToggleShuffle = { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } },
                    onToggleRepeat = { controller?.let { it.repeatMode = if (it.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE } },
                    onPlay = ::playTrack,
                    onToggle = { controller?.let { if (it.isPlaying) it.pause() else it.play() } },
                    onPrevious = { controller?.seekToPreviousMediaItem() },
                    onNext = { controller?.seekToNextMediaItem() },
                    onRefresh = { loadTracks() },
                    onFloatingToggle = ::toggleFloatingPlayer,
                    lyrics = lyricsText, lyricsLoading = lyricsLoading,
                    onLyrics = ::loadLyrics,
                    onlineTracks = onlineTracks, onlineLoading = onlineLoading,
                    onSearchOnline = ::searchOnline, onPlayOnline = ::playOnlineTrack
                )
            }
        }

        val audioPermission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, audioPermission) == PackageManager.PERMISSION_GRANTED) loadTracks()
        else permission.launch(audioPermission)

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            try {
                controller = controllerFuture?.get()
                controller?.addListener(playerListener)
                restorePlaybackIfReady()
            } catch (_: Exception) { }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun searchOnline(query: String) {
        onlineLoading = true
        lifecycleScope.launch {
            val results = withContext(Dispatchers.IO) {
                runCatching { OnlineMusicRepository.search(query) }.getOrDefault(emptyList())
            }
            onlineTracks = results
            onlineLoading = false
        }
    }

    private fun playOnlineTrack(track: Track) {
        val player = controller ?: return
        val index = onlineTracks.indexOfFirst { it.id == track.id }
        if (index < 0) return
        selected = track
        player.setMediaItems(mediaItems(onlineTracks), index, 0L)
        player.prepare()
        player.play()
        savePlaybackState()
    }

    private fun loadLyrics(track: Track) {
        lyricsText = ""
        lyricsLoading = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { LyricsRepository.fetch(track) }.getOrNull()
            }
            lyricsText = result ?: "Lyrics are not available for this track right now."
            lyricsLoading = false
        }
    }

    private fun toggleFloatingPlayer() {
        val prefs = getSharedPreferences("spotyme_playback", MODE_PRIVATE)
        val enabled = prefs.getBoolean("floating_enabled", false)
        if (enabled) {
            prefs.edit().putBoolean("floating_enabled", false).apply()
            stopService(Intent(this, FloatingPlayerService::class.java))
        } else {
            prefs.edit().putBoolean("floating_enabled", true).apply()
            if (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)) {
                startService(Intent(this, FloatingPlayerService::class.java))
            } else {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val enabled = getSharedPreferences("spotyme_playback", MODE_PRIVATE).getBoolean("floating_enabled", false)
        if (enabled && (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this))) {
            startService(Intent(this, FloatingPlayerService::class.java))
        }
    }

    private fun loadTracks() {
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { MusicLibrary.read(this@MainActivity) }.getOrDefault(emptyList())
            }
            tracks = loaded
            if (selected == null) selected = loaded.firstOrNull()
            restorePlaybackIfReady()
        }
    }

    private fun mediaItems(source: List<Track> = tracks): List<MediaItem> = source.map { track ->
        MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(track.uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).setAlbumTitle(track.album).build())
            .build()
    }

    private fun playTrack(track: Track) {
        val player = controller ?: return
        val index = tracks.indexOfFirst { it.id == track.id }
        if (index < 0) return
        selected = track
        player.setMediaItems(mediaItems(), index, 0L)
        player.prepare()
        player.play()
        savePlaybackState()
    }

    private fun restorePlaybackIfReady() {
        val player = controller ?: return
        if (tracks.isEmpty() || restoreAttempted) return
        restoreAttempted = true
        val prefs = getSharedPreferences("spotyme_playback", MODE_PRIVATE)
        val savedId = prefs.getLong("track_id", -1L)
        val index = tracks.indexOfFirst { it.id == savedId }.let { if (it >= 0) it else 0 }
        selected = tracks[index]
        player.setMediaItems(mediaItems(), index, prefs.getLong("position_ms", 0L).coerceAtLeast(0L))
        player.prepare()
        isPlaying = false
    }

    private fun savePlaybackState() {
        val player = controller ?: return
        val currentId = player.currentMediaItem?.mediaId?.toLongOrNull() ?: selected?.id ?: return
        getSharedPreferences("spotyme_playback", MODE_PRIVATE).edit()
            .putLong("track_id", currentId)
            .putLong("position_ms", player.currentPosition.coerceAtLeast(0L))
            .apply()
    }

    override fun onStop() {
        savePlaybackState()
        super.onStop()
    }

    override fun onDestroy() {
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onDestroy()
    }
}

@Composable
private fun SpotymeHome(
    tracks: List<Track>, selected: Track?, playing: Boolean,
    shuffleEnabled: Boolean, repeatEnabled: Boolean, onToggleShuffle: () -> Unit, onToggleRepeat: () -> Unit,
    onPlay: (Track) -> Unit, onToggle: () -> Unit,
    onPrevious: () -> Unit, onNext: () -> Unit, onRefresh: () -> Unit, onFloatingToggle: () -> Unit,
    lyrics: String, lyricsLoading: Boolean, onLyrics: (Track) -> Unit,
    onlineTracks: List<Track>, onlineLoading: Boolean, onSearchOnline: (String) -> Unit, onPlayOnline: (Track) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var libraryView by remember { mutableStateOf("All") }
    var onlineMode by remember { mutableStateOf(false) }
    var showSongScreen by remember { mutableStateOf(false) }
    Scaffold(containerColor = Ink, bottomBar = {
        if (selected != null && !showSongScreen) {
            Surface(color = Color(0xF20D140F), shape = RoundedCornerShape(22.dp), tonalElevation = 8.dp, shadowElevation = 18.dp, border = androidx.compose.foundation.BorderStroke(1.dp, Neon.copy(alpha = 0.20f))) {
                MiniPlayer(
                    selected, playing, onToggle, onPrevious, onNext, lyrics, lyricsLoading, onLyrics,
                    onOpenTrack = { showSongScreen = true },
                    modifier = Modifier.navigationBarsPadding().padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 12.dp)
                )
            }
        }
    }) { padding ->
        if (showSongScreen && selected != null) {
            NowPlayingScreen(
                track = selected, playing = playing, shuffleEnabled = shuffleEnabled, repeatEnabled = repeatEnabled,
                onToggleShuffle = onToggleShuffle, onToggleRepeat = onToggleRepeat,
                onBack = { showSongScreen = false }, onToggle = onToggle,
                onPrevious = onPrevious, onNext = onNext,
                onLyrics = { onLyrics(selected) }, lyrics = lyrics, lyricsLoading = lyricsLoading
            )
        } else Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("spoty", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                Text("me", color = Neon, fontSize = 30.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onFloatingToggle) { Icon(Icons.Default.PictureInPictureAlt, "Floating player", tint = Neon) }
                IconButton(onClick = onRefresh) { Icon(Icons.Default.Sync, "Refresh library", tint = Neon) }
            }
            Text("YOUR MUSIC, YOUR FLOW  ✦", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp)
            Spacer(Modifier.height(24.dp))
            Text("Listen to", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
            Text("what moves you.", color = Neon, fontSize = 29.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Search your library", color = Muted) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = Neon) },
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Neon, unfocusedBorderColor = Color(0xFF344238),
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White
                ))
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !onlineMode, onClick = { onlineMode = false }, label = { Text("On device") })
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = onlineMode, onClick = { onlineMode = true }, label = { Text("Online") })
                if (onlineMode) {
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { onSearchOnline(query) }, enabled = query.isNotBlank() && !onlineLoading) {
                        Text(if (onlineLoading) "Searching…" else "Search")
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("All", "Recent", "Artists", "Albums", "Folders")) { view ->
                    FilterChip(
                        selected = libraryView == view,
                        onClick = { libraryView = view },
                        label = { Text(view) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF1B3423),
                            selectedLabelColor = Neon
                        )
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Your library", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("${tracks.size} TRACKS", color = Muted, fontSize = 10.sp)
            }
            Spacer(Modifier.height(10.dp))
            if (onlineMode) {
                if (onlineTracks.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(if (onlineLoading) "Searching online previews…" else "Search for a song to find playable previews.", color = Muted)
                    }
                } else LazyColumn(contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(onlineTracks, key = { it.id }) { track ->
                        TrackRow(track, selected?.id == track.id, onClick = { onPlayOnline(track); showSongScreen = true })
                    }
                }
            } else {
                val matching = tracks.filter {
                    it.title.contains(query, true) || it.artist.contains(query, true) ||
                        it.album.contains(query, true) || it.folder.contains(query, true)
                }
                val groups: List<Pair<String, List<Track>>> = when (libraryView) {
                    "Recent" -> listOf("Recently added" to matching.sortedByDescending { it.dateAdded })
                    "Artists" -> matching.groupBy { it.artist.ifBlank { "Unknown artist" } }.toSortedMap().toList()
                    "Albums" -> matching.groupBy { it.album.ifBlank { "Unknown album" } }.toSortedMap().toList()
                    "Folders" -> matching.groupBy { it.folder.ifBlank { "Music" } }.toSortedMap().toList()
                    else -> listOf("All songs" to matching)
                }
                if (matching.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(if (tracks.isEmpty()) "Your music will appear here after permission is granted." else "No matching tracks", color = Muted)
                    }
                } else LazyColumn(contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    groups.forEach { (groupName, groupTracks) ->
                        item(key = "section:" + groupName) {
                            Text(groupName, color = Neon, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp))
                        }
                        items(groupTracks, key = { it.id }) { track ->
                            TrackRow(track, selected?.id == track.id, onClick = { onPlay(track); showSongScreen = true })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackRow(track: Track, active: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).background(Color(0xFF1B3423), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            AlbumArtwork(track, Modifier.fillMaxSize(), 12)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(track.title, color = if (active) Neon else Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (active) Icon(Icons.Default.GraphicEq, null, tint = Neon)
    }
}

@Composable
private fun MiniPlayer(
    track: Track, playing: Boolean, onToggle: () -> Unit,
    onPrevious: () -> Unit, onNext: () -> Unit,
    lyrics: String, lyricsLoading: Boolean, onLyrics: (Track) -> Unit,
    onOpenTrack: () -> Unit, modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 66.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.weight(1f).clickable(onClick = onOpenTrack).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(46.dp).background(Color(0xFF1B3423), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                AlbumArtwork(track, Modifier.fillMaxSize(), 12)
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = onPrevious, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(27.dp))
        }
        Surface(
            onClick = onToggle, shape = CircleShape, color = Neon,
            modifier = Modifier.size(44.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.Black, modifier = Modifier.size(27.dp))
            }
        }
        IconButton(onClick = onNext, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(27.dp))
        }
    }
}

@Composable
private fun NowPlayingScreen(
    track: Track, playing: Boolean, shuffleEnabled: Boolean, repeatEnabled: Boolean,
    onToggleShuffle: () -> Unit, onToggleRepeat: () -> Unit, onBack: () -> Unit,
    onToggle: () -> Unit, onPrevious: () -> Unit, onNext: () -> Unit,
    onLyrics: () -> Unit, lyrics: String, lyricsLoading: Boolean
) {
    Column(
        Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.KeyboardArrowDown, "Back", tint = Color.White, modifier = Modifier.size(30.dp)) }
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("NOW PLAYING", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                Text("SPOTYME", color = Neon, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onLyrics) { Icon(Icons.Default.Lyrics, "Lyrics", tint = Neon) }
        }
        Spacer(Modifier.weight(0.7f))
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).padding(horizontal = 18.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF1ED760).copy(alpha = 0.22f), Color(0xFF0C3820), Color(0xFF17251B))),
                    RoundedCornerShape(28.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (track.albumArtUri != null) AlbumArtwork(track, Modifier.fillMaxSize(), 28) else Icon(Icons.Default.GraphicEq, null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(112.dp))
        }
        Spacer(Modifier.height(34.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.title, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = Muted, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
            }
            Icon(Icons.Default.FavoriteBorder, "Favorite", tint = Neon, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(28.dp))
        LinearProgressIndicator(
            progress = { 0f },
            modifier = Modifier.fillMaxWidth().height(4.dp),
            color = Neon, trackColor = Color(0xFF29372D)
        )
        Row(Modifier.fillMaxWidth().padding(top = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(" ", color = Muted, fontSize = 10.sp)
            Text("SPOTYME PLAYER", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onToggleShuffle) {
                Icon(Icons.Default.Shuffle, null, tint = if (shuffleEnabled) Neon else Muted)
                Spacer(Modifier.width(5.dp)); Text("Shuffle", color = if (shuffleEnabled) Neon else Muted, fontSize = 12.sp)
            }
            TextButton(onClick = onToggleRepeat) {
                Icon(Icons.Default.RepeatOne, null, tint = if (repeatEnabled) Neon else Muted)
                Spacer(Modifier.width(5.dp)); Text("Repeat one", color = if (repeatEnabled) Neon else Muted, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious, modifier = Modifier.size(54.dp)) {
                Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(34.dp))
            }
            Surface(onClick = onToggle, shape = CircleShape, color = Neon, modifier = Modifier.size(72.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.Black, modifier = Modifier.size(42.dp))
                }
            }
            IconButton(onClick = onNext, modifier = Modifier.size(54.dp)) {
                Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(34.dp))
            }
        }
        Spacer(Modifier.height(18.dp))
        Surface(
            onClick = onLyrics, color = Panel, shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lyrics, null, tint = Neon)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Song lyrics", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(if (lyricsLoading) "Finding lyrics…" else if (lyrics.isBlank()) "Tap to discover lyrics" else "Lyrics available", color = Muted, fontSize = 11.sp)
                }
                Icon(Icons.Default.ChevronRight, null, tint = Muted)
            }
        }
        Spacer(Modifier.weight(0.5f))
    }
}
