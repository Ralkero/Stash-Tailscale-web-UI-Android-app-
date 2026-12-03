@file:OptIn(ExperimentalLayoutApi::class)

package com.localstash.app

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.json.JSONArray
import org.json.JSONObject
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
    var editing by remember { mutableStateOf<Field?>(null) }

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
    LaunchedEffect(detail != null) {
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

    val editDetail = detail
    val editField = editing
    if (editDetail != null && editField != null) {
        SceneFieldEditor(editDetail, editField, onDismiss = { editing = null }) {
            editing = null
            scope.launch {
                try {
                    detail = Repo.scene(s.id).also { entry.store["detail"] = it }
                } catch (e: StashException) {
                    notice = AppState.handle(e)
                }
            }
        }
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
                // Everything below the player that comes from Stash's metadata can be tapped to edit it.
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        d.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 27.sp, letterSpacing = (-0.3).sp,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Edit title") { editing = Field.Title },
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.Center) {
                        MetaText(d.studio?.name ?: "+ ${Kind.STUDIO.singular.replaceFirstChar { it.uppercase() }}", d.studio != null, "Edit ${Kind.STUDIO.singular}") { editing = Field.Studio }
                        MetaText(d.date.ifBlank { "+ Date" }, false, "Edit date") { editing = Field.Date }
                        Text(
                            listOf(if (d.duration > 0) fmtDuration(d.duration) else "", d.fileInfo).filter { it.isNotBlank() }.joinToString(" · "),
                            color = C.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 10.dp),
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

                run {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionLabel(Kind.PERFORMER.label, Modifier.padding(horizontal = 16.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            item(key = "add") {
                                Column(
                                    Modifier.width(76.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Edit performers") { editing = Field.Performers },
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(Modifier.size(68.dp).clip(CircleShape).border(1.dp, C.line, CircleShape), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.Add, null, tint = C.muted)
                                    }
                                    Text(if (d.performers.isEmpty()) "Add" else "Edit", fontSize = 12.sp, color = C.muted)
                                }
                            }
                            items(d.performers, key = { it.id }) { p ->
                                Column(
                                    Modifier.width(76.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Edit performers") { editing = Field.Performers },
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Thumb(p, Modifier.size(68.dp), corner = 34.dp)
                                    Text(p.title, fontSize = 12.sp, maxLines = 2, lineHeight = 15.sp, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                            }
                        }
                    }
                }

                EditableSection(Kind.GROUP.label, d.groups, "Add ${Kind.GROUP.singular}") { editing = Field.Groups }
                EditableSection(Kind.TAG.label, d.tags, "Add ${Kind.TAG.singular}") { editing = Field.Tags }
                EditableSection(Kind.GALLERY.label, d.galleries, "Add gallery") { editing = Field.Galleries }

                Column(
                    Modifier.fillMaxWidth().clickable(onClickLabel = "Edit details") { editing = Field.Details }.padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SectionLabel("Details")
                    if (d.details.isNotBlank()) Text(d.details, fontSize = 14.sp, lineHeight = 21.sp, color = C.text.copy(alpha = 0.88f))
                    else Text("+ Add details", fontSize = 14.sp, color = C.muted)
                }
                Text(
                    "Tap any detail to change it. Open a performer, ${Kind.TAG.singular} or other item from its editor.",
                    fontSize = 12.sp, color = C.muted, modifier = Modifier.padding(horizontal = 16.dp),
                )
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
private fun MetaText(text: String, accent: Boolean, label: String, onClick: () -> Unit) {
    Text(
        text, color = if (accent) C.accent else C.muted, fontSize = 14.sp,
        fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = label, role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
    )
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

// ---------------------------------------------------------------------------
// Metadata editing
// ---------------------------------------------------------------------------

/** Which piece of scene metadata is being edited. */
enum class Field { Title, Date, Details, Studio, Performers, Groups, Tags, Galleries }

private fun Field.kind(): Kind? = when (this) {
    Field.Studio -> Kind.STUDIO
    Field.Performers -> Kind.PERFORMER
    Field.Groups -> Kind.GROUP
    Field.Tags -> Kind.TAG
    Field.Galleries -> Kind.GALLERY
    else -> null
}

private fun Field.current(d: SceneDetail): List<Ref> = when (this) {
    Field.Studio -> listOfNotNull(d.studio)
    Field.Performers -> d.performers.map { Ref(Kind.PERFORMER, it.id, it.title) }
    Field.Groups -> d.groups
    Field.Tags -> d.tags
    Field.Galleries -> d.galleries
    else -> emptyList()
}

/** The SceneUpdateInput fields that set this field to [refs]. */
private fun Field.input(d: SceneDetail, refs: List<Ref>): JSONObject {
    val ids = JSONArray(refs.map { it.id })
    return when (this) {
        Field.Studio -> JSONObject().put("studio_id", refs.firstOrNull()?.id ?: JSONObject.NULL)
        Field.Performers -> JSONObject().put("performer_ids", ids)
        Field.Tags -> JSONObject().put("tag_ids", ids)
        Field.Galleries -> JSONObject().put("gallery_ids", ids)
        Field.Groups -> JSONObject().put("groups", JSONArray(refs.map { r ->
            JSONObject().put("group_id", r.id).put("scene_index", d.groupIndex[r.id] ?: JSONObject.NULL)
        }))
        else -> JSONObject()
    }
}

private val datePattern = Regex("""\d{4}-\d{2}-\d{2}""")

/** Opens the right editor for [field] and saves the result to Stash. */
@Composable
fun SceneFieldEditor(d: SceneDetail, field: Field, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    fun save(input: JSONObject) {
        saving = true
        error = null
        scope.launch {
            try {
                Repo.updateScene(d.id, input)
                onSaved()
            } catch (e: StashException) {
                error = "Could not save: ${AppState.handle(e)}"
            }
            saving = false
        }
    }
    when (field) {
        Field.Title -> TextFieldDialog("Title", d.rawTitle, false, "Leave empty to show the file name", error, saving, onDismiss) {
            save(JSONObject().put("title", it.trim()))
        }
        Field.Date -> TextFieldDialog("Date", d.date, false, "YYYY-MM-DD, or empty for no date", error, saving, onDismiss) {
            val v = it.trim()
            if (v.isNotEmpty() && !datePattern.matches(v)) error = "Use the form 2024-05-31."
            else save(JSONObject().put("date", if (v.isEmpty()) JSONObject.NULL else v))
        }
        Field.Details -> TextFieldDialog("Details", d.details, true, "", error, saving, onDismiss) {
            save(JSONObject().put("details", it.trim()))
        }
        else -> RefEditorDialog(
            kind = field.kind()!!,
            initial = field.current(d),
            single = field == Field.Studio,
            error = error, saving = saving,
            onDismiss = onDismiss,
            onOpen = { r ->
                onDismiss()
                if (r.kind == Kind.GALLERY) Nav.push(Screen.Browse(Kind.IMAGE, title = r.name, parent = r))
                else Nav.push(Screen.Entity(r))
            },
        ) { refs -> save(field.input(d, refs)) }
    }
}

@Composable
private fun TextFieldDialog(
    label: String, initial: String, multiline: Boolean, hint: String, error: String?, saving: Boolean,
    onDismiss: () -> Unit, onSave: (String) -> Unit,
) {
    // Cursor starts at the end, ready to add to or delete from the current value.
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val text = value.text
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.card,
        title = { Text("Edit ${label.lowercase()}") },
        text = {
            OutlinedTextField(
                value, { value = it }, label = { Text(label) },
                trailingIcon = if (text.isEmpty()) null else {
                    { IconButton({ value = TextFieldValue("") }) { Icon(Icons.Rounded.Close, "Clear ${label.lowercase()}", tint = C.muted) } }
                },
                singleLine = !multiline, minLines = if (multiline) 4 else 1, maxLines = if (multiline) 10 else 1,
                isError = error != null,
                supportingText = { (error ?: hint).takeIf { it.isNotEmpty() }?.let { Text(it) } },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(enabled = !saving && text != initial, onClick = { onSave(text) }) { Text(if (saving) "Saving…" else "Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

/**
 * Edits a list of linked items (or one, for the franchise). Current values show at the
 * top with buttons to open or remove each; search below adds more.
 */
@Composable
private fun RefEditorDialog(
    kind: Kind, initial: List<Ref>, single: Boolean, error: String?, saving: Boolean,
    onDismiss: () -> Unit, onOpen: (Ref) -> Unit, onSave: (List<Ref>) -> Unit,
) {
    var chosen by remember { mutableStateOf(initial) }
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Item>>(emptyList()) }
    LaunchedEffect(q) {
        if (q.isNotEmpty()) delay(250)
        try {
            val sort = if (kind == Kind.GALLERY) "title" else "name"
            results = Repo.list(kind, FilterState(sort = sort, desc = false, q = q), null, 1, perPage = 30).items
        } catch (e: StashException) {
            AppState.handle(e)
        }
    }
    val noun = if (single) kind.singular else kind.label.lowercase()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.card,
        title = { Text(if (single) "Edit ${kind.singular}" else "Edit ${kind.label.lowercase()}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (chosen.isEmpty()) Text("No $noun yet.", color = C.muted, fontSize = 14.sp)
                Column(Modifier.heightIn(max = 168.dp).verticalScroll(rememberScrollState())) {
                    chosen.forEach { r ->
                        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(r.name, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton({ onOpen(r) }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open ${r.name}", tint = C.muted) }
                            IconButton({ chosen = chosen - r }) { Icon(Icons.Rounded.Close, "Remove ${r.name}", tint = C.muted) }
                        }
                    }
                }
                OutlinedTextField(
                    q, { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (single) "Find a ${kind.singular}" else "Add ${kind.label.lowercase()}") },
                )
                LazyColumn(Modifier.fillMaxWidth().height(200.dp)) {
                    items(results.filter { r -> chosen.none { it.id == r.id } }, key = { it.id }) { item ->
                        Row(
                            Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(10.dp)).clickable {
                                val ref = Ref(kind, item.id, item.title)
                                chosen = if (single) listOf(ref) else chosen + ref
                            }.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Add, null, tint = C.accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(item.title, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                error?.let { Text(it, color = C.danger, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && chosen != initial, onClick = { onSave(chosen) }) { Text(if (saving) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

/** A heading plus its values as chips, with an Add chip; tapping anything opens the editor. */
@Composable
fun EditableSection(label: String, refs: List<Ref>, addLabel: String, onEdit: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            refs.forEach { r -> Pill(r.name) { onEdit() } }
            AddChip(addLabel, onEdit)
        }
    }
}

@Composable
fun AddChip(label: String, onClick: () -> Unit) {
    Row(
        Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).border(1.dp, C.line, RoundedCornerShape(22.dp))
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Add, null, tint = C.muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 14.sp, color = C.muted)
    }
}
