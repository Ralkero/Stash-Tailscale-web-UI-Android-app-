@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)

package com.localstash.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Home
// ---------------------------------------------------------------------------

@Composable
fun HomeScreen(entry: Entry) {
    val cont = entry.keep("continue") {
        ListModel(Kind.SCENE, null, FilterState(sort = "last_played_at", desc = true, inProgress = true))
    }
    val recent = entry.keep("recent") { ListModel(Kind.SCENE, null, Repo.defaultState(Kind.SCENE)) }
    LaunchedEffect(Unit) {
        // Coming back from a scene: pick up the new resume position.
        if (entry.store.put("visited", true) != null) cont.reload() else cont.ensureStarted()
        recent.ensureStarted()
    }
    Frame(
        dock = {
            DockNav()
            Row(
                Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(27.dp)).background(C.raised)
                    .clickable(role = Role.Button) { Nav.push(Screen.Search) }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = C.muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("Search everything", color = C.muted, fontSize = 15.sp, maxLines = 1)
            }
            DockButton(Icons.Rounded.Settings, "Settings") { Nav.push(Screen.Settings) }
        },
    ) {
        PullToRefreshBox(
            isRefreshing = cont.refreshing || recent.refreshing,
            onRefresh = { cont.reload(true); recent.reload(true); AppState.refreshCounts() },
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp)) {
                    Text("Home", fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(C.ok))
                        Text("Connected over Tailscale", fontSize = 13.sp, color = C.muted)
                    }
                }

                val first = cont.items.firstOrNull()
                if (first != null) {
                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionLabel("Continue watching")
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card).clickable { openItem(first) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Thumb(first.copy(badge = ""), Modifier.fillMaxWidth().aspectRatio(16f / 9f), corner = 0.dp)
                                PlayBadge()
                            }
                            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp)) {
                                Text(first.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val left = first.seconds * (1 - first.progress)
                                Text(
                                    listOf(first.subtitle, "${fmtDuration(left)} left").filter { it.isNotBlank() }.joinToString(" · "),
                                    fontSize = 13.sp, color = C.muted,
                                )
                            }
                        }
                    }
                    if (cont.items.size > 1) Rail(cont.items.drop(1).take(12))
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Recently added", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        TextButton({ Nav.push(Screen.Browse(Kind.SCENE)) }) { Text("See all", fontWeight = FontWeight.SemiBold) }
                    }
                    val err = recent.error
                    when {
                        recent.items.isNotEmpty() -> Rail(recent.items.take(14))
                        err != null -> ErrorBox(err) { recent.retry() }
                        recent.loading -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                        }
                        else -> Text("No scenes yet.", color = C.muted, modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }

                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Saved filters", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    var deleting by remember { mutableStateOf<SavedFilter?>(null) }
                    if (AppState.savedFilters.isEmpty()) {
                        Text(
                            "Set up a filter on any library page and choose “Save to Home” to pin it here.",
                            color = C.muted, fontSize = 14.sp, lineHeight = 20.sp,
                        )
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppState.savedFilters.forEach { f ->
                                Row(
                                    Modifier.height(48.dp).clip(RoundedCornerShape(14.dp)).background(C.card)
                                        .border(1.dp, C.line, RoundedCornerShape(14.dp))
                                        .combinedClickable(
                                            onLongClickLabel = "Remove",
                                            onLongClick = { deleting = f },
                                        ) { Nav.push(Screen.Browse(f.kind, preset = f.state, title = f.name)) }
                                        .padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(kindIcon(f.kind), null, tint = C.accent, modifier = Modifier.size(18.dp))
                                    Text(f.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                                }
                            }
                        }
                        Text("Press and hold a filter to remove it.", color = C.muted, fontSize = 12.sp)
                    }
                    deleting?.let { f ->
                        AlertDialog(
                            onDismissRequest = { deleting = null },
                            containerColor = C.card,
                            title = { Text("Remove “${f.name}”?") },
                            text = { Text("This only removes the shortcut from Home.") },
                            confirmButton = { TextButton({ AppState.deleteFilter(f); deleting = null }) { Text("Remove") } },
                            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Rail(items: List<Item>) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(items, key = { it.id }) { ItemCard(it, Modifier.width(156.dp)) { openItem(it) } }
    }
}

// ---------------------------------------------------------------------------
// Search
// ---------------------------------------------------------------------------

