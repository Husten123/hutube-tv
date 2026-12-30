package de.hutube.tv.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import de.hutube.tv.R
import de.hutube.tv.account.Profiles
import de.hutube.tv.config.UpdateState
import de.hutube.tv.config.Updater
import de.hutube.tv.data.Store
import de.hutube.tv.ui.Nav
import de.hutube.tv.ui.Screen
import de.hutube.tv.ui.components.TvButton
import de.hutube.tv.ui.components.TvFocusable
import de.hutube.tv.ui.theme.LocalPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class MenuEntry(val screen: Screen, val label: String, val icon: ImageVector)

/** Menü links – klappt auf, sobald es markiert ist. */
@Composable
fun SideMenu(modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val data by Store.data.collectAsState()
    val profile by Profiles.active.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    val width by animateDpAsState(if (expanded) 250.dp else 92.dp, label = "menuWidth")
    val entries = buildList {
        add(MenuEntry(Screen.Search, "Suche", Icons.Filled.Search))
        add(MenuEntry(Screen.Home, "Startseite", Icons.Filled.Home))
        add(MenuEntry(Screen.Subs, "Abos", Icons.Filled.Subscriptions))
        if (data.settings.showShorts) add(MenuEntry(Screen.Shorts, "Shorts", Icons.Filled.Slideshow))
        add(MenuEntry(Screen.Library, "Bibliothek", Icons.Filled.VideoLibrary))
        add(MenuEntry(Screen.Settings, "Einstellungen", Icons.Filled.Settings))
    }
    val current = Nav.stack.firstOrNull()
    Column(
        modifier
            .width(width)
            .background(if (expanded) p.surface else p.bg)
            .onFocusChanged { expanded = it.hasFocus }
            .padding(vertical = 28.dp, horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Image(
            painterResource(R.drawable.logo),
            contentDescription = "HuPlay TV",
            modifier = Modifier.padding(start = 6.dp, bottom = 18.dp).size(52.dp),
        )
        entries.forEach { e ->
            MenuItem(e.label, e.icon, selected = current == e.screen, expanded = expanded) {
                Nav.switchTo(e.screen)
            }
        }
        Spacer(Modifier.weight(1f))
        // Profil
        TvFocusable(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            scale = 1.04f,
            onClick = { Nav.switchTo(if (Profiles.profiles.value.isEmpty()) Screen.Login else Screen.ProfilePicker, focusContent = true) },
        ) { focused ->
            Row(
                Modifier.fillMaxWidth().background(if (focused) p.accent else Color.Transparent).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val avatar = profile?.avatar ?: ""
                if (avatar.isNotEmpty()) AsyncImage(
                    model = avatar, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(38.dp).clip(CircleShape),
                ) else Icon(Icons.Filled.AccountCircle, null, tint = p.text, modifier = Modifier.size(38.dp))
                if (expanded) {
                    Spacer(Modifier.width(14.dp))
                    Text(
                        profile?.name?.ifBlank { "Konto" } ?: "Anmelden",
                        color = if (focused) Color.White else p.text,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuItem(label: String, icon: ImageVector, selected: Boolean, expanded: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    TvFocusable(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        scale = 1.04f,
        onClick = onClick,
    ) { focused ->
        Row(
            Modifier.fillMaxWidth()
                .background(
                    when {
                        focused -> p.accent
                        selected -> p.accent.copy(alpha = 0.22f)
                        else -> Color.Transparent
                    }
                )
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, label, tint = if (focused) Color.White else if (selected) p.accentBright else p.textSoft, modifier = Modifier.size(28.dp))
            if (expanded) {
                Spacer(Modifier.width(16.dp))
                Text(label, color = if (focused) Color.White else p.text, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            }
        }
    }
}

/** Hinweis auf eine neue Version (aus GitHub). */
@Composable
fun UpdateDialog() {
    val p = LocalPalette.current
    val info by Updater.available.collectAsState()
    val state by Updater.state.collectAsState()
    val skipped by Store.data.collectAsState()
    var dismissed by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val u = info ?: return
    if (dismissed || u.versionCode == skipped.skippedUpdate || Nav.playerOpen) return
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = { dismissed = true }) {
        Column(
            Modifier.widthIn(max = 640.dp).clip(RoundedCornerShape(22.dp)).background(p.surface).padding(30.dp)
        ) {
            Text("Neue Version ${u.versionName}", color = p.text, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(10.dp))
            Text(
                u.notes.ifBlank { "Eine neue Version von HuPlay TV ist verfügbar." }.take(600),
                color = p.textSoft, style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(20.dp))
            when (val s = state) {
                is UpdateState.Downloading -> {
                    Text("Wird geladen … ${s.percent} %", color = p.text)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { s.percent / 100f }, color = p.accent, modifier = Modifier.fillMaxWidth())
                }
                else -> {
                    if (s is UpdateState.Failed) {
                        Text(s.message, color = Color(0xFFFF6B6B))
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        TvButton("Jetzt installieren", primary = true, focusRequester = first) {
                            if (!Updater.canInstall(context)) {
                                Updater.openInstallPermission(context)
                                de.hutube.tv.ui.Toasts.show("Bitte „Apps aus unbekannten Quellen“ für HuPlay TV erlauben und erneut versuchen.")
                            } else scope.launch { Updater.downloadAndInstall(context, u) }
                        }
                        TvButton("Später") { dismissed = true }
                        TvButton("Überspringen") {
                            Store.update { it.copy(skippedUpdate = u.versionCode) }
                            dismissed = true
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { first.requestFocus() }
    }
}

/** Platzhalter, damit der Inhalt rechts vom Menü nicht klebt. */
@Composable
fun ContentBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth()) { content() }
}
