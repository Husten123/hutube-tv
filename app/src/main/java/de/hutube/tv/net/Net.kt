package de.hutube.tv.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import de.hutube.tv.data.ProxyType
import de.hutube.tv.data.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/** Gemeinsamer HTTP-Client (optional über einen Proxy) und Netzwerkstatus. */
object Net {
    const val FIREFOX_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:153.0) Gecko/20100101 Firefox/153.0"

    private val base: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** Aktueller Client – wird neu gebaut, wenn sich die Proxy-Einstellung ändert. */
    @Volatile var client: OkHttpClient = base
        private set

    private var proxyKey = ""

    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online

    fun init(context: Context) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        refresh(cm)
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refresh(cm)
            override fun onLost(network: Network) = refresh(cm)
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                _online.value = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        })
    }

    private fun refresh(cm: ConnectivityManager) {
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        _online.value = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    /** Proxy aus den Einstellungen übernehmen (Notfall, falls YouTube die eigene Adresse sperrt). */
    @Synchronized
    fun applyProxy(s: Settings) {
        val key = if (s.proxyEnabled && s.proxyHost.isNotBlank()) "${s.proxyType}:${s.proxyHost}:${s.proxyPort}" else ""
        if (key == proxyKey) return
        proxyKey = key
        client = if (key.isEmpty()) base else {
            val type = if (s.proxyType == ProxyType.SOCKS) Proxy.Type.SOCKS else Proxy.Type.HTTP
            base.newBuilder()
                .proxy(Proxy(type, InetSocketAddress.createUnresolved(s.proxyHost.trim(), s.proxyPort)))
                .build()
        }
    }
}
