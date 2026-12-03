@file:OptIn(ExperimentalLayoutApi::class)

package com.localstash.app

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A playback quality: the original file, or one of Stash's live transcodes. */
data class Quality(val label: String, val resolution: String?, val height: Int)

private val transcodes = listOf(
    Quality("4K", "FOUR_K", 2160),
    Quality("1080p", "FULL_HD", 1080),
    Quality("720p", "STANDARD_HD", 720),
    Quality("480p", "STANDARD", 480),
    Quality("240p", "LOW", 240),
)
private val source = Quality("Source", null, Int.MAX_VALUE)

/** Source plus every transcode below the file's own resolution. */
private fun qualitiesFor(d: SceneDetail): List<Quality> {
    val h = minOf(d.width, d.height).let { if (it <= 0) Int.MAX_VALUE else it }
    return listOf(source) + transcodes.filter { it.height < h }
}

enum class Sizing(val label: String, val scale: Float) {
    Fit("Fit", 1f), Fill("Fill / crop", 1f), Zoom110("Zoom 110%", 1.1f), Zoom125("Zoom 125%", 1.25f), Stretch("Stretch", 1f)
}

/** Choices that should carry from one video to the next while the app is open. */
private object PlaybackSession {
    var qualityLabel: String? = null
    var sizing = Sizing.Fit
    var speed = 1f
}

