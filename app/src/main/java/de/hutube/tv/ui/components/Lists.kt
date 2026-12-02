package de.hutube.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.hutube.tv.data.Item
import de.hutube.tv.ui.theme.LocalPalette
import kotlinx.coroutines.delay

/** Gitter mit Videos/Kanälen/Playlists, lädt beim Herunterblättern nach. */
@Composable
fun ItemGrid(
    items: List<Item>,
    actions: ItemActions,
    modifier: Modifier = Modifier,
    columns: Int = 4,
    state: LazyGridState = rememberLazyGridState(),
    firstFocus: FocusRequester? = null,
    loadingMore: Boolean = false,
    onLoadMore: (() -> Unit)? = null,
    header: (LazyGridScope.() -> Unit)? = null,
) {
    val queue = remember(items) { items.filterIsInstance<Item.Video>().map { it.video } }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = state,
        modifier = modifier,
        contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 16.dp, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(26.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        header?.invoke(this)
        itemsIndexed(items, key = { _, it -> it.key }) { i, item ->
            ItemCard(
                item = item,
                actions = actions,
                width = 1000.dp,
                modifier = Modifier.fillMaxWidth(),
                focusRequester = if (i == 0) firstFocus else null,
                queue = queue,
                onFocused = { if (onLoadMore != null && i >= items.size - columns * 2) onLoadMore() },
            )
        }
        if (loadingMore) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
    }
}

/** Eine Auswahlmöglichkeit in einem Dialog. */
data class Choice(
    val label: String,
    val selected: Boolean = false,
    val icon: ImageVector? = null,
    val detail: String = "",
    val action: () -> Unit,
)

/** Auswahl-Dialog (Qualität, Untertitel, Menü zu einem Video …). */
@Composable
fun ChoiceDialog(title: String, choices: List<Choice>, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    val first = remember { FocusRequester() }
    val startIndex = choices.indexOfFirst { it.selected }.coerceAtLeast(0)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .widthIn(min = 420.dp, max = 620.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(p.surface)
                .padding(vertical = 22.dp)
        ) {
            Text(title, color = p.text, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 28.dp))
            Spacer(Modifier.size(14.dp))
            LazyColumn(
                modifier = Modifier.heightIn(max = 520.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(choices) { i, c ->
                    TvFocusable(
                        modifier = Modifier.fillMaxWidth(),
                        scale = 1.02f,
                        focusRequester = if (i == startIndex) first else null,
                        onClick = { c.action(); onDismiss() },
                    ) { focused ->
                        Row(
                            Modifier.fillMaxWidth().background(if (focused) p.accent else p.surfaceHigh)
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (c.icon != null) {
                                Icon(c.icon, null, tint = Color.White, modifier = Modifier.size(24.dp))
                                Spacer(Modifier.width(14.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(c.label, color = if (focused) Color.White else p.text, style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (c.detail.isNotEmpty()) Text(c.detail, color = if (focused) Color.White.copy(alpha = 0.85f) else p.textSoft,
                                    style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            }
                            if (c.selected) Icon(Icons.Filled.Check, null, tint = if (focused) Color.White else p.accent)
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { first.requestFocus() }
    }
}

/** Kleiner Hinweis unten am Bildschirm. */
@Composable
fun Toast(text: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(p.surfaceHigh.copy(alpha = 0.95f))
            .padding(horizontal = 26.dp, vertical = 14.dp)
    ) { Text(text, color = p.text, style = MaterialTheme.typography.titleMedium) }
}
