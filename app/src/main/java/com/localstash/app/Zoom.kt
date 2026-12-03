package com.localstash.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Thumbnail size for scene grids, changed by pinching. Spreading two fingers makes
 * thumbnails bigger (fewer per row), pinching them together makes them smaller. One
 * step past the smallest size, the grid becomes a detail list; spreading from the
 * list brings the grid back at its smallest size.
 */
object SceneZoom {
    const val MIN = 72f
    const val MAX = 400f

    /** How far below [MIN] a pinch has to go before the list takes over. */
    private const val LIST_AT = MIN * 0.8f

    /** Cell width in dp, or 0 for the detail list. */
    var cell by mutableFloatStateOf(0f)
        private set
    private var raw = 0f

    fun load() {
        cell = Prefs.sceneCell.let { if (it != 0f) it.coerceIn(MIN, MAX) else 0f }
    }

    val isList: Boolean get() = cell == 0f

    fun begin() {
        raw = if (isList) LIST_AT else cell
    }

    fun scale(by: Float) {
        raw = (raw * by).coerceIn(LIST_AT * 0.7f, MAX * 1.2f)
        cell = when {
            isList && raw <= MIN -> 0f
            raw < LIST_AT -> 0f
            else -> raw.coerceIn(MIN, MAX)
        }
    }

    fun end() {
        Prefs.sceneCell = cell
    }
}

/**
 * Reports two-finger pinches without disturbing one-finger scrolling. The pinch is
 * consumed before the list sees it, so the grid does not scroll while resizing.
 */
fun Modifier.pinchToZoom(onStart: () -> Unit, onZoom: (Float) -> Unit, onEnd: () -> Unit): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var pinching = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    if (!pinching) {
                        pinching = true
                        onStart()
                    }
                    val z = event.calculateZoom()
                    if (z != 1f) onZoom(z)
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
            if (pinching) onEnd()
        }
    }

private class Col(val title: String, val sort: String, val width: Int)

@Composable
private fun columns(): List<Col> {
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    return buildList {
        add(Col("Length", "duration", 54))
        add(Col("Res", "resolution", 50))
        add(Col("Size", "filesize", 64))
        if (wide) add(Col("Date", "date", 92))
    }
}

/** Column headings for the detail list. Tapping one sorts by it; tapping again reverses. */
@Composable
fun SceneListHeader(model: ListModel) {
    val st = model.state
    fun pick(sort: String) {
        model.apply(if (st.sort == sort) st.copy(desc = !st.desc) else st.copy(sort = sort, desc = Repo.defaultDesc(sort)))
    }
    Column {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            HeaderCell("Name", "title", st, Modifier.weight(1f), TextAlign.Start) { pick("title") }
            columns().forEach { c -> HeaderCell(c.title, c.sort, st, Modifier.width(c.width.dp), TextAlign.End) { pick(c.sort) } }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))
    }
}

@Composable
private fun HeaderCell(title: String, sort: String, st: FilterState, modifier: Modifier, align: TextAlign, onClick: () -> Unit) {
    val active = st.sort == sort
    Text(
        if (active) "$title ${if (st.desc) "▾" else "▴"}" else title,
        modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Sort by $title", role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 2.dp),
        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (active) C.accent else C.muted,
        textAlign = align, maxLines = 1,
    )
}

/** One scene in the detail list, laid out like a file manager's details view. */
@Composable
fun SceneListRow(item: Item, onClick: () -> Unit) {
    val cols = columns()
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(item.copy(badge = ""), Modifier.width(64.dp).height(36.dp), corner = 6.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.studio.isNotBlank()) {
                    Text(item.studio, fontSize = 12.sp, color = C.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            cols.forEach { c ->
                val v = when (c.sort) {
                    "duration" -> item.badge
                    "resolution" -> item.res
                    "filesize" -> if (item.size > 0) fmtSize(item.size) else ""
                    else -> item.date
                }
                Cell(v, c.width)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(C.line.copy(alpha = 0.6f)))
    }
}

@Composable
private fun RowScope.Cell(text: String, width: Int) {
    Text(
        text, Modifier.width(width.dp), fontSize = 12.sp, color = C.muted,
        textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Clip,
    )
}
