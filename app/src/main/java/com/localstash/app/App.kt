@file:OptIn(ExperimentalMaterial3Api::class)

package com.localstash.app

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.Coil
import coil.ImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Palette (from the "Reach + Home" design)
// ---------------------------------------------------------------------------

object C {
    val bg = Color(0xFF0D1420)
    val panel = Color(0xFF121B2A)
    val card = Color(0xFF16202F)
    val raised = Color(0xFF1E2A3C)
    val line = Color(0xFF25334A)
    val thumb = Color(0xFF24364D)
    val text = Color(0xFFEAF0F7)
    val muted = Color(0xFF9FB0C6)
    val accent = Color(0xFF4CC2F5)
    val onAccent = Color(0xFF06202C)
    val ok = Color(0xFF6FD39A)
    val danger = Color(0xFFFFA394)
}

private val scheme = darkColorScheme(
    primary = C.accent, onPrimary = C.onAccent,
    primaryContainer = C.raised, onPrimaryContainer = C.text,
    secondary = C.accent, onSecondary = C.onAccent,
    secondaryContainer = C.line, onSecondaryContainer = C.text,
    background = C.bg, onBackground = C.text,
    surface = C.panel, onSurface = C.text,
    surfaceVariant = C.card, onSurfaceVariant = C.muted,
    surfaceContainer = C.panel, surfaceContainerLow = C.panel, surfaceContainerHigh = C.card,
    surfaceContainerHighest = C.raised, surfaceContainerLowest = C.bg,
    outline = C.line, outlineVariant = C.line,
    error = C.danger, onError = C.onAccent,
)

// ---------------------------------------------------------------------------
// App state and navigation
// ---------------------------------------------------------------------------

sealed interface Screen {
    data object Home : Screen
    data class Browse(val kind: Kind, val preset: FilterState? = null, val title: String? = null, val parent: Ref? = null) : Screen
    data class Entity(val ref: Ref) : Screen
    data class Scene(val id: String, val startAt: Double? = null) : Screen
    data class Viewer(val model: ListModel, val index: Int) : Screen
    data object Search : Screen
    data object Settings : Screen
}

class Entry(val screen: Screen) {
    val key: Int = ++seq
    val store = HashMap<String, Any>()

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> keep(name: String, make: () -> T): T = store.getOrPut(name, make) as T

    companion object {
        private var seq = 0
    }
}

object Nav {
    val stack = mutableStateListOf(Entry(Screen.Home))
    val current: Entry get() = stack.last()

    fun push(s: Screen) {
        stack.add(Entry(s))
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    /** Jump to a top-level destination: Home, or a category sitting directly on Home. */
    fun root(s: Screen) {
        val home = stack.first()
        stack.clear()
        stack.add(home)
        if (s != Screen.Home) stack.add(Entry(s))
    }

    fun reset() {
        stack.clear()
        stack.add(Entry(Screen.Home))
    }
}

enum class Phase { Setup, Connecting, Login, Unreachable, Ready }

object AppState {
    val scope: CoroutineScope = MainScope()
    var phase by mutableStateOf(Phase.Connecting)
    var error by mutableStateOf("")
    var version by mutableStateOf("")
    var counts by mutableStateOf<Map<Kind, Int>>(emptyMap())
    var drawerRight by mutableStateOf(true)
    var savedFilters by mutableStateOf<List<SavedFilter>>(emptyList())
    private var job: Job? = null

    fun start() {
        drawerRight = Prefs.drawerRight
        savedFilters = SavedFilters.load()
        val (url, _) = HostPolicy.parse(Prefs.serverUrl)
        if (url == null) {
            phase = Phase.Setup
        } else {
            Stash.configure(url)
            connect()
        }
    }

    fun connect() {
        job?.cancel()
        phase = Phase.Connecting
        job = scope.launch {
            try {
                version = Repo.version()
                counts = Repo.counts()
                phase = Phase.Ready
            } catch (e: StashException) {
                handle(e)
            }
        }
    }

    /** Routes a failure from anywhere in the app: expired sessions go back to the login screen. */
    fun handle(e: StashException): String {
        if (e.unauthorized) {
            phase = Phase.Login
        } else if (phase != Phase.Ready) {
            error = e.message ?: "Could not reach Stash"
            phase = Phase.Unreachable
        }
        return e.message ?: "Something went wrong"
    }