private fun searchKinds(kinds: List<Kind>): String {
    val names = kinds.map { it.label.lowercase() }
    return if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString(", ") + " and " + names.last()
}

@Composable
fun SearchScreen() {
    var q by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Pair<Kind, Page>>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    val kinds = remember {
        // Same order as the library menu, minus Images and Markers, which have no text to match.
        Kind.entries.filter { it != Kind.IMAGE && it != Kind.MARKER && (it != Kind.AUDIO || AppState.counts.containsKey(Kind.AUDIO)) }
    }
    LaunchedEffect(q) {
        if (q.isBlank()) {
            results = emptyList()
            return@LaunchedEffect
        }
        busy = true
        try {
            results = coroutineScope {
                kinds.map { k -> async { k to Repo.list(k, Repo.defaultState(k).copy(q = q), null, 1, perPage = 4) } }.awaitAll()
            }.filter { it.second.count > 0 }
        } catch (e: StashException) {
            AppState.handle(e)
        }
        busy = false
    }
    Frame(dock = {
        DockNav()
        SearchPill("Search everything", q, Modifier.weight(1f), autoFocus = q.isEmpty()) { q = it }
    }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
            item { PageTitle("Search", if (busy) "Searching…" else "") }
            if (q.isBlank()) {
                item { Text("Find " + searchKinds(kinds) + ".", color = C.muted, modifier = Modifier.padding(horizontal = 16.dp)) }
            } else if (!busy && results.isEmpty()) {
                item { Text("Nothing found for “$q”.", color = C.muted, modifier = Modifier.padding(horizontal = 16.dp)) }
            }
            results.forEach { (kind, page) ->
                item(key = "h$kind") {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel(kind.label, Modifier.weight(1f))
                        TextButton({
                            Nav.push(Screen.Browse(kind, preset = Repo.defaultState(kind).copy(q = q), title = kind.label))
                        }) { Text(if (page.count > page.items.size) "All ${fmtCount(page.count)}" else "Open list") }
                    }
                }
                items(page.items, key = { "$kind${it.id}" }) { item ->
                    Row(
                        Modifier.fillMaxWidth().clickable { openItem(item) }.padding(horizontal = 16.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val portrait = kind == Kind.PERFORMER || kind == Kind.GROUP
                        Thumb(item.copy(badge = ""), Modifier.width(if (portrait) 44.dp else 88.dp).height(if (portrait) 62.dp else 50.dp), corner = 8.dp)
                        Column(Modifier.weight(1f)) {
                            Text(item.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (item.subtitle.isNotBlank()) Text(item.subtitle, fontSize = 12.sp, color = C.muted, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Settings
// ---------------------------------------------------------------------------

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    var transcode by remember { mutableStateOf(Prefs.preferTranscode) }
    var track by remember { mutableStateOf(Prefs.trackActivity) }
    var editing by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Frame(dock = { DockNav(); Spacer(Modifier.weight(1f)) }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            PageTitle("Settings")
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(C.ok))
                    Column(Modifier.weight(1f)) {
                        Text("Stash server reachable", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("Stash ${AppState.version} · ${Stash.base?.host.orEmpty()}", fontSize = 12.sp, color = C.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Pill(if (checking) "Checking…" else "Refresh") {
                        checking = true
                        scope.launch {
                            try {
                                AppState.version = Repo.version()
                                AppState.counts = Repo.counts()
                            } catch (e: StashException) {
                                AppState.error = e.message ?: ""
                                AppState.phase = if (e.unauthorized) Phase.Login else Phase.Unreachable
                            }
                            checking = false
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel("Library menu opens from")
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.panel).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Segment("Left edge", !AppState.drawerRight, Modifier.weight(1f)) { AppState.drawerRight = false; Prefs.drawerRight = false }
                        Segment("Right edge", AppState.drawerRight, Modifier.weight(1f)) { AppState.drawerRight = true; Prefs.drawerRight = true }
                    }
                    Text(
                        "With gesture navigation, Android keeps most of each screen edge for Back. The menu swipe works on the middle of the chosen edge, or anywhere just inside it. The menu button always works.",
                        color = C.muted, fontSize = 12.sp, lineHeight = 17.sp,
                    )
                }

                Column {
                    SectionLabel("Playback")
                    SwitchRow("Prefer mobile transcodes", transcode, "Starts videos at 720p instead of the original file") {
                        transcode = it; Prefs.preferTranscode = it
                    }
                    SwitchRow("Track watch progress", track, "Saves resume position and play count to Stash") {
                        track = it; Prefs.trackActivity = it
                    }
                }

                Column {
                    SectionLabel("Server")
                    LinkRow("Server address", Stash.base?.toString().orEmpty()) { editing = true }
                    LinkRow("Open Stash web UI in browser", "For settings, tasks and editing") {
                        Stash.base?.let {
                            try {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it.toString())))
                            } catch (e: Exception) {
                                // No browser installed: nothing to open it with.
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { confirmLogout = true }, contentAlignment = Alignment.CenterStart) {
                        Text("Log out", color = C.danger, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Text("Stash for Android ${BuildConfig.VERSION_NAME}", color = C.muted, fontSize = 12.sp)
            }
        }
    }
    if (editing) ServerDialog(Stash.base?.toString().orEmpty()) { editing = false }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            containerColor = C.card,
            title = { Text("Log out?") },
            text = { Text("This removes the saved session from this phone. Your server address is kept.") },
            confirmButton = { TextButton({ confirmLogout = false; AppState.logout() }) { Text("Log out") } },
            dismissButton = { TextButton({ confirmLogout = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LinkRow(label: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp)
            if (value.isNotEmpty()) Text(value, fontSize = 12.sp, color = C.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = C.muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ServerDialog(initial: String, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.card,
        title = { Text("Server address") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    text, { text = it; err = null }, singleLine = true, isError = err != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    supportingText = { Text(err ?: "Your Stash address on Tailscale, for example http://100.x.y.z:9999") },
                )
            }
        },
        confirmButton = {
            TextButton({
                val (url, why) = HostPolicy.parse(text)
                if (url == null) err = why else {
                    onDismiss()
                    AppState.setServer(url)
                }
            }) { Text("Connect") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

// ---------------------------------------------------------------------------
// First run, login, unreachable
// ---------------------------------------------------------------------------

@Composable
private fun Gate(title: String, body: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(C.bg).systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text(title, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
        Text(body, color = C.muted, fontSize = 15.sp, lineHeight = 22.sp)
        content()
    }
}

@Composable
fun SetupScreen() {
    val ctx = LocalContext.current
    var text by rememberSaveable { mutableStateOf(Prefs.serverUrl.ifBlank { ctx.getString(R.string.default_stash_url) }) }
    var err by remember { mutableStateOf<String?>(null) }
    Gate("Connect to Stash", "Enter the address of your Stash server on Tailscale. Make sure the Tailscale app is connected on this phone.") {
        OutlinedTextField(
            text, { text = it; err = null }, singleLine = true, isError = err != null, modifier = Modifier.fillMaxWidth(),
            label = { Text("Stash address") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            supportingText = { err?.let { Text(it) } },
        )
        BigButton("Connect", true, Modifier.fillMaxWidth()) {
            val (url, why) = HostPolicy.parse(text)
            if (url == null) err = why else AppState.setServer(url)
        }
    }
}

@Composable
fun LoginScreen() {
    var user by rememberSaveable { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Gate("Sign in", "Use your Stash username and password. The password is sent to your server once and is not stored; only the session it returns is kept, encrypted on this phone.") {
        OutlinedTextField(user, { user = it; err = null }, singleLine = true, label = { Text("Username") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            pass, { pass = it; err = null }, singleLine = true, label = { Text("Password") }, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            isError = err != null, supportingText = { err?.let { Text(it) } },
        )
        BigButton(if (busy) "Signing in…" else "Sign in", true, Modifier.fillMaxWidth(), enabled = !busy && user.isNotBlank() && pass.isNotEmpty()) {
            busy = true
            scope.launch {
                try {
                    if (Stash.login(user.trim(), pass)) {
                        pass = ""
                        AppState.connect()
                    } else {
                        err = "That username or password was not accepted."
                    }
                } catch (e: StashException) {
                    err = e.message
                }
                busy = false
            }
        }
        TextButton({ AppState.phase = Phase.Setup }) { Text("Change server address") }
    }
}

@Composable
fun UnreachableScreen() {
    Gate(
        "Can't reach Stash",
        "Check that Tailscale is connected on this phone and that Stash is running at ${Stash.base ?: "the saved address"}.",
    ) {
        if (AppState.error.isNotBlank()) Text(AppState.error, color = C.muted, fontSize = 13.sp)
        BigButton("Try again", true, Modifier.fillMaxWidth()) { AppState.connect() }
        BigButton("Change server address", false, Modifier.fillMaxWidth()) { AppState.phase = Phase.Setup }
    }
}

// ---------------------------------------------------------------------------
// Image viewer
// ---------------------------------------------------------------------------

@Composable
fun ViewerScreen(s: Screen.Viewer) {
    val model = s.model
    val pager = rememberPagerState(initialPage = s.index.coerceIn(0, (model.items.size - 1).coerceAtLeast(0))) { model.items.size }
    var chrome by remember { mutableStateOf(true) }
    LaunchedEffect(pager.currentPage, model.items.size) {
        if (pager.currentPage >= model.items.size - 5) model.loadMore()
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { model.items.getOrNull(it)?.id ?: it }, beyondViewportPageCount = 1) { page ->
            val item = model.items.getOrNull(page) ?: return@HorizontalPager
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            AsyncImage(
                model = item.full ?: item.image,
                contentDescription = item.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { chrome = !chrome },
                            onDoubleTap = {
                                scale = if (scale > 1f) 1f else 2.5f
                                offset = Offset.Zero
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        // Pinch to zoom; one-finger drags pan only while zoomed, so paging still works at 1x.
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                if (event.changes.size > 1 || scale > 1f) {
                                    scale = (scale * event.calculateZoom()).coerceIn(1f, 6f)
                                    offset = if (scale == 1f) Offset.Zero else offset + event.calculatePan()
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
            )
        }
        if (chrome) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).clickable(onClickLabel = "Close") { Nav.pop() },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
                Text(
                    "${pager.currentPage + 1} of ${fmtCount(maxOf(model.count, model.items.size))}",
                    color = Color.White, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Audio
// ---------------------------------------------------------------------------

@SuppressLint("StaticFieldLeak") // holds the application context only
object AudioPlayer {
    private lateinit var appContext: Context
    private var player: ExoPlayer? = null
    var current by mutableStateOf<Item?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    fun init(ctx: Context) {
        appContext = ctx
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun ensure(): ExoPlayer = player ?: ExoPlayer.Builder(appContext)
        .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(Stash.http)))
        .build().also {
            it.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    playing = isPlaying
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    failed = true
                }
            })
            player = it
        }

    fun play(item: Item) {
        val url = item.full ?: return
        failed = false
        current = item
        ensure().apply {
            setMediaItem(MediaItem.fromUri(url))
            prepare()
            playWhenReady = true
        }
    }

    fun toggle() {
        player?.let { if (it.isPlaying) it.pause() else it.play() }
    }

    fun pause() {
        player?.pause()
    }

    fun skip(ms: Long) {
        player?.let { it.seekTo((it.currentPosition + ms).coerceAtLeast(0)) }
    }

    fun position(): Long = player?.currentPosition ?: 0
    fun duration(): Long = player?.duration?.takeIf { it > 0 } ?: 0

    fun stop() {
        player?.release()
        player = null
        current = null
        playing = false
    }
}

/** Sits above the dock on every page while an audio item is loaded. */
@Composable
fun MiniPlayer() {
    val item = AudioPlayer.current ?: return
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    LaunchedEffect(item.id) {
        while (true) {
            pos = AudioPlayer.position()
            dur = AudioPlayer.duration().takeIf { it > 0 } ?: (item.seconds * 1000).toLong()
            delay(500)
        }
    }
    Column(Modifier.fillMaxWidth().background(C.card)) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(C.line)) {
            Box(Modifier.fillMaxWidth(if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f).height(3.dp).background(C.accent))
        }
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(item.copy(badge = ""), Modifier.size(44.dp), corner = 8.dp)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (AudioPlayer.failed) "Could not play this file" else "${fmtDuration(pos / 1000.0)} / ${fmtDuration(dur / 1000.0)}",
                    fontSize = 12.sp, color = if (AudioPlayer.failed) C.danger else C.muted,
                )
            }
            MiniButton(Icons.Rounded.Replay10, "Back 10 seconds") { AudioPlayer.skip(-10_000) }
            MiniButton(if (AudioPlayer.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (AudioPlayer.playing) "Pause" else "Play") { AudioPlayer.toggle() }
            MiniButton(Icons.Rounded.Forward10, "Forward 10 seconds") { AudioPlayer.skip(10_000) }
            MiniButton(Icons.Rounded.Close, "Close player") { AudioPlayer.stop() }
        }
    }
}

@Composable
private fun MiniButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = label, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = C.text, modifier = Modifier.size(24.dp))
    }
}
