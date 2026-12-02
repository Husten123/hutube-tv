package de.hutube.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import de.hutube.tv.BuildConfig
import de.hutube.tv.account.AccountRepo
import de.hutube.tv.account.Profiles
import de.hutube.tv.account.SponsorBlock
import de.hutube.tv.config.RemoteConfig
import de.hutube.tv.config.Updater
import de.hutube.tv.data.CodecPref
import de.hutube.tv.data.ProxyType
import de.hutube.tv.data.QUALITY_STEPS
import de.hutube.tv.data.Settings
import de.hutube.tv.data.SponsorMode
import de.hutube.tv.data.Store
import de.hutube.tv.data.ThemeChoice
import de.hutube.tv.ui.Nav
import de.hutube.tv.ui.Screen
import de.hutube.tv.ui.Toasts
import de.hutube.tv.ui.components.Choice
import de.hutube.tv.ui.components.ChoiceDialog
import de.hutube.tv.ui.components.ScreenTitle
import de.hutube.tv.ui.components.TvButton
import de.hutube.tv.ui.components.TvFocusable
import de.hutube.tv.ui.resetAllModels
import de.hutube.tv.ui.theme.LocalPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun set(block: (Settings) -> Settings) = Store.updateSettings(block)

private val SUB_LANGS = listOf("" to "Aus", "de" to "Deutsch", "en" to "Englisch")

@Composable
fun SettingsScreen() {
    val data by Store.data.collectAsState()
    val s = data.settings
    val profile by Profiles.active.collectAsState()
    val first = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<Pair<String, List<Choice>>?>(null) }
    var textEdit by remember { mutableStateOf<TextEdit?>(null) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 60.dp)) {
        item { ScreenTitle("Einstellungen") }

        item { Section("Wiedergabe") }
        item {
            ValueRow("Standardqualität", "${s.quality}p", focusRequester = first) {
                dialog = "Standardqualität" to QUALITY_STEPS.map { q -> Choice("${q}p", selected = q == s.quality) { set { it.copy(quality = q) } } }
            }
        }
        item {
            ValueRow("Videoformat", s.codec.label) {
                dialog = "Videoformat" to CodecPref.entries.map { c -> Choice(c.label, selected = c == s.codec) { set { it.copy(codec = c) } } }
            }
        }
        item { ToggleRow("Nächstes Video automatisch abspielen", s.autoplayNext) { set { it.copy(autoplayNext = !it.autoplayNext) } } }
        item { ToggleRow("An der letzten Stelle weiterschauen", s.resumePlayback) { set { it.copy(resumePlayback = !it.resumePlayback) } } }
        item {
            ValueRow("Untertitel automatisch", SUB_LANGS.firstOrNull { it.first == s.subtitleLang }?.second ?: s.subtitleLang) {
                dialog = "Untertitel automatisch einschalten" to SUB_LANGS.map { (code, label) ->
                    Choice(label, selected = code == s.subtitleLang) { set { it.copy(subtitleLang = code) } }
                }
            }
        }
        item { ToggleRow("Große Untertitel", s.subtitleLarge) { set { it.copy(subtitleLarge = !it.subtitleLarge) } } }

        item { Section("Werbung & Blocker") }
        item { ToggleRow("SponsorBlock (Sponsor-Abschnitte überspringen)", s.sponsorBlock) { set { it.copy(sponsorBlock = !it.sponsorBlock) } } }
        if (s.sponsorBlock) {
            item {
                ValueRow("SponsorBlock-Modus", s.sponsorMode.label) {
                    dialog = "SponsorBlock-Modus" to SponsorMode.entries.map { m -> Choice(m.label, selected = m == s.sponsorMode) { set { it.copy(sponsorMode = m) } } }
                }
            }
            SponsorBlock.CATEGORY_LABELS.forEach { (key, label) ->
                item(key = "sb:$key") {
                    ToggleRow("   $label überspringen", key in s.sponsorCategories) {
                        set { st -> st.copy(sponsorCategories = if (key in st.sponsorCategories) st.sponsorCategories - key else st.sponsorCategories + key) }
                    }
                }
            }
        }
        item { ToggleRow("Dislikes anzeigen (Return YouTube Dislike)", s.showDislikes) { set { it.copy(showDislikes = !it.showDislikes) } } }

        item { Section("Inhalte") }
        item { ToggleRow("Shorts anzeigen", s.showShorts) { set { it.copy(showShorts = !it.showShorts) } } }
        item { ToggleRow("Gesehene Videos ausblenden", s.hideWatched) { set { it.copy(hideWatched = !it.hideWatched) } } }

        item { Section("Konto") }
        item {
            ValueRow("Angemeldet als", profile?.let { it.name.ifBlank { "Google-Konto" } } ?: "Nicht angemeldet") {
                Nav.switchTo(if (Profiles.profiles.value.isEmpty()) Screen.Login else Screen.ProfilePicker, focusContent = true)
            }
        }
        item { ToggleRow("Verlauf an YouTube senden", s.reportHistory) { set { it.copy(reportHistory = !it.reportHistory) } } }
        item {
            ToggleRow("Beim Start nach dem Profil fragen", Profiles.askOnStart) {
                Profiles.setAskOnStart(!Profiles.askOnStart)
                Toasts.show(if (Profiles.askOnStart) "Profilauswahl beim Start: an" else "Profilauswahl beim Start: aus")
            }
        }
        if (profile != null) item {
            ValueRow("Abmelden", profile?.name ?: "") {
                dialog = "Wirklich abmelden?" to listOf(
                    Choice("Ja, dieses Profil entfernen") {
                        profile?.let { Profiles.remove(it.id) }
                        resetAllModels()
                        AccountRepo.refreshInBackground()
                        Toasts.show("Abgemeldet")
                    },
                    Choice("Abbrechen") {},
                )
            }
        }
        item {
            ValueRow("Lokalen Verlauf löschen", "Weiterschauen-Positionen auf diesem Gerät") {
                dialog = "Lokalen Verlauf löschen?" to listOf(Choice("Ja, löschen") { Store.clearLocalHistory(); Toasts.show("Gelöscht") }, Choice("Abbrechen") {})
            }
        }

        item { Section("Design") }
        item {
            ValueRow("Design", s.theme.label) {
                dialog = "Design" to ThemeChoice.entries.map { t -> Choice(t.label, selected = t == s.theme) { set { it.copy(theme = t) } } }
            }
        }

        item { Section("Netzwerk (Notfall)") }
        item { ToggleRow("Proxy benutzen", s.proxyEnabled) { set { it.copy(proxyEnabled = !it.proxyEnabled) } } }
        if (s.proxyEnabled) {
            item {
                ValueRow("Proxy-Typ", s.proxyType.name) {
                    dialog = "Proxy-Typ" to ProxyType.entries.map { t -> Choice(t.name, selected = t == s.proxyType) { set { it.copy(proxyType = t) } } }
                }
            }
            item {
                ValueRow("Proxy-Adresse", s.proxyHost.ifBlank { "nicht gesetzt" }) {
                    textEdit = TextEdit("Proxy-Adresse (z. B. 192.168.1.10)", s.proxyHost, KeyboardType.Uri) { v -> set { it.copy(proxyHost = v.trim()) } }
                }
            }
            item {
                ValueRow("Proxy-Port", s.proxyPort.toString()) {
                    textEdit = TextEdit("Proxy-Port", s.proxyPort.toString(), KeyboardType.Number) { v ->
                        v.trim().toIntOrNull()?.let { port -> set { it.copy(proxyPort = port.coerceIn(1, 65535)) } }
                    }
                }
            }
        }

        item { Section("App") }
        item { ValueRow("Version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})") {} }
        item {
            ValueRow("Nach Updates suchen", "Neueste Version von GitHub") {
                scope.launch {
                    Toasts.show("Suche nach Updates …")
                    runCatching { Updater.check() }
                        .onSuccess { if (it == null) Toasts.show("HuTube TV ist aktuell.") else Store.update { d -> d.copy(skippedUpdate = 0) } }
                        .onFailure { Toasts.show("Update-Prüfung fehlgeschlagen: ${it.message ?: ""}") }
                }
            }
        }
        item { ToggleRow("Beim Start automatisch nach Updates suchen", s.autoUpdateCheck) { set { it.copy(autoUpdateCheck = !it.autoUpdateCheck) } } }
        item {
            ValueRow("Einstellungsdatei neu laden", "Client ${RemoteConfig.current.tvClientVersion}") {
                scope.launch { RemoteConfig.refresh(); Toasts.show("Einstellungsdatei geladen") }
            }
        }
    }

    dialog?.let { (title, choices) -> ChoiceDialog(title, choices) { dialog = null } }
    textEdit?.let { te -> TextEditDialog(te) { textEdit = null } }

    LaunchedEffect(Unit) {
        if (Nav.wantContentFocus) {
            delay(120)
            runCatching { first.requestFocus() }
            Nav.wantContentFocus = false
        }
    }
}