    fun refreshCounts() {
        scope.launch {
            try {
                counts = Repo.counts()
            } catch (e: StashException) {
                handle(e)
            }
        }
    }

    fun setServer(url: okhttp3.HttpUrl) {
        Prefs.serverUrl = url.toString()
        Stash.logout()
        Stash.configure(url)
        Nav.reset()
        connect()
    }

    fun logout() {
        Stash.logout()
        AudioPlayer.stop()
        Nav.reset()
        connect()
    }

    fun saveFilter(f: SavedFilter) {
        savedFilters = savedFilters.filter { it.name != f.name } + f
        SavedFilters.save(savedFilters)
    }

    fun deleteFilter(f: SavedFilter) {
        savedFilters = savedFilters - f
        SavedFilters.save(savedFilters)
    }
}

val LocalDrawer = compositionLocalOf<DrawerState> { error("no drawer") }

// ---------------------------------------------------------------------------
// Activity and root
// ---------------------------------------------------------------------------

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        Prefs.init(this)
        AudioPlayer.init(applicationContext)
        Coil.setImageLoader(
            ImageLoader.Builder(applicationContext).okHttpClient(Stash.http).crossfade(true).build()
        )
        if (savedInstanceState == null || Stash.base == null) AppState.start()
        setContent {
            MaterialTheme(colorScheme = scheme) {
                Surface(Modifier.fillMaxSize(), color = C.bg, contentColor = C.text) { Root() }
            }
        }
    }
}

@Composable
private fun Root() {
    when (AppState.phase) {
        Phase.Setup -> SetupScreen()
        Phase.Login -> LoginScreen()
        Phase.Connecting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator()
                Text("Connecting to Stash", color = C.muted)
            }
        }
        Phase.Unreachable -> UnreachableScreen()
        Phase.Ready -> Shell()
    }
}

@Composable
private fun Shell() {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val right = AppState.drawerRight
    val holder = rememberSaveableStateHolder()
    val entry = Nav.current
    val playing = entry.screen is Screen.Scene || entry.screen is Screen.Viewer

    BackHandler(enabled = Nav.stack.size > 1) {
        val gone = Nav.current
        if (Nav.pop()) holder.removeState(gone.key)
    }
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    LaunchedEffect(drawer.isOpen) { if (drawer.isOpen) AppState.refreshCounts() }

    // A right-hand drawer is the standard drawer laid out right-to-left, with
    // the content flipped back to left-to-right inside it.
    CompositionLocalProvider(LocalLayoutDirection provides if (right) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = !playing || drawer.isOpen,
            scrimColor = Color.Black.copy(alpha = 0.6f),
            drawerContent = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    DrawerPanel(right) { target ->
                        scope.launch { drawer.close() }
                        if (target != null) Nav.root(target)
                    }
                }
            },
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, LocalDrawer provides drawer) {
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize()) {
                        AnimatedContent(
                            targetState = entry,
                            modifier = Modifier.weight(1f),
                            transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
                            contentKey = { it.key },
                            label = "screen",
                        ) { e ->
                            holder.SaveableStateProvider(e.key) { ScreenContent(e) }
                        }
                    }
                    // Reserve a strip of the drawer's edge from the system back gesture so an
                    // edge swipe opens the menu. Android caps this at 200dp per edge.
                    if (!playing) {
                        Box(
                            Modifier
                                .align(if (right) Alignment.CenterEnd else Alignment.CenterStart)
                                .padding(top = 120.dp)
                                .width(24.dp)
                                .height(200.dp)
                                .systemGestureExclusion()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreenContent(e: Entry) {
    when (val s = e.screen) {
        Screen.Home -> HomeScreen(e)
        is Screen.Browse -> BrowseScreen(e, s)
        is Screen.Entity -> EntityScreen(e, s.ref)
        is Screen.Scene -> SceneScreen(e, s)
        is Screen.Viewer -> ViewerScreen(s)
        Screen.Search -> SearchScreen()
        Screen.Settings -> SettingsScreen()
    }
}

// ---------------------------------------------------------------------------
// Drawer
// ---------------------------------------------------------------------------

fun kindIcon(k: Kind): ImageVector = when (k) {
    Kind.SCENE -> Icons.Rounded.Movie
    Kind.PERFORMER -> Icons.Rounded.Person
    Kind.STUDIO -> Icons.Rounded.Business
    Kind.GROUP -> Icons.Rounded.VideoLibrary
    Kind.TAG -> Icons.Rounded.Sell
    Kind.MARKER -> Icons.Rounded.Bookmark
    Kind.GALLERY -> Icons.Rounded.Collections
    Kind.IMAGE -> Icons.Rounded.Image
    Kind.AUDIO -> Icons.Rounded.Headphones
}

@Composable
private fun DrawerPanel(right: Boolean, go: (Screen?) -> Unit) {
    val shape = if (right) RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
    else RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
    val top = Nav.stack.getOrNull(1)?.screen ?: Screen.Home
    val currentKind = (top as? Screen.Browse)?.takeIf { it.parent == null && it.preset == null }?.kind
    Surface(Modifier.fillMaxHeight().width(308.dp), shape = shape, color = C.panel, contentColor = C.text) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp)) {
                Text("Library", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Swipe in from the ${if (right) "right" else "left"} edge",
                    fontSize = 12.sp, color = C.muted,
                )
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                DrawerRow(Icons.Rounded.Home, "Home", "", top == Screen.Home && Nav.stack.size == 1) { go(Screen.Home) }
                Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().height(1.dp).background(C.line))
                Kind.entries.forEach { k ->
                    val n = AppState.counts[k]
                    if (k != Kind.AUDIO || n != null) {
                        DrawerRow(kindIcon(k), k.label, n?.let { fmtCount(it) }.orEmpty(), currentKind == k) {
                            go(Screen.Browse(k))
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))
            Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 12.dp)) {
                Row(Modifier.height(40.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(C.ok))
                    Spacer(Modifier.width(10.dp))
                    Text("Connected · Stash ${AppState.version}", fontSize = 13.sp, color = C.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                DrawerRow(Icons.Rounded.Tune, "Settings", "", false) {
                    go(null)
                    if (Nav.current.screen != Screen.Settings) Nav.push(Screen.Settings)
                }
            }
        }
    }
}

