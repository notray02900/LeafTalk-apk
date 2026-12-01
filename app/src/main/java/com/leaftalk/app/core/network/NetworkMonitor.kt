package com.leaftalk.app.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

enum class NetworkTransport {
    WIFI, CELLULAR, OTHER, NONE
}

data class NetworkStatus(
    val isOnline: Boolean = true,
    val transport: NetworkTransport = NetworkTransport.WIFI,
    val isValidated: Boolean = true
) {
    val label: String
        get() = when {
            !isOnline -> "Offline"
            transport == NetworkTransport.WIFI -> "Wi-Fi"
            transport == NetworkTransport.CELLULAR -> "Mobile Data"
            else -> "Internet"
        }
}

class NetworkMonitor(context: Context) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _status = MutableStateFlow(readCurrentStatus())
    val status: StateFlow<NetworkStatus> = _status.asStateFlow()

    private val _networkSwitchedEvents = MutableSharedFlow<NetworkStatus>(extraBufferCapacity = 4)
    val networkSwitchedEvents: SharedFlow<NetworkStatus> = _networkSwitchedEvents.asSharedFlow()

    private var lastTransport: NetworkTransport = _status.value.transport
    private var lastOnline: Boolean = _status.value.isOnline

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refreshStatus(triggerSwitchIfChanged = true)
        }

        override fun onLost(network: Network) {
            refreshStatus(triggerSwitchIfChanged = true)
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            refreshStatus(triggerSwitchIfChanged = true)
        }
    }

    init {
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, callback)
        } catch (_: Exception) {
            _status.value = readCurrentStatus()
        }
    }

    private fun refreshStatus(triggerSwitchIfChanged: Boolean) {
        val current = readCurrentStatus()
        _status.value = current
        if (triggerSwitchIfChanged && (current.transport != lastTransport || current.isOnline != lastOnline)) {
            lastTransport = current.transport
            lastOnline = current.isOnline
            if (current.isOnline) {
                _networkSwitchedEvents.tryEmit(current)
            }
        }
    }

    private fun readCurrentStatus(): NetworkStatus {
        val activeNetwork = connectivityManager.activeNetwork ?: return NetworkStatus(
            isOnline = false,
            transport = NetworkTransport.NONE,
            isValidated = false
        )
        val caps = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return NetworkStatus(
            isOnline = false,
            transport = NetworkTransport.NONE,
            isValidated = false
        )
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val transport = when {
            !hasInternet -> NetworkTransport.NONE
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransport.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransport.CELLULAR
            else -> NetworkTransport.OTHER
        }
        return NetworkStatus(
            isOnline = hasInternet,
            transport = transport,
            isValidated = isValidated
        )
    }

    fun unregister() {
        try {
            connectivityManager.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
        }
    }
}