private fun streamUrl(id: String, q: Quality): String =
    if (q.resolution == null) Stash.path("scene/$id/stream")
    else Stash.path("scene/$id/stream.m3u8?resolution=${q.resolution}")

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun SceneScreen(entry: Entry, s: Screen.Scene) {
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf(entry.store["detail"] as? SceneDetail) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }

    LaunchedEffect(s.id, attempt) {
        if (detail == null) {
            loadError = null
            try {
                detail = Repo.scene(s.id).also { entry.store["detail"] = it }
            } catch (e: StashException) {
                loadError = AppState.handle(e)
            }
        }
    }

    val player = remember {
        ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(Stash.http)))
            .build()
    }
    var quality by remember { mutableStateOf(source) }
    var sizing by remember { mutableStateOf(PlaybackSession.sizing) }
    var speed by remember { mutableStateOf(PlaybackSession.speed) }
    var playError by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var portraitFull by rememberSaveable { mutableStateOf(false) }
    var controlsShown by remember { mutableStateOf(true) }
    var rating by remember { mutableStateOf<Int?>(null) }
    var rateOpen by remember { mutableStateOf(false) }

    fun saveRating(next: Int?) {
        val before = rating
        rating = next
        scope.launch {
            try {
                Repo.rate(s.id, next)
                entry.store.remove("detail")
            } catch (e: StashException) {
                rating = before
                notice = "Could not save the rating: ${AppState.handle(e)}"
            }
        }
    }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val fullscreen = landscape || portraitFull

    fun start(q: Quality, positionMs: Long, play: Boolean = true) {
        quality = q
        playError = null
        val item = MediaItem.Builder().setUri(streamUrl(s.id, q))
            .apply { if (q.resolution != null) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .build()
        player.setMediaItem(item, positionMs.coerceAtLeast(0))
        player.playbackParameters = PlaybackParameters(speed)
        player.prepare()
        player.playWhenReady = play
    }

    // Start playback once the scene is known.
    LaunchedEffect(detail) {
        val d = detail ?: return@LaunchedEffect
        if (player.mediaItemCount > 0) return@LaunchedEffect
        rating = d.rating100
        AudioPlayer.pause()
        val options = qualitiesFor(d)
        val wanted = PlaybackSession.qualityLabel ?: if (Prefs.preferTranscode) "720p" else "Source"
        // A remembered choice above this file's resolution falls back to the best available.
        val pick = options.firstOrNull { it.label == wanted }
            ?: transcodes.firstOrNull { t -> t.label == wanted }?.let { w -> options.firstOrNull { it.height <= w.height } }
            ?: source
        val startAt = s.startAt ?: d.resumeTime.takeIf { it > 0 && (d.duration <= 0 || it < d.duration - 5) } ?: 0.0
        start(pick, (startAt * 1000).toLong())
    }

    // If the phone can't decode the original file, fall back to a transcode once.
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val d = detail
                if (quality.resolution == null && d != null) {
                    val fallback = qualitiesFor(d).firstOrNull { it.resolution != null && it.height <= 1080 }
                        ?: Quality("Original (transcoded)", "ORIGINAL", 0)
                    notice = "This phone can't play the original file, so Stash is transcoding it (${fallback.label})."
                    start(fallback, player.currentPosition)
                } else {
                    playError = "Playback failed: ${error.errorCodeName.lowercase().replace('_', ' ')}"
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // Save resume position to Stash while playing, and count the play once.
    LaunchedEffect(detail) {
        val d = detail ?: return@LaunchedEffect
        var watched = 0.0
        var counted = false
        var lastSaved = -1L
        while (true) {
            delay(5000)
            if (!Prefs.trackActivity) continue
            if (player.isPlaying) watched += 5.0
            val pos = player.currentPosition
            if (pos != lastSaved && (player.isPlaying || watched > 0)) {
                lastSaved = pos
                val played = watched
                watched = 0.0
                try {
                    Repo.saveActivity(d.id, pos / 1000.0, played)
                    if (!counted && pos > 0) {
                        counted = true
                        Repo.addPlay(d.id)
                    }
                } catch (e: StashException) {
                    // Progress tracking is best-effort; playback carries on.
                }
            }
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(player, lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) player.pause() }
        lifecycle.addObserver(obs)
        onDispose {
            lifecycle.removeObserver(obs)
            val d = detail
            val pos = player.currentPosition
            val dur = player.duration
            if (d != null && Prefs.trackActivity && pos > 0) {
                // Finished videos reset to the start, like the Stash web player.
                val resume = if (dur > 0 && pos >= dur - 5000) 0.0 else pos / 1000.0
                AppState.scope.launch {
                    try {
                        Repo.saveActivity(d.id, resume, 0.0)
                    } catch (e: StashException) {
                        // Best-effort.
                    }
                }
            }
            player.release()
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Immersive mode follows fullscreen.
    DisposableEffect(fullscreen) {
        val window = activity?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (fullscreen) {
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    // The player view reports its own idea of fullscreen (including when we sync its
    // button state), so this is written as "make it so" rather than a toggle.
    val fullscreenNow by rememberUpdatedState(fullscreen)
    val landscapeNow by rememberUpdatedState(landscape)
    fun setFullscreen(want: Boolean) {
        if (want == fullscreenNow) return
        val d = detail
        if (!want) {
            portraitFull = false
            if (landscapeNow) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else if (d != null && d.height > d.width) {
            portraitFull = true
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
    BackHandler(enabled = fullscreen) { setFullscreen(false) }

    val playerBox: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.background(Color.Black).clipToBounds()) {
            AndroidView(
                factory = { c ->
                    PlayerView(c).apply {
                        this.player = player
                        keepScreenOn = true
                        setShowNextButton(false)
                        setShowPreviousButton(false)
                        setShowSubtitleButton(false)
                        controllerShowTimeoutMs = 3500
                        setFullscreenButtonClickListener { want -> setFullscreen(want) }
                        setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v ->
                            controlsShown = v == android.view.View.VISIBLE
                        })
                    }
                },
                update = { v ->
                    v.resizeMode = when (sizing) {
                        Sizing.Fill -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        Sizing.Stretch -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                    v.setFullscreenButtonState(fullscreen)
                    v.videoSurfaceView?.let { it.scaleX = sizing.scale; it.scaleY = sizing.scale }
                },
                modifier = Modifier.fillMaxSize(),
            )
            val err = playError
            if (err != null) {
                Column(
                    Modifier.align(Alignment.Center).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.75f)).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(err, color = Color.White, fontSize = 14.sp)
                    Pill("Try again") { start(quality, player.currentPosition) }
                }
            }
            if (fullscreen && controlsShown) {
                detail?.let { d ->
                    Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayerOptions(d, quality, speed, sizing, compact = true,
                            onQuality = { PlaybackSession.qualityLabel = it.label; start(it, player.currentPosition, player.playWhenReady) },
                            onSpeed = { speed = it; PlaybackSession.speed = it; player.playbackParameters = PlaybackParameters(it) },
                            onSizing = { sizing = it; PlaybackSession.sizing = it })
                    }
                }
            }
        }
    }

    if (fullscreen) {
        playerBox(Modifier.fillMaxSize())
        return
    }

    if (rateOpen) RateDialog(rating, onDismiss = { rateOpen = false }) { rateOpen = false; saveRating(it) }

    Frame(dock = {
        DockNav()
        // Rating is changed in a dialog rather than directly in the dock, so a stray thumb can't alter it.
        val stars = rating?.let { (it + 10) / 20 } ?: 0
        Row(
            Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(27.dp)).background(C.raised)
                .clickable(onClickLabel = "Change rating", role = Role.Button) { rateOpen = true },
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            if (stars == 0) {
                Icon(Icons.Rounded.StarBorder, null, tint = C.muted, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text("Rate", fontSize = 15.sp, color = C.text)
            } else {
                (1..5).forEach { n ->
                    Icon(
                        if (n <= stars) Icons.Rounded.Star else Icons.Rounded.StarBorder, null,
                        tint = if (n <= stars) C.accent else C.muted, modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }) {
        Column(Modifier.fillMaxSize()) {
            val d = detail
            val ratio = d?.takeIf { it.width > 0 && it.height > 0 }?.let { (it.width.toFloat() / it.height).coerceIn(1f, 2.4f) } ?: (16f / 9f)
            playerBox(Modifier.fillMaxWidth().aspectRatio(ratio))
            if (d == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val err = loadError
                    if (err != null) ErrorBox(err) { attempt++ } else CircularProgressIndicator()
                }
                return@Column
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 14.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(d.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 27.sp, letterSpacing = (-0.3).sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        d.studio?.let { st ->
                            Text(
                                st.name, color = C.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { Nav.push(Screen.Entity(st)) }.padding(vertical = 6.dp),
                            )
                        }
                        Text(
                            listOf(d.date, if (d.duration > 0) fmtDuration(d.duration) else "", d.fileInfo).filter { it.isNotBlank() }.joinToString(" · "),
                            color = C.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    notice?.let { Text(it, color = C.muted, fontSize = 12.sp, lineHeight = 17.sp) }
                }

                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayerOptions(d, quality, speed, sizing, compact = false,
                        onQuality = { PlaybackSession.qualityLabel = it.label; notice = null; start(it, player.currentPosition, player.playWhenReady) },
                        onSpeed = { speed = it; PlaybackSession.speed = it; player.playbackParameters = PlaybackParameters(it) },
                        onSizing = { sizing = it; PlaybackSession.sizing = it })
                }

                if (d.markers.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionLabel("Markers", Modifier.padding(horizontal = 16.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(d.markers, key = { it.id }) { m ->
                                Column(
                                    Modifier.width(132.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Jump to marker") {
                                        player.seekTo((m.seconds * 1000).toLong())
                                        player.play()
                                    },
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(C.thumb)) {
                                        if (m.image != null) AsyncImage(m.image, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                    }
                                    Text(m.title.ifBlank { "Marker" }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(fmtDuration(m.seconds), fontSize = 12.sp, color = C.muted)
                                }
                            }
                        }
                    }
                }

                if (d.performers.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionLabel(Kind.PERFORMER.label, Modifier.padding(horizontal = 16.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(d.performers, key = { it.id }) { p ->
                                Column(
                                    Modifier.width(76.dp).clip(RoundedCornerShape(12.dp)).clickable { openItem(p) },
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Thumb(p, Modifier.size(68.dp), corner = 34.dp)
                                    Text(p.title, fontSize = 12.sp, maxLines = 2, lineHeight = 15.sp, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                            }
                        }
                    }
                }

                RefSection(Kind.GROUP.label, d.groups) { Nav.push(Screen.Entity(it)) }
                RefSection(Kind.TAG.label, d.tags) { Nav.push(Screen.Entity(it)) }
                RefSection(Kind.GALLERY.label, d.galleries) { Nav.push(Screen.Browse(Kind.IMAGE, title = it.name, parent = it)) }

                if (d.details.isNotBlank()) {
                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionLabel("Details")
                        Text(d.details, fontSize = 14.sp, lineHeight = 21.sp, color = C.text.copy(alpha = 0.88f))
                    }
                }
            }
        }
    }
}

@Composable
private fun RateDialog(current: Int?, onDismiss: () -> Unit, onRate: (Int?) -> Unit) {
    val stars = current?.let { (it + 10) / 20 } ?: 0
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.card,
        title = { Text("Rate this scene") },
        text = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                (1..5).forEach { n ->
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).clickable(onClickLabel = "$n of 5 stars", role = Role.Button) { onRate(n * 20) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (n <= stars) Icons.Rounded.Star else Icons.Rounded.StarBorder, "$n of 5 stars",
                            tint = if (n <= stars) C.accent else C.muted, modifier = Modifier.size(34.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Cancel") } },
        dismissButton = { if (current != null) TextButton({ onRate(null) }) { Text("Clear rating") } },
    )
}

@Composable
private fun RefSection(label: String, refs: List<Ref>, onClick: (Ref) -> Unit) {
    if (refs.isEmpty()) return
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            refs.forEach { r -> Pill(r.name) { onClick(r) } }
        }
    }
}

@Composable
private fun PlayerOptions(
    d: SceneDetail, quality: Quality, speed: Float, sizing: Sizing, compact: Boolean,
    onQuality: (Quality) -> Unit, onSpeed: (Float) -> Unit, onSizing: (Sizing) -> Unit,
) {
    val options = remember(d) { qualitiesFor(d) }
    OptionMenu("Quality", quality.label, compact, options.map { it.label to (it == quality) }) { onQuality(options[it]) }
    val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    val speedLabel = { v: Float -> if (v == 1f) "1x" else "${v.toString().trimEnd('0').trimEnd('.')}x" }
    OptionMenu("Speed", speedLabel(speed), compact, speeds.map { speedLabel(it) to (it == speed) }) { onSpeed(speeds[it]) }
    OptionMenu("Size", sizing.label, compact, Sizing.entries.map { it.label to (it == sizing) }) { onSizing(Sizing.entries[it]) }
}

@Composable
private fun OptionMenu(label: String, value: String, compact: Boolean, options: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Column(
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(if (compact) Color.Black.copy(alpha = 0.6f) else C.card)
                .clickable(onClickLabel = "Change $label", role = Role.Button) { open = true }
                .padding(horizontal = 14.dp, vertical = if (compact) 8.dp else 9.dp),
        ) {
            if (!compact) Text(label, fontSize = 11.sp, color = C.muted)
            Text(if (compact) "$label · $value" else value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
        }
        DropdownMenu(open, { open = false }, containerColor = C.card) {
            options.forEachIndexed { i, (name, selected) ->
                DropdownMenuItem(
                    text = { Text(name, color = if (selected) C.accent else C.text, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
                    onClick = { open = false; onPick(i) },
                )
            }
        }
    }
    if (!compact) Spacer(Modifier.width(0.dp))
}
