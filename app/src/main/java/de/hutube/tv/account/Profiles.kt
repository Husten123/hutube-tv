package de.hutube.tv.account

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Ein angemeldetes Google-Konto. */
@Serializable
data class Profile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val handle: String = "",
    val avatar: String = "",
    val email: String = "",
    val refreshToken: String,
    val clientId: String,
    val clientSecret: String,
    val addedAt: Long = System.currentTimeMillis(),
)

@Serializable
private data class ProfilesFile(
    val profiles: List<Profile> = emptyList(),
    val activeId: String? = null,
    val deviceId: String = UUID.randomUUID().toString(),
    /** Beim Start nach dem Profil fragen (wenn mehr als eins angemeldet ist) */
    val askOnStart: Boolean = true,
)

/**
 * Alle angemeldeten Konten (Profile) und welches gerade aktiv ist.
 * Gespeichert wird nur das Refresh-Token – nie ein Passwort.
 */
object Profiles {
    private const val TAG = "Profiles"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private lateinit var file: File
    private val lock = Any()
    private val tokenMutex = Mutex()

    private var data = ProfilesFile()

    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    private val _active = MutableStateFlow<Profile?>(null)
    val active: StateFlow<Profile?> = _active.asStateFlow()

    /** Zugangsschlüssel des aktiven Profils (nur im Arbeitsspeicher). */
    @Volatile private var access: Tokens? = null

    val signedIn: Boolean get() = _active.value != null
    val deviceId: String get() = data.deviceId
    val askOnStart: Boolean get() = data.askOnStart

    fun init(context: Context) {
        file = File(context.filesDir, "profiles.json")
        runCatching {
            if (file.exists()) data = json.decodeFromString(ProfilesFile.serializer(), file.readText())
        }.onFailure { Log.e(TAG, "Profil-Datei defekt", it) }
        publish()
        if (!file.exists()) save()
    }

    private fun publish() {
        _profiles.value = data.profiles
        _active.value = data.profiles.firstOrNull { it.id == data.activeId }
    }

    private fun save() = synchronized(lock) {
        runCatching { file.writeText(json.encodeToString(ProfilesFile.serializer(), data)) }
            .onFailure { Log.e(TAG, "Profile nicht gespeichert", it) }
    }

    fun add(profile: Profile, tokens: Tokens) {
        synchronized(lock) {
            // Gleiches Konto erneut angemeldet → alten Eintrag ersetzen
            val others = data.profiles.filter { p ->
                p.id != profile.id && !(profile.email.isNotEmpty() && p.email == profile.email) &&
                    !(profile.handle.isNotEmpty() && p.handle == profile.handle)
            }
            data = data.copy(profiles = others + profile, activeId = profile.id)
        }
        access = tokens
        save(); publish()
    }

    fun updateInfo(id: String, name: String, handle: String, avatar: String, email: String) {
        synchronized(lock) {
            data = data.copy(profiles = data.profiles.map {
                if (it.id == id) it.copy(
                    name = name.ifBlank { it.name },
                    handle = handle.ifBlank { it.handle },
                    avatar = avatar.ifBlank { it.avatar },
                    email = email.ifBlank { it.email },
                ) else it
            })
        }
        save(); publish()
    }

    fun switchTo(id: String?) {
        synchronized(lock) { data = data.copy(activeId = id) }
        access = null
        save(); publish()
    }

    fun remove(id: String) {
        synchronized(lock) {
            val rest = data.profiles.filter { it.id != id }
            data = data.copy(profiles = rest, activeId = if (data.activeId == id) null else data.activeId)
        }
        access = null
        save(); publish()
    }

    fun setAskOnStart(v: Boolean) {
        synchronized(lock) { data = data.copy(askOnStart = v) }
        save()
    }

    /** Gültiger Zugangsschlüssel für das aktive Profil (wird bei Bedarf erneuert). */
    suspend fun accessToken(forceRefresh: Boolean = false): String? = tokenMutex.withLock {
        val p = _active.value ?: return null
        val cur = access
        if (!forceRefresh && cur != null && cur.expiresAt - System.currentTimeMillis() > 60_000) return cur.accessToken
        val fresh = TvAuth.refresh(p.refreshToken, ClientCredentials(p.clientId, p.clientSecret))
        access = fresh
        if (fresh.refreshToken != p.refreshToken) {
            synchronized(lock) {
                data = data.copy(profiles = data.profiles.map { if (it.id == p.id) it.copy(refreshToken = fresh.refreshToken) else it })
            }
            save()
        }
        fresh.accessToken
    }
}