@Composable
private fun DrawerRow(icon: ImageVector, label: String, count: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) C.raised else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint = if (selected) C.accent else C.text
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, Modifier.weight(1f), color = tint, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        if (count.isNotEmpty()) Text(count, color = C.muted, fontSize = 13.sp)
    }
}

// ---------------------------------------------------------------------------
// Shared layout pieces
// ---------------------------------------------------------------------------

/** Page frame: content above, thumb-reach dock below. */
@Composable
fun Frame(dock: @Composable RowScope.() -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(C.bg)) {
        Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) { content() }
        MiniPlayer()
        Surface(
            color = C.panel, contentColor = C.text,
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, C.line),
        ) {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = dock,
            )
        }
    }
}

@Composable
fun DockButton(icon: ImageVector, label: String, badge: Int = 0, onClick: () -> Unit) {
    Box {
        Box(
            Modifier.size(54.dp).clip(CircleShape).background(C.raised).clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, label, tint = C.text, modifier = Modifier.size(22.dp)) }
        if (badge > 0) {
            Box(
                Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(C.accent),
                contentAlignment = Alignment.Center,
            ) { Text("$badge", color = C.onAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/** The leading dock controls every page shares: back (when there is somewhere to go) and the library menu. */
@Composable
fun DockNav() {
    val drawer = LocalDrawer.current
    val scope = rememberCoroutineScope()
    if (Nav.stack.size > 2 || (Nav.stack.size == 2 && Nav.current.screen !is Screen.Browse)) {
        DockButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back") { Nav.pop() }
    }
    DockButton(Icons.Rounded.Menu, "Open library menu") { scope.launch { drawer.open() } }
}

@Composable
fun PageTitle(title: String, subtitle: String = "", modifier: Modifier = Modifier, horizontal: androidx.compose.ui.unit.Dp = 16.dp) {
    Column(modifier.padding(start = horizontal, end = horizontal, top = 18.dp, bottom = 12.dp)) {
        Text(title, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotBlank()) Text(subtitle, fontSize = 13.sp, color = C.muted, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(), modifier, color = C.muted, fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp,
    )
}

@Composable
fun Pill(text: String, selected: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (selected) C.accent else C.raised)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, color = if (selected) C.onAccent else C.text, fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1,
        )
    }
}

@Composable
fun ErrorBox(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(message, color = C.muted, fontSize = 14.sp)
        Pill("Try again", onClick = onRetry)
    }
}

val pagePadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp)