private class TextEdit(val title: String, val value: String, val type: KeyboardType, val onDone: (String) -> Unit)

@Composable
private fun Section(title: String) {
    Text(
        title,
        color = LocalPalette.current.accentBright,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 48.dp, top = 26.dp, bottom = 8.dp),
    )
}

@Composable
private fun SettingRow(title: String, focusRequester: FocusRequester? = null, onClick: () -> Unit, trailing: @Composable (Boolean) -> Unit) {
    val p = LocalPalette.current
    TvFocusable(
        modifier = Modifier.padding(horizontal = 48.dp, vertical = 4.dp).widthIn(max = 1100.dp).fillMaxWidth(),
        scale = 1.015f,
        focusRequester = focusRequester,
        onClick = onClick,
    ) { focused ->
        Row(
            Modifier.fillMaxWidth().background(if (focused) p.surfaceHigh else p.surface).padding(horizontal = 24.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, color = p.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            trailing(focused)
        }
    }
}

@Composable
private fun ToggleRow(title: String, on: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    SettingRow(title, onClick = onClick) {
        Box(
            Modifier.width(58.dp).height(32.dp).clip(RoundedCornerShape(50)).background(if (on) p.accent else p.line).padding(4.dp),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(24.dp).clip(RoundedCornerShape(50)).background(Color.White))
        }
    }
}

@Composable
private fun ValueRow(title: String, value: String, focusRequester: FocusRequester? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    SettingRow(title, focusRequester, onClick) {
        Text(value, color = p.textSoft, style = MaterialTheme.typography.bodyLarge, maxLines = 1, modifier = Modifier.widthIn(max = 520.dp))
    }
}

@Composable
private fun TextEditDialog(te: TextEdit, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    var value by remember { mutableStateOf(te.value) }
    val field = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.widthIn(min = 480.dp).clip(RoundedCornerShape(22.dp)).background(p.surface).padding(28.dp)) {
            Text(te.title, color = p.text, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
            BasicTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge.copy(color = p.text),
                cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(keyboardType = te.type),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.surfaceHigh).padding(16.dp)
                    .focusRequester(field),
            )
            Spacer(Modifier.height(18.dp))
            Row {
                TvButton("Speichern", primary = true) { te.onDone(value); onDismiss() }
                Spacer(Modifier.width(12.dp))
                TvButton("Abbrechen") { onDismiss() }
            }
        }
    }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { field.requestFocus() }
    }
}

