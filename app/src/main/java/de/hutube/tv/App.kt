package de.hutube.tv

import android.app.Application
import de.hutube.tv.account.AccountRepo
import de.hutube.tv.account.Profiles
import de.hutube.tv.config.RemoteConfig
import de.hutube.tv.config.Updater
import de.hutube.tv.data.Store
import de.hutube.tv.net.HttpDownloader
import de.hutube.tv.net.Net
import de.hutube.tv.player.PlayerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import java.util.Locale

class App : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        RemoteConfig.init(this)
        Net.init(this)
        Net.applyProxy(Store.settings)
        Profiles.init(this)

        val locale = Locale.getDefault()
        NewPipe.init(
            HttpDownloader(),
            Localization(locale.language.ifEmpty { "de" }, locale.country.ifEmpty { "DE" }),
            ContentCountry(locale.country.ifEmpty { "DE" }),
        )

        PlayerManager.init(this)

        // Proxy-Einstellung sofort übernehmen, wenn sie geändert wird
        Store.data.map { it.settings }.distinctUntilChanged().onEach { Net.applyProxy(it) }.launchIn(appScope)

        appScope.launch(Dispatchers.IO) {
            RemoteConfig.refresh()
            if (Store.settings.autoUpdateCheck) runCatching { Updater.check() }
        }
        AccountRepo.refreshInBackground()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        PlayerManager.saveCurrentPosition()
        Store.flushNow()
    }
}
