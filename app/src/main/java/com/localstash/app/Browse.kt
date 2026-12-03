@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.localstash.app

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Paged list state
// ---------------------------------------------------------------------------

class ListModel(val kind: Kind, val parent: Ref?, initial: FilterState) {
    var state by mutableStateOf(initial)
        private set
    val items = mutableStateListOf<Item>()
    var count by mutableIntStateOf(-1)
        private set
    var loading by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var page = 0
    private var done = false
    private var seed = (1..999_999).random()
    private var job: Job? = null
    private var started = false

    fun ensureStarted() {
        if (!started) {
            started = true
            reload()
        }
    }

    fun apply(next: FilterState) {
        if (next == state) return
        state = next
        reload()
    }

    fun reload(userPulled: Boolean = false) {
        job?.cancel()
        page = 0
        done = false
        seed = (1..999_999).random()
        refreshing = userPulled
        fetch(replace = true)
    }

    fun loadMore() {
        if (loading || done || error != null) return
        fetch(replace = false)
    }

    fun retry() {
        error = null
        if (items.isEmpty()) reload() else fetch(replace = false)
    }

    private fun fetch(replace: Boolean) {
        loading = true
        error = null
        job = AppState.scope.launch {
            try {
                val p = Repo.list(kind, state, parent, page + 1, seed = seed)
                if (replace) items.clear()
                items.addAll(p.items)
                count = p.count
                page += 1
                done = p.items.isEmpty() || items.size >= p.count
            } catch (e: StashException) {
                error = AppState.handle(e)
            } finally {
                loading = false
                refreshing = false
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Cards
// ---------------------------------------------------------------------------

private fun minCell(kind: Kind): Dp = when (kind) {
    Kind.SCENE, Kind.MARKER, Kind.GALLERY, Kind.STUDIO, Kind.TAG, Kind.AUDIO -> 156.dp
    Kind.PERFORMER, Kind.GROUP, Kind.IMAGE -> 104.dp
}

private fun ratio(kind: Kind): Float = when (kind) {
    Kind.PERFORMER, Kind.GROUP -> 2f / 3f
    Kind.IMAGE, Kind.AUDIO -> 1f
    else -> 16f / 9f
}

@Composable
fun Thumb(item: Item, modifier: Modifier = Modifier, corner: Dp = 12.dp) {
    Box(modifier.clip(RoundedCornerShape(corner)).background(C.thumb)) {
        if (item.image != null) {
            AsyncImage(
                model = item.image,
                contentDescription = null,
                contentScale = if (item.kind == Kind.STUDIO) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize().padding(if (item.kind == Kind.STUDIO) 10.dp else 0.dp),
            )
        } else {
            Icon(kindIcon(item.kind), null, tint = C.muted, modifier = Modifier.align(Alignment.Center).size(28.dp))
        }
        if (item.badge.isNotEmpty()) {
            Text(
                item.badge, color = Color.White, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                    .clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (item.favorite) {
            Icon(
                Icons.Rounded.Favorite, "Favourite", tint = C.danger,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(16.dp),
            )
        }
        if (item.progress > 0f) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(item.progress).height(3.dp).background(C.accent))
        }
    }
}

@Composable
fun ItemCard(item: Item, modifier: Modifier = Modifier, cell: Float = 156f, onClick: () -> Unit) {
    // Small thumbnails get a single short caption line, the smallest none at all.
    val small = cell < 120f
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(if (small) 4.dp else 6.dp)) {
        Thumb(item, Modifier.fillMaxWidth().aspectRatio(ratio(item.kind)), corner = if (small) 8.dp else 12.dp)
        if (item.kind != Kind.IMAGE && cell >= 90f) {
            Column(Modifier.padding(horizontal = 2.dp)) {
                Text(
                    item.title, fontSize = if (small) 12.sp else 14.sp, fontWeight = FontWeight.SemiBold,
                    lineHeight = if (small) 15.sp else 18.sp,
                    maxLines = if (small) 1 else 2, overflow = TextOverflow.Ellipsis,
                )
                if (item.subtitle.isNotBlank() && !small) {
                    Text(item.subtitle, fontSize = 12.sp, color = C.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** What tapping an item does, everywhere in the app. */
fun openItem(item: Item, model: ListModel? = null, index: Int = 0) {
    when (item.kind) {
        Kind.SCENE -> Nav.push(Screen.Scene(item.id))
        Kind.MARKER -> item.sceneId?.let { Nav.push(Screen.Scene(it, item.seconds)) }
        Kind.PERFORMER, Kind.STUDIO, Kind.TAG, Kind.GROUP -> Nav.push(Screen.Entity(Ref(item.kind, item.id, item.title)))
        Kind.GALLERY -> Nav.push(Screen.Browse(Kind.IMAGE, title = item.title, parent = Ref(Kind.GALLERY, item.id, item.title)))
        Kind.IMAGE -> if (model != null) Nav.push(Screen.Viewer(model, index))
        Kind.AUDIO -> AudioPlayer.play(item)
    }
}

// ---------------------------------------------------------------------------
// Grid
// ---------------------------------------------------------------------------

@Composable
fun BrowseGrid(
    model: ListModel,
    grid: LazyGridState = rememberLazyGridState(),
    header: (@Composable () -> Unit)? = null,
) {
    LaunchedEffect(model) { model.ensureStarted() }
    val nearEnd by remember(model) {
        derivedStateOf {
            val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= grid.layoutInfo.totalItemsCount - 12
        }
    }
    LaunchedEffect(nearEnd, model.items.size, model.loading) { if (nearEnd && model.items.isNotEmpty()) model.loadMore() }

    // Scene grids resize with a pinch and turn into a detail list below the smallest size.
    val zoomable = model.kind == Kind.SCENE
    LaunchedEffect(Unit) { if (zoomable) SceneZoom.load() }
    val list = zoomable && SceneZoom.isList
    val cell = if (zoomable && !list) SceneZoom.cell else minCell(model.kind).value
    val small = cell < 120f
    val zoom = if (zoomable) Modifier.pinchToZoom(SceneZoom::begin, SceneZoom::scale, SceneZoom::end) else Modifier

    PullToRefreshBox(isRefreshing = model.refreshing, onRefresh = { model.reload(userPulled = true) }, modifier = Modifier.fillMaxSize().then(zoom)) {
        LazyVerticalGrid(
            columns = if (list) GridCells.Fixed(1) else GridCells.Adaptive(cell.dp),
            state = grid,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(if (small) 8.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(
                when {
                    list -> 0.dp
                    small || model.kind == Kind.IMAGE -> 10.dp
                    else -> 16.dp
                }
            ),
        ) {
            if (header != null) item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header() }
            if (list) item(key = "columns", span = { GridItemSpan(maxLineSpan) }) { SceneListHeader(model) }
            itemsIndexed(model.items, key = { _, it -> it.id }) { i, it ->
                if (list) SceneListRow(it) { openItem(it, model, i) }
                else ItemCard(it, cell = cell) { openItem(it, model, i) }
            }
            item(key = "footer", span = { GridItemSpan(maxLineSpan) }) {
                val err = model.error
                when {
                    err != null -> ErrorBox(err) { model.retry() }
                    model.loading && !model.refreshing -> Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                    }
                    model.count == 0 -> Text(
                        if (model.state.activeCount() > 0 || model.state.q.isNotBlank()) "Nothing matches these filters."
                        else "Nothing here yet.",
                        color = C.muted, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(40.dp),
                    )
                    else -> Spacer(Modifier.height(1.dp))
                }
            }
        }
    }
}

private fun summary(model: ListModel): String {
    val st = model.state
    val sortLabel = Repo.sorts.getValue(model.kind).firstOrNull { it.first == st.sort }?.second ?: ""
    val parts = mutableListOf<String>()
    if (model.count >= 0) parts += fmtCount(model.count)
    if (sortLabel.isNotEmpty()) parts += "by ${sortLabel.lowercase()}"
    val n = st.activeCount()
    if (n > 0) parts += if (n == 1) "1 filter on" else "$n filters on"
    if (st.q.isNotBlank()) parts += "“${st.q}”"
    return parts.joinToString(" · ")
}

// ---------------------------------------------------------------------------
// Category page
// ---------------------------------------------------------------------------

@Composable
fun BrowseScreen(entry: Entry, s: Screen.Browse) {
    val model = entry.keep("list") { ListModel(s.kind, s.parent, s.preset ?: Repo.defaultState(s.kind)) }
    val grid = rememberLazyGridState()
    BrowseFrame(model) {
        BrowseGrid(model, grid, header = { PageTitle(s.title ?: s.kind.label, summary(model), horizontal = 0.dp) })
    }
}

/** A list page's dock: navigation, inline search for this list, and the filter sheet. */
@Composable
fun BrowseFrame(model: ListModel, content: @Composable () -> Unit) {
    var showFilters by rememberSaveable { mutableStateOf(false) }
    Frame(
        dock = {
            DockNav()
            SearchPill("Search ${model.kind.label.lowercase()}", model.state.q, Modifier.weight(1f)) {
                model.apply(model.state.copy(q = it))
            }
            DockButton(Icons.Rounded.FilterList, "Sort and filter", badge = model.state.activeCount()) { showFilters = true }
        },
        content = content,
    )
    if (showFilters) {
        FilterSheet(model.kind, model.parent, model.state, onDismiss = { showFilters = false }) {
            model.apply(it)
            showFilters = false
        }
    }
}

/** A search field that lives in the dock and filters as you type. */
@Composable
fun SearchPill(hint: String, value: String, modifier: Modifier = Modifier, autoFocus: Boolean = false, onChange: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(value) }
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(text) {
        if (text != value) {
            delay(350)
            onChange(text)
        }
    }
    if (autoFocus) LaunchedEffect(Unit) { requester.requestFocus() }
    Row(
        modifier.height(54.dp).clip(RoundedCornerShape(27.dp)).background(C.raised).padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = C.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (text.isEmpty()) Text(hint, color = C.muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = TextStyle(color = C.text, fontSize = 15.sp),
                cursorBrush = SolidColor(C.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onChange(text); focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth().focusRequester(requester),
            )
        }
        if (text.isNotEmpty()) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Clear search") { text = ""; onChange("") },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, "Clear search", tint = C.muted, modifier = Modifier.size(18.dp)) }
        }
    }
}

// ---------------------------------------------------------------------------
// Performer / studio / tag / group page
// ---------------------------------------------------------------------------

private fun tabsFor(kind: Kind): List<Kind> = when (kind) {
    Kind.PERFORMER -> listOf(Kind.SCENE, Kind.GALLERY, Kind.IMAGE, Kind.GROUP, Kind.MARKER)
    Kind.STUDIO -> listOf(Kind.SCENE, Kind.GALLERY, Kind.IMAGE, Kind.PERFORMER, Kind.GROUP)
    Kind.TAG -> listOf(Kind.SCENE, Kind.GALLERY, Kind.IMAGE, Kind.PERFORMER, Kind.MARKER, Kind.STUDIO, Kind.GROUP)
    else -> listOf(Kind.SCENE)
}

@Composable
fun EntityScreen(entry: Entry, ref: Ref) {
    val tabs = remember(ref) { tabsFor(ref.kind) }
    var tab by rememberSaveable { mutableStateOf(Kind.SCENE) }
    val model = entry.keep("list:$tab") { ListModel(tab, ref, Repo.defaultState(tab)) }
    var detail by remember { mutableStateOf(entry.store["detail"] as? EntityDetail) }
    LaunchedEffect(ref) {
        if (detail == null) {
            try {
                detail = Repo.entity(ref).also { entry.store["detail"] = it }
            } catch (e: StashException) {
                AppState.handle(e)
            }
        }
    }
    BrowseFrame(model) {
        // One grid state per tab so each keeps its own scroll position.
        val grid = androidx.compose.runtime.key(tab) { rememberLazyGridState() }
        BrowseGrid(model, grid, header = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 18.dp, bottom = 4.dp)) {
                EntityHeader(ref, detail)
                if (tabs.size > 1) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) { tabs.forEach { k -> Pill(k.label, selected = k == tab) { tab = k } } }
                }
                Text(summary(model), color = C.muted, fontSize = 13.sp)
            }
        })
    }
}

@Composable
private fun EntityHeader(ref: Ref, d: EntityDetail?) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
        val image = d?.image
        if (image != null) {
            val portrait = ref.kind == Kind.PERFORMER || ref.kind == Kind.GROUP
            Box(
                Modifier.width(if (portrait) 96.dp else 128.dp).aspectRatio(if (portrait) 2f / 3f else 16f / 9f)
                    .clip(RoundedCornerShape(14.dp)).background(C.thumb)
            ) {
                AsyncImage(
                    image, null, Modifier.fillMaxSize().padding(if (ref.kind == Kind.STUDIO) 8.dp else 0.dp),
                    contentScale = if (ref.kind == Kind.STUDIO) ContentScale.Fit else ContentScale.Crop,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SectionLabel(ref.kind.singular)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    d?.title ?: ref.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp,
                    letterSpacing = (-0.5).sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (d?.favorite == true) Icon(Icons.Rounded.Favorite, "Favourite", tint = C.danger, modifier = Modifier.size(18.dp))
            }
            d?.facts?.forEach { Text(it, color = C.muted, fontSize = 13.sp) }
        }
    }
    val text = d?.text.orEmpty()
    if (text.isNotBlank()) {
        Text(
            text, color = C.text.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 20.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = if (expanded) "Show less" else "Show more") { expanded = !expanded },
        )
    }
}

