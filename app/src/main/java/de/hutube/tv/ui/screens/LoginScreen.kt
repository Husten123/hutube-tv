package de.hutube.tv.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import de.hutube.tv.R
import de.hutube.tv.account.AccountRepo
import de.hutube.tv.account.DeviceCode
import de.hutube.tv.account.PollResult
import de.hutube.tv.account.Profile
import de.hutube.tv.account.Profiles
import de.hutube.tv.account.TvAuth
import de.hutube.tv.ui.Nav
import de.hutube.tv.ui.Screen
import de.hutube.tv.ui.Toasts
import de.hutube.tv.ui.components.ChoiceDialog
import de.hutube.tv.ui.components.Choice
import de.hutube.tv.ui.components.TvButton
import de.hutube.tv.ui.components.TvFocusable
import de.hutube.tv.ui.resetAllModels
import de.hutube.tv.ui.theme.LocalPalette
import kotlinx.coroutines.delay

/** Anmeldung mit Code: Fernseher zeigt Code, Eingabe am Handy unter yt.be/activate. */
@Composable
fun LoginScreen() {
    val p = LocalPalette.current
    var code by remember { mutableStateOf<DeviceCode?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val retry = remember { FocusRequester() }

    LaunchedEffect(attempt) {
        code = null
        error = null
        val (dc, creds) = try {
            TvAuth.requestCode(Profiles.deviceId)
        } catch (e: Exception) {
            error = e.message ?: "Anmeldung nicht möglich"
            return@LaunchedEffect
        }
        code = dc
        var interval = dc.intervalSec.coerceAtLeast(3) * 1000L
        while (System.currentTimeMillis() < dc.expiresAt) {
            delay(interval)
            when (val r = TvAuth.poll(dc, creds)) {
                is PollResult.Done -> {
                    Profiles.add(Profile(refreshToken = r.tokens.refreshToken, clientId = creds.clientId, clientSecret = creds.clientSecret), r.tokens)
                    resetAllModels()
                    AccountRepo.refreshInBackground()
                    Toasts.show("Angemeldet")
                    Nav.switchTo(Screen.Home, focusContent = true)
                    return@LaunchedEffect
                }
                PollResult.Pending -> {}
                PollResult.SlowDown -> { interval += 2000 }
                is PollResult.Failed -> { error = r.message; return@LaunchedEffect }
            }
        }
        error = "Der Code ist abgelaufen."
    }

    Row(Modifier.fillMaxSize().background(p.bg).padding(64.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Image(painterResource(R.drawable.logo), null, modifier = Modifier.size(96.dp))
            Spacer(Modifier.height(24.dp))
            Text("Mit Google anmelden", color = p.text, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(18.dp))
            Step("1", "Nimm dein Handy oder öffne am Computer:")
            Text(
                code?.verificationUrl?.removePrefix("https://")?.removePrefix("http://") ?: "yt.be/activate",
                color = p.accentBright, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 46.dp, top = 4.dp, bottom = 12.dp),
            )
            Step("2", "Melde dich dort mit deinem Google-Konto an.")
            Spacer(Modifier.height(12.dp))
            Step("3", "Gib den Code rechts ein und bestätige.")
            Spacer(Modifier.height(28.dp))
            Text(
                "HuPlay TV bekommt dabei nur einen Zugangsschlüssel – dein Passwort sieht die App nie.",
                color = p.textSoft, style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                TvButton("Neuer Code", focusRequester = retry) { attempt++ }
                TvButton("Abbrechen") { Nav.back() }
            }
        }
        Spacer(Modifier.width(48.dp))
        Box(
            Modifier.weight(1f).clip(RoundedCornerShape(28.dp)).background(p.surface).padding(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            val c = code
            when {
                error != null -> Text(error ?: "", color = Color(0xFFFF6B6B), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                c == null -> CircularProgressIndicator(color = p.accent)
                else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Dein Code", color = p.textSoft, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        c.userCode,
                        color = p.text,
                        fontSize = 56.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 6.sp,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = p.accent, strokeWidth = 3.dp, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Warte auf Bestätigung …", color = p.textSoft, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { retry.requestFocus() }
    }
}

@Composable
private fun Step(n: String, text: String) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) {
            Text(n, color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.width(14.dp))
        Text(text, color = p.text, style = MaterialTheme.typography.titleMedium)
    }
}

/** "Wer schaut?" – Profil wählen, hinzufügen oder entfernen. */
@Composable
fun ProfilePickerScreen() {
    val p = LocalPalette.current
    val profiles by Profiles.profiles.collectAsState()
    val active by Profiles.active.collectAsState()
    val first = remember { FocusRequester() }
    var manage by remember { mutableStateOf<Profile?>(null) }

    fun choose(id: String?) {
        Profiles.switchTo(id)
        resetAllModels()
        AccountRepo.refreshInBackground()
        Nav.switchTo(Screen.Home, focusContent = true)
    }

    Column(
        Modifier.fillMaxSize().background(p.bg).padding(64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Wer schaut?", color = p.text, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(10.dp))
        Text("OK = auswählen · OK lange drücken = Profil entfernen", color = p.textSoft, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(40.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(36.dp), contentPadding = PaddingValues(24.dp)) {
            itemsIndexed(profiles, key = { _, it -> it.id }) { i, prof ->
                ProfileTile(
                    name = prof.name.ifBlank { "Konto ${i + 1}" },
                    avatar = prof.avatar,
                    active = prof.id == active?.id,
                    focusRequester = if (i == 0) first else null,
                    onLongClick = { manage = prof },
                ) { choose(prof.id) }
            }
            item {
                ProfileTile("Konto hinzufügen", "", icon = Icons.Filled.Add, focusRequester = if (profiles.isEmpty()) first else null) {
                    Nav.switchTo(Screen.Login, focusContent = true)
                }
            }
            item {
                ProfileTile("Ohne Anmeldung", "", icon = Icons.Filled.PersonOff, active = active == null && profiles.isNotEmpty()) { choose(null) }
            }
        }
    }
    manage?.let { prof ->
        ChoiceDialog(
            prof.name.ifBlank { "Profil" },
            listOf(
                Choice("Auswählen") { choose(prof.id) },
                Choice("Profil entfernen (abmelden)", icon = Icons.Filled.Delete) {
                    Profiles.remove(prof.id)
                    resetAllModels()
                    AccountRepo.refreshInBackground()
                    Toasts.show("Profil entfernt")
                },
            ),
        ) { manage = null }
    }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { first.requestFocus() }
    }
}

@Composable
private fun ProfileTile(
    name: String,
    avatar: String,
    active: Boolean = false,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    focusRequester: FocusRequester? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(170.dp)) {
        TvFocusable(
            shape = CircleShape,
            scale = 1.12f,
            focusRequester = focusRequester,
            onLongClick = onLongClick,
            onClick = onClick,
            modifier = Modifier.size(150.dp),
        ) {
            Box(Modifier.fillMaxSize().background(if (active) p.accent.copy(alpha = 0.35f) else p.surfaceHigh), contentAlignment = Alignment.Center) {
                when {
                    avatar.isNotEmpty() -> AsyncImage(model = avatar, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    icon != null -> Icon(icon, null, tint = p.text, modifier = Modifier.size(64.dp))
                    else -> Text(name.take(1).uppercase(), color = p.text, fontSize = 56.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(name, color = p.text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 2)
        if (active) Text("aktiv", color = p.accentBright, style = MaterialTheme.typography.labelMedium)
    }
}
