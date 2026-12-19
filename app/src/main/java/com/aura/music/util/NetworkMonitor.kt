package com.aura.music.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Answers "is the phone connected to the internet right now?" and "is it costing data?" */
class NetworkMonitor(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    private val _online = MutableStateFlow(isOnline())

    /**
     * Live online / offline, for screens that change when the connection comes and goes
     * (offline mode). Android tells us about every change of the main connection.
     */
    val online: StateFlow<Boolean> = _online.asStateFlow()

    private val _onMobileData = MutableStateFlow(isOnMobileData())

    /** Live "on mobile data", for the "Waiting for Wi-Fi" note on downloads. */
    val onMobileData: StateFlow<Boolean> = _onMobileData.asStateFlow()

    init {
        runCatching {
            connectivity?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = refresh()
                override fun onLost(network: Network) {
                    // At this moment Android may still name the lost network as the active one,
                    // so asking "are we online?" would wrongly say yes. Only another network counts.
                    val active = connectivity.activeNetwork
                    if (active == null || active == network) {
                        _online.value = false
                        _onMobileData.value = false
                    } else {
                        refresh()
                    }
                }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    _online.value = online
                    _onMobileData.value = online && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                }
            })
        }
    }

    private fun refresh() {
        _online.value = isOnline()
        _onMobileData.value = isOnMobileData()
    }

    fun isOnline(): Boolean {
        val caps = connectivity?.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /**
     * True on mobile data (or a hotspot the phone was told is limited). Android calls
     * these "metered"; Wi-Fi is normally not. Offline counts as not metered.
     */
    fun isOnMobileData(): Boolean = connectivity?.isActiveNetworkMetered == true && isOnline()
}
