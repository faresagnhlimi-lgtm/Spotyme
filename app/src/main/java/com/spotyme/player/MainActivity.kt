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
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Neon = Color(0xFF1ED760)
private val Ink = Color(0xFF080D0A)
private val Panel = Color(0xFF131C16)
private val Muted = Color(0xFF9AA99E)

@Composable
private fun AlbumArtwork(track: Track, modifier: Modifier = Modifier, radius: Int = 12) {
    val shape = RoundedCornerShape(radius.dp)
    Box(modifier.clip(shape).background(Color(0xFF1B3423)), contentAlignment = Alignment.Center) {
        if (track.albumArtUri != null) {
            AsyncImage(
                model = track.albumArtUri,
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(shape)
            )
        } else {
            Icon(Icons.Default.GraphicEq, null, tint = Neon.copy(alpha = 0.8f), modifier = Modifier.size(24.dp))
        }
    }
}

class MainActivity : ComponentActivity() {
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) loadTracks()
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private var tracks by mutableStateOf<List<Track>>(emptyList())
    private var favorites by mutableStateOf<Set<Long>>(emptySet())
    private var language by mutableStateOf("ar")
    private var welcomeCompleted by mutableStateOf(false)
    private var onlineTracks by mutableStateOf<List<Track>>(emptyList())
    private var onlineLoading by mutableStateOf(false)
    private var selected by mutableStateOf<Track?>(null)
    private var isPlaying by mutableStateOf(false)
    private var playbackPositionMs by mutableStateOf(0L)
    private var playbackDurationMs by mutableStateOf(0L)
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

        val savedPrefs = getSharedPreferences("spotyme_playback", MODE_PRIVATE)
        favorites = savedPrefs.getStringSet("favorite_ids", emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        language = savedPrefs.getString("language", "ar") ?: "ar"
        welcomeCompleted = savedPrefs.getBoolean("welcome_completed", false)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Neon, background = Ink, surface = Panel,
                onPrimary = Color.Black, onBackground = Color.White, onSurface = Color.White
            )) {
                CompositionLocalProvider(LocalLayoutDirection provides if (language == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr) {
                SpotymeHome(
                    tracks = tracks, selected = selected, playing = isPlaying,
                    positionMs = playbackPositionMs, durationMs = playbackDurationMs,
                    favorites = favorites, language = language,
                    welcomeCompleted = welcomeCompleted,
                    onWelcomeCompleted = {
                        welcomeCompleted = true
                        savedPrefs.edit().putBoolean("welcome_completed", true).apply()
                    },
                    onFavorite = ::toggleFavorite,
                    onLanguage = { language = it; savedPrefs.edit().putString("language", it).apply() },
                    shuffleEnabled = shuffleEnabled, repeatEnabled = repeatEnabled,
                    onToggleShuffle = { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } },
                    onToggleRepeat = { controller?.let { it.repeatMode = if (it.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE } },
                    onPlay = ::playTrack,
                    onToggle = { controller?.let { if (it.isPlaying) it.pause() else it.play() } },
                    onSeek = { position -> controller?.seekTo(position); playbackPositionMs = position; savePlaybackState() },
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

        lifecycleScope.launch {
            while (isActive) {
                controller?.let { player ->
                    playbackPositionMs = player.currentPosition.coerceAtLeast(0L)
                    playbackDurationMs = player.duration.takeIf { it > 0L } ?: 0L
                }
                delay(500)
            }
        }
    }

    private fun toggleFavorite(track: Track) {
        favorites = if (track.id in favorites) favorites - track.id else favorites + track.id
        getSharedPreferences("spotyme_playback", MODE_PRIVATE).edit().putStringSet("favorite_ids", favorites.map { it.toString() }.toSet()).apply()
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
            .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).setAlbumTitle(track.album).setArtworkUri(track.albumArtUri).build())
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
private fun WelcomeScreen(language: String, onLanguage: (String) -> Unit, onContinue: () -> Unit) {
    val arabic = language == "ar"
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF164A2A), Color(0xFF09140D), Ink))), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp)
            .shadow(24.dp, RoundedCornerShape(30.dp), ambientColor = Neon.copy(alpha = 0.20f), spotColor = Neon.copy(alpha = 0.25f))
            .background(Color(0xE9111D15), RoundedCornerShape(30.dp)).padding(horizontal = 24.dp, vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(92.dp).shadow(22.dp, CircleShape, ambientColor = Neon.copy(alpha = 0.55f), spotColor = Neon.copy(alpha = 0.45f))
                .background(Brush.linearGradient(listOf(Neon, Color(0xFF087A3A))), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.GraphicEq, null, tint = Color.Black, modifier = Modifier.size(52.dp))
            }
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("spoty", color = Color.White, fontSize = 39.sp, fontWeight = FontWeight.Black)
                Text("me", color = Neon, fontSize = 39.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.height(8.dp))
            Text(if (arabic) "خيارك الأفضل للموسيقى" else "Your best choice for music", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(if (arabic) "كل موسيقاك، بتجربة أنيقة ونبض أخضر." else "All your music, wrapped in a smooth neon experience.", color = Muted, fontSize = 13.sp)
            Spacer(Modifier.height(28.dp))
            Text(if (arabic) "اختر اللغة" else "CHOOSE LANGUAGE", color = Muted, fontSize = 11.sp, letterSpacing = 1.5.sp)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("ar" to "العربية", "en" to "English").forEach { (code, label) ->
                    FilterChip(selected = language == code, onClick = { onLanguage(code) }, label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF1B482B), selectedLabelColor = Neon))
                }
            }
            Spacer(Modifier.height(26.dp))
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().height(54.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = Color.Black), shape = RoundedCornerShape(17.dp)) {
                Text(if (arabic) "ابدأ الاستماع" else "Start listening", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.width(8.dp)); Icon(Icons.Default.ArrowForward, null)
            }
        }
    }
}