// ---------------------------------------------------------------------------
// Sort and filter sheet
// ---------------------------------------------------------------------------

@Composable
fun FilterSheet(kind: Kind, parent: Ref?, current: FilterState, onDismiss: () -> Unit, onApply: (FilterState) -> Unit) {
    var st by remember { mutableStateOf(current) }
    var picking by remember { mutableStateOf<Kind?>(null) }
    var naming by remember { mutableStateOf(false) }
    val media = kind == Kind.SCENE || kind == Kind.GALLERY || kind == Kind.IMAGE
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheet, containerColor = C.panel, contentColor = C.text,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        // The sheet lives in its own window; stop Android painting a light strip behind its nav bar.
        val view = LocalView.current
        SideEffect {
            val w = ((view as? DialogWindowProvider) ?: (view.parent as? DialogWindowProvider))?.window
            if (w != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) w.isNavigationBarContrastEnforced = false
                WindowCompat.getInsetsController(w, view).isAppearanceLightNavigationBars = false
            }
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel("Sort by")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Repo.sorts.getValue(kind).forEach { (key, label) ->
                            Pill(label, selected = st.sort == key) { st = st.copy(sort = key, desc = Repo.defaultDesc(key)) }
                        }
                    }
                    if (st.sort != "random") {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.bg).padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val (down, up) = when (st.sort) {
                                "name", "title" -> "Z to A" to "A to Z"
                                "created_at", "date", "last_played_at" -> "Newest first" to "Oldest first"
                                else -> "Highest first" to "Lowest first"
                            }
                            Segment(down, st.desc, Modifier.weight(1f)) { st = st.copy(desc = true) }
                            Segment(up, !st.desc, Modifier.weight(1f)) { st = st.copy(desc = false) }
                        }
                    }
                }
                if (kind == Kind.SCENE) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionLabel("Resolution")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "Any", 720 to "720p+", 1080 to "1080p+", 2160 to "4K").forEach { (v, l) ->
                                Pill(l, selected = st.minRes == v) { st = st.copy(minRes = v) }
                            }
                        }
                    }
                }
                if (media || kind == Kind.PERFORMER || kind == Kind.STUDIO || kind == Kind.GROUP) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionLabel("Rating")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "Any", 3 to "3+ stars", 4 to "4+ stars", 5 to "5 stars").forEach { (v, l) ->
                                Pill(l, selected = st.minRating == v) { st = st.copy(minRating = v) }
                            }
                        }
                    }
                }
                Column {
                    if (kind != Kind.TAG && kind != Kind.AUDIO && parent?.kind != Kind.TAG) {
                        PickRow(Kind.TAG.label, st.tags) { picking = Kind.TAG }
                    }
                    if ((media || kind == Kind.MARKER) && parent?.kind != Kind.PERFORMER) {
                        PickRow(Kind.PERFORMER.label, st.performers) { picking = Kind.PERFORMER }
                    }
                    if ((media || kind == Kind.GROUP) && parent?.kind != Kind.STUDIO) {
                        PickRow(Kind.STUDIO.label, st.studios) { picking = Kind.STUDIO }
                    }
                    if (kind == Kind.SCENE) {
                        SwitchRow("Unwatched only", st.unwatched) { st = st.copy(unwatched = it) }
                        SwitchRow("In progress", st.inProgress) { st = st.copy(inProgress = it) }
                        SwitchRow("Has markers", st.hasMarkers) { st = st.copy(hasMarkers = it) }
                    }
                    when (kind) {
                        Kind.PERFORMER, Kind.STUDIO, Kind.TAG ->
                            SwitchRow("Favourites only", st.favorites) { st = st.copy(favorites = it) }
                        Kind.SCENE, Kind.GALLERY, Kind.IMAGE ->
                            SwitchRow("Favourite performers only", st.favorites) { st = st.copy(favorites = it) }
                        else -> {}
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (st.activeCount() > 0) {
                    BigButton("Clear", false, Modifier.weight(1f)) { st = FilterState(sort = st.sort, desc = st.desc, q = st.q) }
                }
                if (parent == null) BigButton("Save to Home", false, Modifier.weight(1.3f)) { naming = true }
                BigButton("Show results", true, Modifier.weight(1.4f)) { onApply(st) }
            }
        }
    }

    picking?.let { k ->
        val selected = when (k) {
            Kind.TAG -> st.tags
            Kind.PERFORMER -> st.performers
            else -> st.studios
        }
        EntityPicker(k, selected, onDismiss = { picking = null }) { chosen ->
            st = when (k) {
                Kind.TAG -> st.copy(tags = chosen)
                Kind.PERFORMER -> st.copy(performers = chosen)
                else -> st.copy(studios = chosen)
            }
            picking = null
        }
    }
    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            containerColor = C.card,
            title = { Text("Save to Home") },
            text = {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name for this filter") })
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    AppState.saveFilter(SavedFilter(name.trim(), kind, st))
                    naming = false
                    onApply(st)
                }) { Text("Save") }
            },
            dismissButton = { TextButton({ naming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun Segment(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(44.dp).clip(RoundedCornerShape(10.dp)).background(if (selected) C.line else Color.Transparent)
            .clickable(role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 14.sp, color = if (selected) C.text else C.muted, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
fun BigButton(label: String, primary: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.height(54.dp).clip(RoundedCornerShape(27.dp))
            .background(if (primary) C.accent.copy(alpha = if (enabled) 1f else 0.4f) else C.raised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (primary) C.onAccent else C.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, hint: String = "", onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).clickable(role = Role.Switch) { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp)
            if (hint.isNotEmpty()) Text(hint, fontSize = 12.sp, color = C.muted)
        }
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun PickRow(label: String, chosen: List<Ref>, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 15.sp)
        Text(
            if (chosen.isEmpty()) "Any" else chosen.joinToString { it.name },
            Modifier.weight(1f).padding(horizontal = 12.dp), color = if (chosen.isEmpty()) C.muted else C.accent,
            fontSize = 14.sp, textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Icon(Icons.Rounded.ChevronRight, null, tint = C.muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun EntityPicker(kind: Kind, initial: List<Ref>, onDismiss: () -> Unit, onDone: (List<Ref>) -> Unit) {
    var q by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(initial) }
    var results by remember { mutableStateOf<List<Item>>(emptyList()) }
    var busy by remember { mutableStateOf(true) }
    LaunchedEffect(q) {
        if (q.isNotEmpty()) delay(250)
        busy = true
        try {
            results = Repo.list(kind, FilterState(sort = "name", desc = false, q = q), null, 1, perPage = 40).items
        } catch (e: StashException) {
            AppState.handle(e)
        }
        busy = false
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.card,
        title = { Text(kind.label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(q, { q = it }, singleLine = true, label = { Text("Search ${kind.label.lowercase()}") }, modifier = Modifier.fillMaxWidth())
                if (chosen.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        chosen.forEach { r -> Pill("${r.name}  ✕", selected = true) { chosen = chosen - r } }
                    }
                }
                LazyColumn(Modifier.fillMaxWidth().height(280.dp)) {
                    items(results, key = { it.id }) { item ->
                        val on = chosen.any { it.id == item.id }
                        Row(
                            Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)).clickable {
                                chosen = if (on) chosen.filter { it.id != item.id } else chosen + Ref(kind, item.id, item.title)
                            }.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(item.title, Modifier.weight(1f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (on) Icon(Icons.Rounded.Check, "Selected", tint = C.accent, modifier = Modifier.size(20.dp))
                        }
                    }
                    if (!busy && results.isEmpty()) item { Text("No matches", color = C.muted, modifier = Modifier.padding(12.dp)) }
                }
            }
        },
        confirmButton = { TextButton({ onDone(chosen) }) { Text("Done") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun PlayBadge(modifier: Modifier = Modifier) {
    Box(modifier.size(54.dp).clip(CircleShape).background(C.accent), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.PlayArrow, null, tint = C.onAccent, modifier = Modifier.size(28.dp))
    }
}
