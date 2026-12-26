package com.remmium

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class OfflineTransfer : IOException("No internet connection. Reconnect and resume.")

object DownloadNetwork {
    private fun capabilities(context: Context): NetworkCapabilities? {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        return manager.activeNetwork?.let { manager.getNetworkCapabilities(it) }
    }
    fun offline(context: Context): Boolean = capabilities(context)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true
    fun requireConnection(context: Context) { if (offline(context)) throw OfflineTransfer() }
    fun disconnected(context: Context, error: Throwable): Boolean {
        if (error is OfflineTransfer || offline(context)) return true
        val validated = capabilities(context)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        return !validated && generateSequence(error) { it.cause }.any {
            it is UnknownHostException || it is ConnectException || it is NoRouteToHostException || it is SocketTimeoutException
        }
    }
}
