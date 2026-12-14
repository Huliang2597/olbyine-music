package com.olbyine.music.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow

object NetworkState {
    val cellular = MutableStateFlow(false)

    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    cellular.value = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                }

                override fun onLost(network: Network) {
                    cellular.value = false
                }
            })
        }
    }

    fun onCellular(): Boolean = cellular.value
}