@Composable
private fun SpotymeHome(
    tracks: List<Track>, selected: Track?, playing: Boolean,
    positionMs: Long, durationMs: Long,
    favorites: Set<Long>, language: String, welcomeCompleted: Boolean, onWelcomeCompleted: () -> Unit,
    onFavorite: (Track) -> Unit, onLanguage: (String) -> Unit,
    shuffleEnabled: Boolean, repeatEnabled: Boolean, onToggleShuffle: () -> Unit, onToggleRepeat: () -> Unit,
    onPlay: (Track) -> Unit, onToggle: () -> Unit, onSeek: (Long) -> Unit,
    onPrevious: () -> Unit, onNext: () -> Unit, onRefresh: () -> Unit, onFloatingToggle: () -> Unit,
    lyrics: String, lyricsLoading: Boolean, onLyrics: (Track) -> Unit,
    onlineTracks: List<Track>, onlineLoading: Boolean, onSearchOnline: (String) -> Unit, onPlayOnline: (Track) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var libraryView by remember { mutableStateOf("All") }
    var sortMode by remember { mutableStateOf("recent") }
    var onlineMode by remember { mutableStateOf(false) }
    var showSongScreen by remember { mutableStateOf(false) }
    var showWelcome by remember { mutableStateOf(!welcomeCompleted) }
    val arabic = language == "ar"
    if (showWelcome) { WelcomeScreen(language, onLanguage) { onWelcomeCompleted(); showWelcome = false }; return }
    Scaffold(containerColor = Ink, bottomBar = {
        if (selected != null && !showSongScreen) {
            Surface(color = Color(0xF20D140F), shape = RoundedCornerShape(22.dp), tonalElevation = 8.dp, shadowElevation = 18.dp, border = androidx.compose.foundation.BorderStroke(1.dp, Neon.copy(alpha = 0.20f))) {
                MiniPlayer(
                    selected, playing, positionMs, durationMs, onToggle, onPrevious, onNext, lyrics, lyricsLoading, onLyrics,
                    onOpenTrack = { showSongScreen = true },
                    modifier = Modifier.navigationBarsPadding().padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 12.dp)
                )
            }
        }
    }) { padding ->
        if (showSongScreen && selected != null) {
            NowPlayingScreen(
                track = selected, playing = playing, positionMs = positionMs, durationMs = durationMs,
                shuffleEnabled = shuffleEnabled, repeatEnabled = repeatEnabled,
                favorite = selected.id in favorites, onToggleFavorite = { onFavorite(selected) }, language = language,
                onToggleShuffle = onToggleShuffle, onToggleRepeat = onToggleRepeat,
                onBack = { showSongScreen = false }, onToggle = onToggle, onSeek = onSeek,
                onPrevious = onPrevious, onNext = onNext,
                onLyrics = { onLyrics(selected) }, lyrics = lyrics, lyricsLoading = lyricsLoading
            )
        } else Column(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF102719), Ink, Ink))).padding(padding).padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("spoty", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                Text("me", color = Neon, fontSize = 30.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onFloatingToggle) { Icon(Icons.Default.PictureInPictureAlt, "Floating player", tint = Neon) }
                IconButton(onClick = onRefresh) { Icon(Icons.Default.Sync, "Refresh library", tint = Neon) }
                TextButton(onClick = { onLanguage(if (arabic) "en" else "ar") }) {
                    Text(if (arabic) "EN" else "ع", color = Neon, fontWeight = FontWeight.Bold)
                }
            }
            Text(if (arabic) "عالمك الموسيقي" else "YOUR PERSONAL SOUNDTRACK", color = Muted, fontSize = 10.sp, letterSpacing = 1.6.sp)
            Spacer(Modifier.height(24.dp))
            Text(if (arabic) "أهلاً بك في" else "Good music starts", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Text(if (arabic) "موسيقاك." else "right here.", color = Neon, fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            if (tracks.isNotEmpty() && !onlineMode) {
                Text(if (arabic) "أُضيفت مؤخراً" else "RECENTLY ADDED", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(end = 4.dp)) {
                    items(tracks.sortedByDescending { it.dateAdded }.take(10), key = { "recent:${it.id}" }) { track ->
                        Column(Modifier.width(112.dp).clickable { onPlay(track); showSongScreen = true }) {
                            AlbumArtwork(track, Modifier.fillMaxWidth().aspectRatio(1f), 14)
                            Text(track.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
                            Text(track.artist, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text(if (arabic) "ابحث في مكتبتك" else "Search your library", color = Muted) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = Neon) },
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Neon, unfocusedBorderColor = Color(0xFF344238),
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White
                ))
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !onlineMode, onClick = { onlineMode = false }, label = { Text(if (arabic) "الهاتف" else "On device") })
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = onlineMode, onClick = { onlineMode = true }, label = { Text(if (arabic) "الإنترنت" else "Online") })
                if (onlineMode) {
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { onSearchOnline(query) }, enabled = query.isNotBlank() && !onlineLoading) {
                        Text(if (onlineLoading) { if (arabic) "جارٍ البحث…" else "Searching…" } else { if (arabic) "بحث" else "Search" })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("All", "Recent", "Artists", "Albums", "Folders", "Favorites")) { view ->
                    FilterChip(
                        selected = libraryView == view,
                        onClick = { libraryView = view },
                        label = { Text(if (arabic) when (view) { "All" -> "الكل"; "Recent" -> "الأخيرة"; "Artists" -> "الفنانون"; "Albums" -> "الألبومات"; "Folders" -> "المجلدات"; else -> "المفضلة" } else view) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF1B3423),
                            selectedLabelColor = Neon
                        )
                    )
                }
            }
            if (!onlineMode && libraryView == "All") {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (arabic) "ترتيب:" else "Sort:", color = Muted, fontSize = 12.sp)
                    FilterChip(selected = sortMode == "recent", onClick = { sortMode = "recent" },
                        label = { Text(if (arabic) "الأحدث" else "Recently added") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF1B3423), selectedLabelColor = Neon))
                    FilterChip(selected = sortMode == "title", onClick = { sortMode = "title" },
                        label = { Text(if (arabic) "الاسم" else "Title") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF1B3423), selectedLabelColor = Neon))
                    FilterChip(selected = sortMode == "artist", onClick = { sortMode = "artist" },
                        label = { Text(if (arabic) "الفنان" else "Artist") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF1B3423), selectedLabelColor = Neon))
                }
            }
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (arabic) "مكتبتك الموسيقية" else "Your library", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(if (arabic) "${tracks.size} أغنية" else "${tracks.size} TRACKS", color = Muted, fontSize = 10.sp)
            }
            Spacer(Modifier.height(10.dp))
            if (onlineMode) {
                if (onlineTracks.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(if (onlineLoading) { if (arabic) "جارٍ البحث عن معاينات…" else "Searching online previews…" } else { if (arabic) "ابحث عن أغنية لتشغيل معاينة." else "Search for a song to find playable previews." }, color = Muted)
                    }
                } else LazyColumn(contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(onlineTracks, key = { it.id }) { track ->
                        TrackRow(track, selected?.id == track.id, favorites.contains(track.id), onFavorite = { onFavorite(track) }, onClick = { onPlayOnline(track); showSongScreen = true })
                    }
                }
            } else {
                val matching = tracks.filter {
                    (libraryView != "Favorites" || it.id in favorites) &&
                        (it.title.contains(query, true) || it.artist.contains(query, true) ||
                        it.album.contains(query, true) || it.folder.contains(query, true))
                }
                val sortedMatching = when (sortMode) {
                    "title" -> matching.sortedBy { it.title.lowercase() }
                    "artist" -> matching.sortedBy { it.artist.lowercase() }
                    else -> matching.sortedByDescending { it.dateAdded }
                }
                val groups: List<Pair<String, List<Track>>> = when (libraryView) {
                    "Recent" -> listOf((if (arabic) "أضيفت مؤخراً" else "Recently added") to matching.sortedByDescending { it.dateAdded })
                    "Favorites" -> listOf((if (arabic) "أغانيك المفضلة" else "Your favorites") to matching.filter { it.id in favorites })
                    "Artists" -> matching.groupBy { it.artist.ifBlank { "Unknown artist" } }.toSortedMap().toList()
                    "Albums" -> matching.groupBy { it.album.ifBlank { "Unknown album" } }.toSortedMap().toList()
                    "Folders" -> matching.groupBy { it.folder.ifBlank { "Music" } }.toSortedMap().toList()
                    else -> listOf((if (arabic) "كل الأغاني" else "All songs") to sortedMatching)
                }
                if (matching.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(if (tracks.isEmpty()) { if (arabic) "ستظهر موسيقاك هنا بعد منح الإذن." else "Your music will appear here after permission is granted." }
                            else if (libraryView == "Favorites") { if (arabic) "لم تضف أي أغنية للمفضلة بعد" else "No favorite songs yet" }
                            else { if (arabic) "لا توجد نتائج مطابقة" else "No matching tracks" }, color = Muted)
                    }
                } else LazyColumn(contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    groups.forEach { (groupName, groupTracks) ->
                        item(key = "section:" + groupName) {
                            Text(groupName, color = Neon, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp))
                        }
                        items(groupTracks, key = { it.id }) { track ->
                            TrackRow(track, selected?.id == track.id, favorites.contains(track.id), onFavorite = { onFavorite(track) }, onClick = { onPlay(track); showSongScreen = true })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackRow(track: Track, active: Boolean, favorite: Boolean, onFavorite: () -> Unit, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).background(Color(0xFF1B3423), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            AlbumArtwork(track, Modifier.fillMaxSize(), 12)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(track.title, color = if (active) Neon else Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onFavorite, modifier = Modifier.size(36.dp)) { Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorite", tint = if (favorite) Neon else Muted, modifier = Modifier.size(19.dp)) }
        if (active) Icon(Icons.Default.GraphicEq, null, tint = Neon)
    }
}

@Composable
private fun MiniPlayer(
    track: Track, playing: Boolean, positionMs: Long, durationMs: Long, onToggle: () -> Unit,
    onPrevious: () -> Unit, onNext: () -> Unit,
    lyrics: String, lyricsLoading: Boolean, onLyrics: (Track) -> Unit,
    onOpenTrack: () -> Unit, modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 62.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(onClick = onOpenTrack).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                AlbumArtwork(track, Modifier.size(46.dp), 12)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = onPrevious, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(25.dp))
            }
            Surface(onClick = onToggle, shape = CircleShape, color = Neon, modifier = Modifier.size(42.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.Black, modifier = Modifier.size(26.dp))
                }
            }
            IconButton(onClick = onNext, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(25.dp))
            }
        }
        LinearProgressIndicator(
            progress = { if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(2.dp).padding(horizontal = 2.dp),
            color = Neon, trackColor = Color(0xFF29372D)
        )
    }
}

