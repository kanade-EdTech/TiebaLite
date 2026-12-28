package com.huanchengfly.tieba.post.sign

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build

// Raised only before a request starts. An IOException after transmission is ambiguous.
internal class OfflineBeforeRequest : Exception()

internal object SignConnection {
    // A network may change between enqueue and execution. On API 26+ a CONNECTED
    // constraint can block the worker even when the default network can reach Tieba.
    fun useSystemConstraint(sdk: Int) = sdk < 26

    fun canAttempt(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 26) return true // WorkManager enforces CONNECTED.
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return usable(
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED),
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL))
    }

    fun usable(internet: Boolean, unrestricted: Boolean, portal: Boolean) =
            internet && unrestricted && !portal
}
