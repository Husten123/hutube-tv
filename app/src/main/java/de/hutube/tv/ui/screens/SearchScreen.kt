package de.hutube.tv.ui.screens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import de.hutube.tv.data.Store
import de.hutube.tv.data.YouTubeRepo
import de.hutube.tv.ui.Lists
import de.hutube.tv.ui.Toasts
import de.hutube.tv.ui.components.ItemActions
import de.hutube.tv.ui.components.ItemGrid
import de.hutube.tv.ui.components.Message
import de.hutube.tv.ui.components.TvButton
import de.hutube.tv.ui.theme.LocalPalette
import de.hutube.tv.ui.visibleItems
import kotlinx.coroutines.delay

/** Zuletzt gesuchter Begriff (bleibt beim Wechsel zum Player erhalten). */
private var lastSubmitted by mutableStateOf("")

@Composable
fun SearchScreen(actions: ItemActions) {
    val p = LocalPalette.current
    val data by Store.data.collectAsState()
    var text by rememberSaveable { mutableStateOf(lastSubmitted) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var fieldFocused by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    fun submit(q: String) {
        val t = q.trim()
        if (t.isEmpty()) return
        text = t
        lastSubmitted = t
        Store.addSearch(t)
        keyboard?.hide()
        Lists.search(t).load()
    }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!said.isNullOrBlank()) submit(said)
        }
    }

    LaunchedEffect(text) {
        if (text.isBlank() || text == lastSubmitted) { suggestions = emptyList(); return@LaunchedEffect }
        delay(300)
        suggestions = YouTubeRepo.suggestions(text)
    }

    val model = if (lastSubmitted.isNotEmpty()) remember(lastSubmitted) { Lists.search(lastSubmitted) } else null
    val state = model?.state?.collectAsState()?.value
    val items = state?.items?.let { visibleItems(it, data.settings) } ?: emptyList()

    val header: @Composable () -> Unit = {
        Column(Modifier.padding(top = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(p.surfaceHigh)
                        .then(if (fieldFocused) Modifier.border(3.dp, p.accent, RoundedCornerShape(50)) else Modifier)
                        .padding(horizontal = 26.dp, vertical = 16.dp)
                ) {
                    if (text.isEmpty()) Text("Suchen …", color = p.textSoft, style = MaterialTheme.typography.titleLarge)
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleLarge.copy(color = p.text),
                        cursorBrush = SolidColor(p.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit(text) }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(field)
                            .onFocusChanged { fieldFocused = it.isFocused }
                            .onPreviewKeyEvent {
                                if (it.type == KeyEventType.KeyUp && (it.key == Key.DirectionCenter || it.key == Key.Enter)) {
                                    keyboard?.show(); true
                                } else false
                            },
                    )
                }
                Spacer(Modifier.width(16.dp))
                TvButton("", icon = Icons.Filled.Mic) {
                    try {
                        voice.launch(
                            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Wonach suchst du?")
                        )
                    } catch (e: ActivityNotFoundException) {
                        Toasts.show("Sprachsuche ist auf diesem Gerät nicht verfügbar")
                    }
                }
                Spacer(Modifier.width(12.dp))
                TvButton("Suchen", icon = Icons.Filled.Search, primary = true) { submit(text) }
            }
            val chips = suggestions.ifEmpty { if (lastSubmitted.isEmpty() || text != lastSubmitted) data.searchHistory.take(12) else emptyList() }
            if (chips.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                LazyRow(contentPadding = PaddingValues(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(chips) { c ->
                        TvButton(c, icon = if (suggestions.isEmpty()) Icons.Filled.History else Icons.Filled.Search) { submit(c) }
                    }
                }
            }
            state?.title?.takeIf { it.isNotBlank() && it != lastSubmitted }?.let { sug ->
                Spacer(Modifier.height(8.dp))
                TvButton("Meintest du: $sug") { submit(sug) }
            }
            state?.error?.let { Message("Suche fehlgeschlagen", it, buttonText = "Erneut versuchen") { model?.load(force = true) } }
            if (state != null && !state.loading && state.error == null && items.isEmpty()) Message("Keine Ergebnisse")
        }
    }

    if (model == null) {
        Column(Modifier.fillMaxSize().padding(horizontal = 48.dp)) { header() }
    } else {
        ItemGrid(
            items = items,
            actions = actions,
            state = model.gridState,
            modifier = Modifier.fillMaxSize(),
            firstFocus = firstResult,
            loadingMore = state?.loading == true || state?.loadingMore == true,
            onLoadMore = { model.loadMore() },
            header = { item(span = { GridItemSpan(maxLineSpan) }) { header() } },
        )
    }

    // Beim Öffnen: ins Suchfeld; nach einer Suche: aufs erste Ergebnis
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { field.requestFocus() }
    }
    LaunchedEffect(items.isNotEmpty(), lastSubmitted) {
        if (items.isNotEmpty() && !fieldFocused) return@LaunchedEffect
        if (items.isNotEmpty()) {
            delay(150)
            runCatching { firstResult.requestFocus() }
        }
    }
}