@Composable
private fun NowPlayingScreen(
    track: Track, playing: Boolean, positionMs: Long, durationMs: Long,
    shuffleEnabled: Boolean, repeatEnabled: Boolean,
    favorite: Boolean, onToggleFavorite: () -> Unit, language: String,
    onToggleShuffle: () -> Unit, onToggleRepeat: () -> Unit, onBack: () -> Unit,
    onToggle: () -> Unit, onSeek: (Long) -> Unit, onPrevious: () -> Unit, onNext: () -> Unit,
    onLyrics: () -> Unit, lyrics: String, lyricsLoading: Boolean
) {
    var scrubFraction by remember(track.id) { mutableFloatStateOf(if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f) }
    var scrubbing by remember(track.id) { mutableStateOf(false) }
    LaunchedEffect(positionMs, durationMs, scrubbing) {
        if (!scrubbing) scrubFraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    }
    val arabic = language == "ar"
    Column(
        Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF12351F), Ink, Color(0xFF050806)))).statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.KeyboardArrowDown, "Back", tint = Color.White, modifier = Modifier.size(30.dp)) }
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (arabic) "يعمل الآن" else "NOW PLAYING", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                Text("SPOTYME", color = Neon, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onLyrics) { Icon(Icons.Default.Lyrics, "Lyrics", tint = Neon) }
        }
        Spacer(Modifier.weight(0.7f))
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).padding(horizontal = 18.dp)
                .shadow(24.dp, RoundedCornerShape(28.dp), ambientColor = Neon.copy(alpha = 0.28f), spotColor = Neon.copy(alpha = 0.32f))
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
            IconButton(onClick = onToggleFavorite) { Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorite", tint = if (favorite) Neon else Muted, modifier = Modifier.size(26.dp)) }
        }
        Spacer(Modifier.height(28.dp))
        Slider(
            value = scrubFraction,
            onValueChange = { scrubFraction = it; scrubbing = true },
            onValueChangeFinished = {
                if (durationMs > 0L) onSeek((scrubFraction * durationMs).toLong())
                scrubbing = false
            },
            enabled = durationMs > 0L,
            modifier = Modifier.fillMaxWidth().height(30.dp),
            colors = SliderDefaults.colors(thumbColor = Neon, activeTrackColor = Neon, inactiveTrackColor = Color(0xFF29372D))
        )
        Row(Modifier.fillMaxWidth().padding(top = 1.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatPlaybackTime(if (scrubbing) (scrubFraction * durationMs).toLong() else positionMs), color = Muted, fontSize = 10.sp)
            Text(formatPlaybackTime(durationMs), color = Muted, fontSize = 10.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onToggleShuffle) {
                Icon(Icons.Default.Shuffle, null, tint = if (shuffleEnabled) Neon else Muted)
                Spacer(Modifier.width(5.dp)); Text(if (arabic) "عشوائي" else "Shuffle", color = if (shuffleEnabled) Neon else Muted, fontSize = 12.sp)
            }
            TextButton(onClick = onToggleRepeat) {
                Icon(Icons.Default.RepeatOne, null, tint = if (repeatEnabled) Neon else Muted)
                Spacer(Modifier.width(5.dp)); Text(if (arabic) "تكرار الأغنية" else "Repeat one", color = if (repeatEnabled) Neon else Muted, fontSize = 12.sp)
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
                    Text(if (arabic) "كلمات الأغنية" else "Song lyrics", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(if (lyricsLoading) { if (arabic) "جارٍ البحث عن الكلمات…" else "Finding lyrics…" } else if (lyrics.isBlank()) { if (arabic) "اضغط للبحث عن الكلمات" else "Tap to discover lyrics" } else { if (arabic) "الكلمات متاحة" else "Lyrics available" }, color = Muted, fontSize = 11.sp)
                }
                Icon(Icons.Default.ChevronRight, null, tint = Muted)
            }
        }
        Spacer(Modifier.weight(0.5f))
    }
}

private fun formatPlaybackTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds.coerceAtLeast(0L) / 1000L)
    return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}
